package de.erethon.factions.economy;

import de.erethon.factions.Factions;
import de.erethon.factions.buildpalette.BlockConversion;
import de.erethon.factions.economy.project.ProjectRules;
import de.erethon.factions.economy.resource.Resource;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * war/economy.yml: rules that keep the town economy safe for players who are away, add territory upkeep,
 * and set up the short economy view for ordinary members.
 *
 * @param offlineSafe   unmet needs only cost bonuses; citizens are never demoted and unrest does not rise from it
 * @param upkeep        herone the town pays every economy cycle for land beyond {@code freeRegions}
 * @param memberView    members who are not leaders or officers see three numbers and one delivery task
 * @param deliveries    which item members hand in for a resource, and how many items make one unit
 * @param townContracts what towns may offer other players for goods
 * @param disbanding    what happens to towns whose members have all been away for a long time
 * @param hiddenResources goods players do not see yet, as nothing makes or needs them
 */
public record EconomyRules(boolean offlineSafe, @NotNull Upkeep upkeep, boolean memberView, int deliveryBatch,
                           @NotNull Map<Resource, Delivery> deliveries, @NotNull TownContracts townContracts, @NotNull ProjectRules projects,
                           @NotNull Disbanding disbanding, @NotNull Set<Resource> hiddenResources) {

    /**
     * Upkeep per cycle: {@code heronePerRegion * (regions - freeRegions) ^ growth}. If the town cannot pay, its
     * production for that cycle is reduced by {@code unpaidProductionPenalty}; nothing else is lost.
     */
    public record Upkeep(boolean enabled, int freeRegions, double heronePerRegion, double growth, double unpaidProductionPenalty) {
        public double cost(int regions) {
            int taxed = Math.max(0, regions - freeRegions);
            return enabled && taxed > 0 ? heronePerRegion * Math.pow(taxed, growth) : 0;
        }
    }

    /**
     * @param id the item members hand in, vanilla or from Hephaestus
     */
    public record Delivery(@NotNull String id, int itemsPerUnit) {

        /** Our items that took the place of a vanilla one. Players still have those, so they count the same. */
        private static final Map<String, Material> TWINS = Map.of(
                "erethon:iron_ingot", Material.IRON_INGOT, "erethon:copper_ingot", Material.COPPER_INGOT);
        private static final Pattern OWN = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

        /** @return null if the text is neither a vanilla item nor the id of one of ours */
        private static @Nullable Delivery of(@NotNull String item, int itemsPerUnit) {
            if (item.contains(":") && !item.startsWith("minecraft:")) {
                return OWN.matcher(item).matches() ? new Delivery(item, itemsPerUnit) : null;
            }
            Material material = Material.matchMaterial(item);
            return material == null || !material.isItem() ? null : new Delivery(material.getKey().toString(), itemsPerUnit);
        }

        /** @return the vanilla item that is taken, null if there is none */
        public static @Nullable Material vanilla(@NotNull String id) {
            Material twin = TWINS.get(id);
            return twin != null ? twin : id.contains(":") && !id.startsWith("minecraft:") ? null : Material.matchMaterial(id);
        }

        public @Nullable Material vanilla() {
            return vanilla(id);
        }

        /** The ids of all items that are taken. */
        public @NotNull List<String> accepted() {
            Material twin = TWINS.get(id);
            return twin == null ? List.of(id) : List.of(id, twin.getKey().toString());
        }

        public boolean accepts(@NotNull ItemStack stack) {
            return DeliveryItems.matches(stack, this);
        }

        /** What the item looks like in menus. */
        public @NotNull Material item() {
            Material vanilla = vanilla();
            if (vanilla != null) return vanilla;
            ItemStack stack = DeliveryItems.create(id, 1);
            return stack == null ? Material.PAPER : stack.getType();
        }
    }

    /**
     * Contracts a town posts for goods.
     *
     * @param perTown        contracts a town may have open at once
     * @param days           how long a contract hangs
     * @param maximumUnits   most units one contract may ask for
     * @param maximumPerUnit most herones for one unit, so that nobody empties the treasury for a friend
     */
    public record TownContracts(boolean enabled, int perTown, int days, int maximumUnits, double maximumPerUnit) {
        public long maximumReward(int units) {
            return (long) Math.floor(maximumPerUnit * units);
        }
    }

    /**
     * A town with no member online for {@code inactiveDays} pays upkeep (at least {@code minimumUpkeep}) that grows by
     * {@code escalationPerWeek} for every further week. When it cannot pay, it disbands: its stock goes to the alliance
     * war chest, only former members may claim its land for {@code protectionDays}, and its buildings stay as ruins
     * for {@code ruinDays}. Unclaimed ruins are then returned to the original terrain if {@code renature} is on.
     */
    public record Disbanding(boolean enabled, int inactiveDays, double escalationPerWeek, double minimumUpkeep,
                             int protectionDays, int ruinDays, boolean renature) {
        public long inactiveMillis() {
            return inactiveDays * 86_400_000L;
        }

        /** Upkeep multiplier for a town that has been inactive for the given time. */
        public double escalation(long inactiveForMillis) {
            long weeks = Math.max(0, (inactiveForMillis - inactiveMillis()) / (7 * 86_400_000L));
            return 1 + escalationPerWeek * weeks;
        }
    }

    public static @NotNull EconomyRules defaults() {
        return new EconomyRules(true, new Upkeep(false, 3, 25, 1.3, 0.25), true, 64, Map.of(), new TownContracts(true, 5, 7, 1000, 20), ProjectRules.defaults(),
                new Disbanding(false, 21, 0.5, 25, 14, 90, true), Set.of());
    }

    public static @NotNull EconomyRules load(@NotNull ConfigurationSection config) {
        EconomyRules d = defaults();
        ConfigurationSection u = config.getConfigurationSection("upkeep");
        Upkeep upkeep = u == null ? d.upkeep() : new Upkeep(u.getBoolean("enabled", false), Math.max(0, u.getInt("freeRegions", 3)),
                Math.max(0, u.getDouble("heronePerRegion", 25)), Math.max(1, u.getDouble("growth", 1.3)),
                Math.clamp(u.getDouble("unpaidProductionPenalty", 0.25), 0, 1));
        Map<Resource, Delivery> deliveries = new EnumMap<>(Resource.class);
        ConfigurationSection section = config.getConfigurationSection("deliveries");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                Resource resource = resource(key);
                ConfigurationSection entry = section.getConfigurationSection(key);
                Delivery delivery = entry == null ? null : Delivery.of(entry.getString("item", ""), Math.max(1, entry.getInt("itemsPerUnit", 1)));
                if (resource != null && delivery != null) {
                    deliveries.put(resource, delivery);
                }
            }
        }
        Set<Resource> hidden = EnumSet.noneOf(Resource.class);
        config.getStringList("hiddenResources").stream().map(EconomyRules::resource).filter(Objects::nonNull).forEach(hidden::add);
        return new EconomyRules(config.getBoolean("offlineSafe", true), upkeep, config.getBoolean("memberView", true),
                Math.clamp(config.getInt("deliveryBatch", 64), 1, 2304), deliveries,
                townContracts(config.getConfigurationSection("townContracts"), d.townContracts()), ProjectRules.load(config.getConfigurationSection("projects")), disbanding(config.getConfigurationSection("disbanding"), d.disbanding()), hidden);
    }

    /** The same rules, but nobody gets more units for an item than the builder's depot takes for it. */
    public @NotNull EconomyRules withDepotPrices(@NotNull Map<Material, Double> cheapest) {
        Map<Resource, Delivery> fair = new EnumMap<>(Resource.class);
        deliveries.forEach((resource, delivery) -> fair.put(resource, new Delivery(delivery.id(),
                Math.max(delivery.itemsPerUnit(), leastItems(delivery, cheapest)))));
        return new EconomyRules(offlineSafe, upkeep, memberView, deliveryBatch, fair, townContracts, projects, disbanding, hiddenResources);
    }

    private static int leastItems(Delivery delivery, Map<Material, Double> cheapest) {
        Material vanilla = delivery.vanilla();
        return vanilla == null ? 1 : BlockConversion.leastItemsPerUnit(vanilla, cheapest);
    }

    /** Deliveries that give more units than the same items cost at the builder's depot. */
    public @NotNull List<String> depotProblems(@NotNull Map<Material, Double> cheapest) {
        List<String> problems = new ArrayList<>();
        deliveries.forEach((resource, delivery) -> {
            int least = leastItems(delivery, cheapest);
            if (delivery.itemsPerUnit() < least) {
                problems.add("deliveries." + resource.name() + ": " + delivery.id() + " also comes from the builder's depot, so one unit needs at least " + least + " of them.");
            }
        });
        return problems;
    }

    private static @NotNull TownContracts townContracts(@Nullable ConfigurationSection s, @NotNull TownContracts d) {
        if (s == null) return d;
        return new TownContracts(s.getBoolean("enabled", d.enabled()), Math.max(1, s.getInt("perTown", d.perTown())), Math.clamp(s.getInt("days", d.days()), 1, 60),
                Math.clamp(s.getInt("maximumUnits", d.maximumUnits()), 1, 100_000), Math.clamp(s.getDouble("maximumPerUnit", d.maximumPerUnit()), 0.01, 10_000));
    }

    private static @NotNull Disbanding disbanding(@Nullable ConfigurationSection s, @NotNull Disbanding d) {
        if (s == null) return d;
        return new Disbanding(s.getBoolean("enabled", d.enabled()), Math.max(1, s.getInt("inactiveDays", d.inactiveDays())),
                Math.max(0, s.getDouble("escalationPerWeek", d.escalationPerWeek())), Math.max(0, s.getDouble("minimumUpkeep", d.minimumUpkeep())),
                Math.max(0, s.getInt("protectionDays", d.protectionDays())), Math.max(0, s.getInt("ruinDays", d.ruinDays())),
                s.getBoolean("renature", d.renature()));
    }

    private static @Nullable Resource resource(@NotNull String key) {
        try {
            return Resource.valueOf(key.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static @NotNull List<String> validate(@NotNull ConfigurationSection config) {
        List<String> problems = new ArrayList<>();
        for (String key : List.of("offlineSafe", "memberView")) {
            if (config.contains(key) && !config.isBoolean(key)) {
                problems.add(key + " must be true or false.");
            }
        }
        if (config.contains("deliveryBatch") && (!config.isInt("deliveryBatch") || config.getInt("deliveryBatch") < 1 || config.getInt("deliveryBatch") > 2304)) {
            problems.add("deliveryBatch must be a whole number between 1 and 2304.");
        }
        ConfigurationSection u = config.getConfigurationSection("upkeep");
        if (u != null) {
            if (u.contains("freeRegions") && (!u.isInt("freeRegions") || u.getInt("freeRegions") < 0)) {
                problems.add("upkeep.freeRegions must be a whole number of at least 0.");
            }
            if (u.getDouble("heronePerRegion", 25) < 0) {
                problems.add("upkeep.heronePerRegion must be at least 0.");
            }
            double growth = u.getDouble("growth", 1.3);
            if (growth < 1 || growth > 3) {
                problems.add("upkeep.growth must be between 1 and 3.");
            }
            double penalty = u.getDouble("unpaidProductionPenalty", 0.25);
            if (penalty < 0 || penalty > 1) {
                problems.add("upkeep.unpaidProductionPenalty must be between 0 and 1.");
            }
        }
        ConfigurationSection town = config.getConfigurationSection("townContracts");
        if (town != null) {
            if (town.contains("enabled") && !town.isBoolean("enabled")) problems.add("townContracts.enabled must be true or false.");
            Map.of("perTown", 100, "days", 60, "maximumUnits", 100_000).forEach((key, most) -> {
                if (town.contains(key) && (!town.isInt(key) || town.getInt(key) < 1 || town.getInt(key) > most)) {
                    problems.add("townContracts." + key + " must be a whole number between 1 and " + most + ".");
                }
            });
            double price = town.getDouble("maximumPerUnit", 20);
            if (price < 0.01 || price > 10_000) problems.add("townContracts.maximumPerUnit must be between 0.01 and 10000.");
        }
        ProjectRules.validate(config.getConfigurationSection("projects"), problems);
        ConfigurationSection dis = config.getConfigurationSection("disbanding");
        if (dis != null) {
            for (String key : List.of("inactiveDays", "protectionDays", "ruinDays")) {
                if (dis.contains(key) && (!dis.isInt(key) || dis.getInt(key) < (key.equals("inactiveDays") ? 1 : 0))) {
                    problems.add("disbanding." + key + " must be a whole number of at least " + (key.equals("inactiveDays") ? 1 : 0) + ".");
                }
            }
            if (dis.getInt("inactiveDays", 21) < 7) {
                problems.add("disbanding.inactiveDays below 7 would disband towns of players on a short holiday.");
            }
            if (dis.getDouble("escalationPerWeek", 0.5) < 0) problems.add("disbanding.escalationPerWeek must be at least 0.");
            if (dis.getDouble("minimumUpkeep", 25) < 0) problems.add("disbanding.minimumUpkeep must be at least 0.");
        }
        ConfigurationSection section = config.getConfigurationSection("deliveries");
        if (section != null) {
            Set<String> used = new HashSet<>();
            for (String key : section.getKeys(false)) {
                String where = "deliveries." + key + ": ";
                if (resource(key) == null) {
                    problems.add(where + "'" + key + "' is not a faction resource.");
                }
                ConfigurationSection entry = section.getConfigurationSection(key);
                if (entry == null) {
                    problems.add(where + "must be a section with item and itemsPerUnit.");
                    continue;
                }
                Delivery delivery = Delivery.of(entry.getString("item", ""), 1);
                if (delivery == null || Factions.get() != null && DeliveryItems.hasOwnItems() && DeliveryItems.create(delivery.id(), 1) == null) {
                    problems.add(where + "item '" + entry.getString("item", "") + "' is not an item.");
                } else if (delivery.accepted().stream().anyMatch(used::contains)) {
                    problems.add(where + "item " + delivery.id() + " is already used for another resource.");
                } else {
                    used.addAll(delivery.accepted());
                }
                if (entry.contains("itemsPerUnit") && (!entry.isInt("itemsPerUnit") || entry.getInt("itemsPerUnit") < 1)) {
                    problems.add(where + "itemsPerUnit must be a whole number of at least 1.");
                }
            }
        }
        if (config.contains("hiddenResources") && !config.isList("hiddenResources")) {
            problems.add("hiddenResources must be a list.");
        }
        for (String key : config.getStringList("hiddenResources")) {
            if (resource(key) == null) problems.add("hiddenResources: '" + key + "' is not a faction resource.");
        }
        // The palettes of the builder's depot are only known on a running server.
        Factions plugin = Factions.get();
        if (problems.isEmpty() && plugin != null) problems.addAll(load(config).depotProblems(plugin.depotPrices()));
        return problems;
    }
}

package de.erethon.factions.home;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Content configuration for resting at a hearth, comfort and residents, stored in {@code home/home.yml}.
 *
 * @param furnishings kinds of furniture by ID; every kind counts once, no matter how many blocks of it there are
 * @param residents   people rescued in quests who move into towns and help the rested
 */
public record HomeConfig(boolean enabled, @NotNull Hearth hearth, @NotNull Rested rested,
                         @NotNull Map<String, Furnishing> furnishings, @NotNull Map<String, Resident> residents) {

    private static final Pattern ID = Pattern.compile("[a-z0-9_]+");
    private static final Pattern SKIN = Pattern.compile("[0-9a-f]{32,64}");

    public record Text(@NotNull String en, @NotNull String de) {
        public @NotNull String get(@NotNull Locale locale) {
            return locale.getLanguage().equals("de") && !de.isBlank() ? de : en;
        }

        static @NotNull Text load(@Nullable ConfigurationSection section, @NotNull String fallback) {
            return section == null ? new Text(fallback, "") : new Text(section.getString("en", fallback), section.getString("de", ""));
        }
    }

    /** @param refillHunger whether players get their hunger back while they rest */
    public record Hearth(int restSeconds, int radius, int furnishingRadius, boolean refillHunger) {
    }

    /**
     * @param minutesPerCompanion extra minutes for everyone else who rests at the same fire
     * @param maxCompanions       how many others count
     * @param recovery            factor on endurance recovery outside combat
     * @param experiencePerMinute how much experience is boosted for each minute of a rest; that amount waits until it is earned
     * @param experienceBonus     share of extra experience on that amount, 0.5 for 50 %
     * @param digSpeed            share by which blocks break faster, 0.15 for 15 %
     * @param noHunger            whether the rested do not get hungry
     */
    public record Rested(int baseMinutes, int maxMinutes, int minutesPerFurnishing, int minutesPerCompanion, int maxCompanions, double recovery,
                         double experiencePerMinute, double experienceBonus, double digSpeed, boolean noHunger) {
        public int companyMinutes(int companions) {
            return Math.clamp(companions, 0, maxCompanions) * minutesPerCompanion;
        }

        /**
         * How much experience is boosted after a rest. Only time gained by the rest adds to it, so returning to the fire
         * again and again does not fill it any faster.
         *
         * @param current what is left of earlier rests
         * @param left    milliseconds the player was still rested for
         * @param total   milliseconds the player is rested for now
         */
        public long refill(long current, long left, long total) {
            long full = Math.round(total / 60_000.0 * experiencePerMinute);
            long gained = Math.round(Math.max(0, total - left) / 60_000.0 * experiencePerMinute);
            return Math.max(current, Math.min(full, current + gained));
        }

        public int minutes(int furnishings) {
            return Math.min(Math.max(baseMinutes, maxMinutes), baseMinutes + furnishings * minutesPerFurnishing);
        }
    }

    public record Furnishing(@NotNull String id, @NotNull Text name, @NotNull Set<Material> blocks) {
    }

    /**
     * What a resident adds to a rest.
     *
     * @param minutes           extra minutes of being rested
     * @param gallop            factor on how long a horse can gallop
     * @param jobs              professions that the next two values apply to; empty for all
     * @param professionXp      share of extra profession XP
     * @param craftingTimeSaved share of crafting time saved
     */
    public record Perk(int minutes, double gallop, @NotNull List<String> jobs, double professionXp, double craftingTimeSaved) {
        public boolean helps(@NotNull String job) {
            return jobs.isEmpty() || jobs.contains(job);
        }
    }

    /** What a town has to bring before the resident moves in. An amount of 0 means nothing. */
    public record Gift(@NotNull String item, int amount, @NotNull Text name) {
        public boolean isNeeded() {
            return amount > 0 && !item.isBlank();
        }
    }

    public record Resident(@NotNull String id, @NotNull String name, @NotNull Text trade, @NotNull Text greeting,
                           @NotNull String skin, @NotNull Perk perk, @NotNull Gift gift) {
    }

    public static @NotNull HomeConfig load(@NotNull ConfigurationSection config) {
        Map<String, Furnishing> furnishings = new LinkedHashMap<>();
        for (Map.Entry<String, ConfigurationSection> entry : children(config, "furnishings").entrySet()) {
            Set<Material> blocks = EnumSet.noneOf(Material.class);
            entry.getValue().getStringList("blocks").forEach(pattern -> blocks.addAll(materials(pattern)));
            furnishings.put(entry.getKey(), new Furnishing(entry.getKey(),
                    Text.load(entry.getValue().getConfigurationSection("name"), entry.getKey()), blocks));
        }
        Map<String, Resident> residents = new LinkedHashMap<>();
        for (Map.Entry<String, ConfigurationSection> entry : children(config, "residents").entrySet()) {
            ConfigurationSection section = entry.getValue();
            residents.put(entry.getKey(), new Resident(entry.getKey(), section.getString("name", entry.getKey()),
                    Text.load(section.getConfigurationSection("trade"), ""), Text.load(section.getConfigurationSection("greeting"), ""),
                    section.getString("skin", ""),
                    new Perk(section.getInt("perk.minutes"), section.getDouble("perk.gallop", 1), List.copyOf(section.getStringList("perk.jobs")),
                            section.getDouble("perk.professionXp"), section.getDouble("perk.craftingTimeSaved")),
                    new Gift(section.getString("gift.item", ""), section.getInt("gift.amount"),
                            Text.load(section.getConfigurationSection("gift.name"), section.getString("gift.item", "")))));
        }
        return new HomeConfig(config.getBoolean("enabled", true),
                new Hearth(config.getInt("hearth.restSeconds", 12), config.getInt("hearth.radius", 5), config.getInt("hearth.furnishingRadius", 10),
                        config.getBoolean("hearth.refillHunger", true)),
                new Rested(config.getInt("rested.baseMinutes", 30), config.getInt("rested.maxMinutes", 60), config.getInt("rested.minutesPerFurnishing", 3),
                        config.getInt("rested.minutesPerCompanion", 5), config.getInt("rested.maxCompanions", 4), config.getDouble("rested.recovery", 1.5),
                        config.getDouble("rested.experiencePerMinute", 10), config.getDouble("rested.experienceBonus", 0.5),
                        config.getDouble("rested.digSpeed", 0.15), config.getBoolean("rested.noHunger", true)),
                furnishings, residents);
    }

    public static @NotNull List<String> validate(@NotNull ConfigurationSection config) {
        return validate(config, Material::isBlock);
    }

    static @NotNull List<String> validate(@NotNull ConfigurationSection config, @NotNull Predicate<Material> isBlock) {
        List<String> problems = new ArrayList<>();
        range(problems, config, "hearth.restSeconds", 12, 2, 120);
        range(problems, config, "hearth.radius", 5, 1, 8);
        range(problems, config, "hearth.furnishingRadius", 10, 1, 16);
        range(problems, config, "rested.baseMinutes", 30, 1, 240);
        range(problems, config, "rested.maxMinutes", 60, 1, 240);
        range(problems, config, "rested.minutesPerFurnishing", 3, 0, 60);
        range(problems, config, "rested.recovery", 1.5, 1, 3);
        range(problems, config, "rested.minutesPerCompanion", 5, 0, 60);
        range(problems, config, "rested.maxCompanions", 4, 0, 20);
        range(problems, config, "rested.experiencePerMinute", 10, 0, 1000);
        range(problems, config, "rested.experienceBonus", 0.5, 0, 2);
        range(problems, config, "rested.digSpeed", 0.15, 0, 1);
        for (String key : List.of("hearth.refillHunger", "rested.noHunger")) {
            if (config.isSet(key) && !config.isBoolean(key)) problems.add(key + " must be true or false.");
        }
        if (config.getInt("rested.maxMinutes", 60) < config.getInt("rested.baseMinutes", 30)) {
            problems.add("rested.maxMinutes must not be shorter than rested.baseMinutes.");
        }
        children(config, "furnishings").forEach((id, section) -> {
            String path = "furnishings." + id;
            id(problems, path, id);
            text(problems, section, path, "name");
            List<String> patterns = section.getStringList("blocks");
            if (patterns.isEmpty()) problems.add(path + " needs at least one block.");
            for (String pattern : patterns) {
                if (materials(pattern).stream().noneMatch(isBlock)) problems.add(path + ": no block matches '" + pattern + "'.");
            }
        });
        children(config, "residents").forEach((id, section) -> {
            String path = "residents." + id;
            id(problems, path, id);
            if (section.getString("name", "").isBlank()) problems.add(path + ".name is missing.");
            text(problems, section, path, "trade");
            text(problems, section, path, "greeting");
            String skin = section.getString("skin", "");
            if (!skin.isBlank() && !SKIN.matcher(skin).matches()) {
                problems.add(path + ".skin must be the ID at the end of a textures.minecraft.net address.");
            }
            range(problems, section, path, "perk.minutes", 0, 0, 120);
            range(problems, section, path, "perk.gallop", 1, 1, 5);
            range(problems, section, path, "perk.professionXp", 0, 0, 1);
            range(problems, section, path, "perk.craftingTimeSaved", 0, 0, 0.9);
            if (section.getInt("perk.minutes") <= 0 && section.getDouble("perk.gallop", 1) <= 1
                    && section.getDouble("perk.professionXp") <= 0 && section.getDouble("perk.craftingTimeSaved") <= 0) {
                problems.add(path + ".perk does nothing: set at least one value.");
            }
            range(problems, section, path, "gift.amount", 0, 0, 2304);
            if (section.getInt("gift.amount") > 0) {
                if (!section.getString("gift.item", "").matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
                    problems.add(path + ".gift.item must be an item ID such as erethon:steel_ingot.");
                }
                text(problems, section, path, "gift.name");
            }
        });
        return problems;
    }

    /** All materials whose ID matches, with * for any text. */
    static @NotNull Set<Material> materials(@NotNull String pattern) {
        String id = pattern.toLowerCase(Locale.ROOT).replace("minecraft:", "");
        Predicate<String> matches = Pattern.compile(Arrays.stream(id.split("\\*", -1)).map(Pattern::quote)
                .reduce((a, b) -> a + ".*" + b).orElse("")).asMatchPredicate();
        Set<Material> result = EnumSet.noneOf(Material.class);
        for (Material material : Material.values()) {
            if (!material.isLegacy() && matches.test(material.name().toLowerCase(Locale.ROOT))) {
                result.add(material);
            }
        }
        return result;
    }

    /** The kinds of furniture among the given blocks, in the order of the config. */
    public @NotNull List<Furnishing> furnishingsAmong(@NotNull Collection<Material> blocks) {
        return furnishings.values().stream().filter(kind -> kind.blocks().stream().anyMatch(blocks::contains)).toList();
    }

    private static Map<String, ConfigurationSection> children(ConfigurationSection config, String key) {
        Map<String, ConfigurationSection> children = new LinkedHashMap<>();
        ConfigurationSection parent = config.getConfigurationSection(key);
        if (parent != null) {
            for (String id : parent.getKeys(false)) {
                ConfigurationSection child = parent.getConfigurationSection(id);
                if (child != null) children.put(id, child);
            }
        }
        return children;
    }

    private static void id(List<String> problems, String path, String id) {
        if (!ID.matcher(id).matches()) problems.add(path + ": IDs may only use a-z, 0-9 and _.");
    }

    private static void text(List<String> problems, ConfigurationSection section, String path, String key) {
        if (section.getString(key + ".en", "").isBlank()) problems.add(path + "." + key + ".en is missing.");
    }

    private static void range(List<String> problems, ConfigurationSection section, String key, double fallback, double min, double max) {
        range(problems, section, "", key, fallback, min, max);
    }

    private static void range(List<String> problems, ConfigurationSection section, String path, String key, double fallback, double min, double max) {
        double value = section.getDouble(key, fallback);
        if (section.isSet(key) && !(section.get(key) instanceof Number) || !(value >= min && value <= max)) {
            problems.add((path.isEmpty() ? "" : path + ".") + key + " must be a number from " + plain(min) + " to " + plain(max) + ".");
        }
    }

    private static String plain(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
    }
}

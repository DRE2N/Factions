package de.erethon.factions.war;

import de.erethon.factions.economy.resource.Resource;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Content configuration for war objectives, stored in {@code war/upgrades.yml}:
 * the front depot capacity per objective tier and the cost of every upgrade level.
 * <p>
 * Upgrade costs are paid from the objective's front depot (materiel and supplies)
 * and from the operating faction's account (herone).
 */
public final class WarUpgradeConfig {

    public static final String HERONE = "herone";
    public static final String SUPPLIES = "supplies";
    public static final int MAX_LEVELS = 10;

    private final Map<WarObjectiveTier, Integer> depotCapacity;
    private final Map<WarObjectiveUpgrade, List<UpgradeCost>> levels;
    private final List<Resource> supplyRations;

    private WarUpgradeConfig(Map<WarObjectiveTier, Integer> depotCapacity, Map<WarObjectiveUpgrade, List<UpgradeCost>> levels, List<Resource> supplyRations) {
        this.depotCapacity = depotCapacity;
        this.levels = levels;
        this.supplyRations = supplyRations;
    }

    /**
     * The cost of one upgrade level.
     *
     * @param herone    paid from the operating faction's account
     * @param supplies  paid from the depot's repair supplies
     * @param materiel  paid from the depot's materiel store
     */
    public record UpgradeCost(int herone, int supplies, @NotNull Map<Resource, Integer> materiel) {

        public static final UpgradeCost FREE = new UpgradeCost(0, 0, Map.of());

        public @NotNull UpgradeCost scaled(double factor) {
            Map<Resource, Integer> scaledMateriel = new EnumMap<>(Resource.class);
            materiel.forEach((resource, amount) -> scaledMateriel.put(resource, (int) Math.ceil(amount * factor)));
            return new UpgradeCost((int) Math.ceil(herone * factor), (int) Math.ceil(supplies * factor), scaledMateriel);
        }

        /**
         * @return a readable cost line like "40 weapons, 20 armor, 100 herone"
         */
        public @NotNull String describe() {
            List<String> parts = new ArrayList<>();
            materiel.forEach((resource, amount) -> parts.add(amount + " " + resource.getId()));
            if (supplies > 0) {
                parts.add(supplies + " " + SUPPLIES);
            }
            if (herone > 0) {
                parts.add(herone + " " + HERONE);
            }
            return parts.isEmpty() ? "free" : String.join(", ", parts);
        }
    }

    /* Loading */

    public static @NotNull WarUpgradeConfig load(@NotNull File file) {
        if (!file.exists()) {
            return defaults();
        }
        return load(YamlConfiguration.loadConfiguration(file));
    }

    /**
     * Loads the configuration leniently: invalid entries are skipped and missing values
     * fall back to the built-in defaults. Use {@link #validate(ConfigurationSection)} to report problems.
     */
    public static @NotNull WarUpgradeConfig load(@NotNull ConfigurationSection config) {
        WarUpgradeConfig defaults = defaults();
        Map<WarObjectiveTier, Integer> capacity = new EnumMap<>(defaults.depotCapacity);
        ConfigurationSection capacitySection = config.getConfigurationSection("depotCapacity");
        if (capacitySection != null) {
            for (String key : capacitySection.getKeys(false)) {
                WarObjectiveTier tier = WarObjectiveTier.getByName(key);
                if (tier != null) {
                    capacity.put(tier, Math.max(0, capacitySection.getInt(key)));
                }
            }
        }
        Map<WarObjectiveUpgrade, List<UpgradeCost>> levels = new EnumMap<>(defaults.levels);
        ConfigurationSection upgradesSection = config.getConfigurationSection("upgrades");
        if (upgradesSection != null) {
            for (String key : upgradesSection.getKeys(false)) {
                WarObjectiveUpgrade upgrade = WarObjectiveUpgrade.getByName(key);
                ConfigurationSection levelsSection = upgradesSection.getConfigurationSection(key + ".levels");
                if (upgrade == null || levelsSection == null) {
                    continue;
                }
                List<UpgradeCost> costs = new ArrayList<>();
                for (int level = 1; level <= MAX_LEVELS; level++) {
                    ConfigurationSection levelSection = levelsSection.getConfigurationSection(String.valueOf(level));
                    if (levelSection == null) {
                        break;
                    }
                    costs.add(parseCost(levelSection, null));
                }
                if (!costs.isEmpty()) {
                    levels.put(upgrade, List.copyOf(costs));
                }
            }
        }
        List<Resource> rations = defaults.supplyRations;
        if (config.isList("supplyRations")) {
            List<Resource> parsed = new ArrayList<>();
            for (String id : config.getStringList("supplyRations")) {
                Resource resource = Resource.getById(id);
                if (resource != null && !parsed.contains(resource)) {
                    parsed.add(resource);
                }
            }
            rations = List.copyOf(parsed);
        }
        return new WarUpgradeConfig(Collections.unmodifiableMap(capacity), Collections.unmodifiableMap(levels), rations);
    }

    /**
     * @return a list of human-readable problems; empty if the configuration is valid
     */
    public static @NotNull List<String> validate(@NotNull ConfigurationSection config) {
        List<String> errors = new ArrayList<>();
        int maxCapacity = 0;
        ConfigurationSection capacitySection = config.getConfigurationSection("depotCapacity");
        if (capacitySection == null) {
            errors.add("Missing 'depotCapacity' section.");
        } else {
            for (String key : capacitySection.getKeys(false)) {
                if (WarObjectiveTier.getByName(key) == null) {
                    errors.add("depotCapacity: unknown objective tier '" + key + "'.");
                    continue;
                }
                if (!capacitySection.isInt(key) || capacitySection.getInt(key) < 0) {
                    errors.add("depotCapacity." + key + " must be a whole number of 0 or more.");
                    continue;
                }
                maxCapacity = Math.max(maxCapacity, capacitySection.getInt(key));
            }
            for (WarObjectiveTier tier : WarObjectiveTier.values()) {
                // Files from before castles stay valid
                if (!capacitySection.contains(tier.name()) && tier != WarObjectiveTier.CASTLE) {
                    errors.add("depotCapacity: missing tier '" + tier.name() + "'.");
                }
            }
        }
        if (config.contains("supplyRations")) {
            if (!config.isList("supplyRations")) {
                errors.add("supplyRations must be a list of resource ids.");
            } else {
                for (String id : config.getStringList("supplyRations")) {
                    if (Resource.getById(id) == null) {
                        errors.add("supplyRations: unknown resource '" + id + "'.");
                    }
                }
            }
        }
        ConfigurationSection upgradesSection = config.getConfigurationSection("upgrades");
        if (upgradesSection == null) {
            errors.add("Missing 'upgrades' section.");
            return errors;
        }
        for (String key : upgradesSection.getKeys(false)) {
            WarObjectiveUpgrade upgrade = WarObjectiveUpgrade.getByName(key);
            if (upgrade == null) {
                errors.add("upgrades: unknown upgrade '" + key + "'.");
                continue;
            }
            ConfigurationSection levelsSection = upgradesSection.getConfigurationSection(key + ".levels");
            if (levelsSection == null || levelsSection.getKeys(false).isEmpty()) {
                errors.add(key + ": needs at least one entry under 'levels'.");
                continue;
            }
            int expected = 1;
            for (String levelKey : levelsSection.getKeys(false)) {
                String path = key + ".levels." + levelKey;
                if (!levelKey.equals(String.valueOf(expected))) {
                    errors.add(path + ": levels must be numbered 1, 2, 3, ... without gaps (expected " + expected + ").");
                    break;
                }
                if (expected > MAX_LEVELS) {
                    errors.add(key + ": at most " + MAX_LEVELS + " levels are supported.");
                    break;
                }
                ConfigurationSection levelSection = levelsSection.getConfigurationSection(levelKey);
                if (levelSection == null) {
                    errors.add(path + ": must be a map of cost entries, for example 'stone: 200'.");
                    expected++;
                    continue;
                }
                List<String> levelErrors = new ArrayList<>();
                UpgradeCost cost = parseCost(levelSection, levelErrors);
                levelErrors.forEach(error -> errors.add(path + ": " + error));
                if (maxCapacity > 0) {
                    for (Map.Entry<Resource, Integer> entry : cost.materiel().entrySet()) {
                        if (entry.getValue() > maxCapacity) {
                            errors.add(path + ": needs " + entry.getValue() + " " + entry.getKey().getId()
                                    + ", but no depot holds more than " + maxCapacity + ". The level could never be bought.");
                        }
                    }
                    if (cost.supplies() > maxCapacity) {
                        errors.add(path + ": needs " + cost.supplies() + " supplies, but no depot holds more than " + maxCapacity + ".");
                    }
                }
                expected++;
            }
        }
        for (WarObjectiveUpgrade upgrade : WarObjectiveUpgrade.values()) {
            if (!containsIgnoreCase(upgradesSection, upgrade.name()) && upgrade != WarObjectiveUpgrade.GATE_STRENGTH) {
                errors.add("upgrades: missing upgrade '" + upgrade.name() + "'. The built-in default cost is used.");
            }
        }
        return errors;
    }

    private static boolean containsIgnoreCase(ConfigurationSection section, String key) {
        return section.getKeys(false).stream().anyMatch(existing -> existing.equalsIgnoreCase(key));
    }

    private static UpgradeCost parseCost(ConfigurationSection section, @Nullable List<String> errors) {
        int herone = 0;
        int supplies = 0;
        Map<Resource, Integer> materiel = new LinkedHashMap<>();
        for (String key : section.getKeys(false)) {
            if (!section.isInt(key) || section.getInt(key) < 0) {
                if (errors != null) {
                    errors.add("'" + key + "' must be a whole number of 0 or more.");
                }
                continue;
            }
            int amount = section.getInt(key);
            String normalized = key.toLowerCase(Locale.ROOT);
            if (normalized.equals(HERONE)) {
                herone = amount;
            } else if (normalized.equals(SUPPLIES)) {
                supplies = amount;
            } else {
                Resource resource = Resource.getById(normalized);
                if (resource == null) {
                    if (errors != null) {
                        errors.add("unknown cost '" + key + "'. Use a resource id, 'supplies' or 'herone'.");
                    }
                    continue;
                }
                if (amount > 0) {
                    materiel.put(resource, amount);
                }
            }
        }
        Map<Resource, Integer> ordered = new EnumMap<>(Resource.class);
        ordered.putAll(materiel);
        return new UpgradeCost(herone, supplies, Collections.unmodifiableMap(ordered));
    }

    /* Defaults (mirrors defaults/upgrades.yml) */

    public static @NotNull WarUpgradeConfig defaults() {
        Map<WarObjectiveTier, Integer> capacity = new EnumMap<>(WarObjectiveTier.class);
        capacity.put(WarObjectiveTier.CAMP, 250);
        capacity.put(WarObjectiveTier.TOWER, 500);
        capacity.put(WarObjectiveTier.CASTLE, 700);
        capacity.put(WarObjectiveTier.FORTRESS, 800);
        capacity.put(WarObjectiveTier.CAPITAL, 1200);
        Map<WarObjectiveUpgrade, List<UpgradeCost>> levels = new EnumMap<>(WarObjectiveUpgrade.class);
        levels.put(WarObjectiveUpgrade.POINT_VALUE, linear(new UpgradeCost(500, 0, Map.of()), 3));
        levels.put(WarObjectiveUpgrade.CRYSTAL_CAPACITY, linear(new UpgradeCost(0, 60, Map.of(Resource.MITHRIL, 5)), 3));
        levels.put(WarObjectiveUpgrade.CRYSTAL_RECHARGE, linear(new UpgradeCost(0, 60, Map.of(Resource.MITHRIL, 5)), 3));
        levels.put(WarObjectiveUpgrade.GATE_STRENGTH, linear(new UpgradeCost(0, 40, Map.of(Resource.WOOD, 150)), 3));
        levels.put(WarObjectiveUpgrade.REPAIR_RATE, linear(new UpgradeCost(0, 0, Map.of(Resource.STONE, 200, Resource.WOOD, 100)), 3));
        levels.put(WarObjectiveUpgrade.OBJECTIVE_GUARDS, linear(new UpgradeCost(100, 0, Map.of(Resource.WEAPONS, 40, Resource.ARMOR, 20)), 3));
        levels.put(WarObjectiveUpgrade.WAYPOINT, List.of(new UpgradeCost(500, 80, Map.of(Resource.BRICKS, 150))));
        List<Resource> rations = List.of(Resource.BREAD, Resource.MEAT, Resource.CHEESE, Resource.FISH, Resource.BEER);
        return new WarUpgradeConfig(Collections.unmodifiableMap(capacity), Collections.unmodifiableMap(levels), rations);
    }

    private static List<UpgradeCost> linear(UpgradeCost base, int maxLevel) {
        List<UpgradeCost> costs = new ArrayList<>();
        for (int level = 1; level <= maxLevel; level++) {
            // Each level costs 50% more than the one before it: 1.0, 1.5, 2.0, ...
            costs.add(base.scaled(1.0 + (level - 1) * 0.5));
        }
        return List.copyOf(costs);
    }

    /* Getters */

    public int getDepotCapacity(@NotNull WarObjectiveTier tier) {
        return depotCapacity.getOrDefault(tier, 0);
    }

    /**
     * @return the town resources that are packed into repair supplies (1 unit = 1 supply)
     */
    public @NotNull List<Resource> getSupplyRations() {
        return supplyRations;
    }

    /**
     * @return every town resource some upgrade level asks for, in resource order. These are the
     * goods worth sending to a front depot.
     */
    public @NotNull List<Resource> getMaterielResources() {
        java.util.EnumSet<Resource> used = java.util.EnumSet.noneOf(Resource.class);
        levels.values().forEach(costs -> costs.forEach(cost -> used.addAll(cost.materiel().keySet())));
        return List.copyOf(used);
    }

    public int getMaxLevel(@NotNull WarObjectiveUpgrade upgrade) {
        return levels.getOrDefault(upgrade, List.of()).size();
    }

    /**
     * @return the cost of the given level (1-based), or {@code null} if the level does not exist
     */
    public @Nullable UpgradeCost getCost(@NotNull WarObjectiveUpgrade upgrade, int level) {
        List<UpgradeCost> costs = levels.getOrDefault(upgrade, List.of());
        if (level < 1 || level > costs.size()) {
            return null;
        }
        return costs.get(level - 1);
    }
}

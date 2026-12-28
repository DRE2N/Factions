package de.erethon.factions.region.living;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * living.yml: the regions that nobody can claim, and what happens in them.
 *
 * @param friends mobs that need help, for rescues and escorts
 */
public record LivingConfig(boolean enabled, @NotNull ActiveRegions active, @NotNull ThreatRules threat, @NotNull InfluenceRules influence,
                           @NotNull IncidentRules incidents, @NotNull ContractRules contracts, @NotNull HotspotRules hotspot, @NotNull LeaderRules leaders,
                           @NotNull List<String> friends, @NotNull Map<String, Theme> themes) {

    /** How many regions of each alliance are active. */
    public record ActiveRegions(int minimum, int maximum, int playersPerRegion) {

        int target(int online) {
            return Math.min(maximum, minimum + online / Math.max(1, playersPerRegion));
        }
    }

    public record ThreatRules(double risePerHour, double occupiedNeighbour, double leader, double completed, double failed, double contract,
                              double leaderDefeated, double caravanArrived, double lostBattle, double caravanLoss) {
    }

    public record InfluenceRules(double perPlayer, double maximumPerIncident, double homeShare, double driftPerDay, int tolerated, int present, int dominant,
                                 double presentBonus, int dominantSupplies) {
    }

    public record IncidentRules(int radius, double chance, int perRegion, int cooldownMinutes, int contractCooldownMinutes, int sitesPerRegion) {
    }

    /** @param reach how many levels a contract may start above a player */
    public record ContractRules(boolean enabled, int home, int foreign, int solo, int group, double groupBonus, int reach, @NotNull List<Band> bands) {

        /** The band for a level, the nearest one if none has it. */
        public @NotNull Band band(int level) {
            Band found = bands.getFirst();
            for (Band band : bands) {
                if (level >= band.from()) found = band;
            }
            return found;
        }
    }

    /** What players of similar level are paid.
     * @param xp percent of a level */
    public record Band(int from, int to, int xp, int supplies, @NotNull Map<String, Integer> items) {
    }

    /**
     * The contract that all alliances share.
     *
     * @param everyMinutes   how often there is a new one
     * @param arrivalMinutes how long players have to get there before it begins
     * @param openMinutes    how long it can be done after that
     * @param bonus          extra pay, 0.5 for half as much again
     */
    public record HotspotRules(boolean enabled, int everyMinutes, int arrivalMinutes, int openMinutes, double bonus) {
    }

    public record LeaderRules(int maximumPerAlliance, double chance, int moveDays, int finaleAfterMoves, @NotNull String finaleEvent) {
    }

    public static @NotNull LivingConfig load(@NotNull ConfigurationSection config) {
        ConfigurationSection active = section(config, "activeRegions");
        ConfigurationSection threat = section(config, "threat");
        ConfigurationSection influence = section(config, "influence");
        ConfigurationSection incidents = section(config, "incidents");
        ConfigurationSection contracts = section(config, "contracts");
        ConfigurationSection hotspot = section(config, "hotspot");
        ConfigurationSection leaders = section(config, "leaders");
        int minimum = Math.clamp(active.getInt("minimum", 4), 0, 30);
        List<Band> bands = new ArrayList<>();
        for (Map<?, ?> entry : contracts.getMapList("bands")) {
            int from = whole(entry.get("from"), 1);
            Map<String, Integer> items = new LinkedHashMap<>();
            if (entry.get("items") instanceof Map<?, ?> map) map.forEach((id, amount) -> items.put(id.toString(), Math.max(1, whole(amount, 1))));
            bands.add(new Band(from, Math.max(from, whole(entry.get("to"), 100)), Math.clamp(whole(entry.get("xp"), 0), 0, 100), Math.max(0, whole(entry.get("supplies"), 0)), items));
        }
        if (bands.isEmpty()) bands.add(new Band(1, 100, 3, 2, Map.of()));
        bands.sort(java.util.Comparator.comparingInt(Band::from));
        Map<String, Theme> themes = new LinkedHashMap<>();
        ConfigurationSection definitions = section(config, "themes");
        for (String id : definitions.getKeys(false)) {
            ConfigurationSection definition = definitions.getConfigurationSection(id);
            if (definition == null) continue;
            List<String> problems = new ArrayList<>();
            Theme.validate(id, definition, problems);
            // One broken group of enemies must not stop the others.
            if (problems.isEmpty()) themes.put(id, Theme.load(id, definition));
        }
        return new LivingConfig(config.getBoolean("enabled", true) && !themes.isEmpty(),
                new ActiveRegions(minimum, Math.clamp(active.getInt("maximum", 6), minimum, 30), Math.clamp(active.getInt("playersPerRegion", 10), 1, 500)),
                new ThreatRules(number(threat, "risePerHour", 1, 100), number(threat, "occupiedNeighbour", 0.5, 100), number(threat, "leader", 0.5, 100),
                        number(threat, "completed", 8, 100), number(threat, "failed", 4, 100), number(threat, "contract", 3, 100), number(threat, "leaderDefeated", 25, 100),
                        number(threat, "caravanArrived", 3, 100), number(threat, "lostBattle", 10, 100), number(threat, "caravanLoss", 0.1, 1)),
                new InfluenceRules(number(influence, "perPlayer", 0.5, 100), number(influence, "maximumPerIncident", 2, 100), number(influence, "homeShare", 60, 100),
                        number(influence, "driftPerDay", 2, 100), Math.clamp(influence.getInt("tolerated", 25), 0, 100), Math.clamp(influence.getInt("present", 35), 0, 100),
                        Math.clamp(influence.getInt("dominant", 50), 0, 100), number(influence, "presentBonus", 0.1, 5), Math.clamp(influence.getInt("dominantSupplies", 5), 0, 10_000)),
                new IncidentRules(Math.clamp(incidents.getInt("radius", 64), 24, 96), number(incidents, "chance", 0.1, 1), Math.clamp(incidents.getInt("perRegion", 2), 1, 10),
                        Math.clamp(incidents.getInt("cooldownMinutes", 20), 1, 1440), Math.clamp(incidents.getInt("contractCooldownMinutes", 3), 1, 1440),
                        Math.clamp(incidents.getInt("sitesPerRegion", 6), 1, 30)),
                new ContractRules(contracts.getBoolean("enabled", true), Math.clamp(contracts.getInt("home", 5), 0, 10), Math.clamp(contracts.getInt("foreign", 3), 0, 10),
                        Math.clamp(contracts.getInt("solo", 3), 0, 10), Math.clamp(contracts.getInt("group", 2), 0, 10), number(contracts, "groupBonus", 0.5, 10),
                        Math.clamp(contracts.getInt("reach", 2), 0, 100), List.copyOf(bands)),
                new HotspotRules(hotspot.getBoolean("enabled", true), Math.clamp(hotspot.getInt("everyMinutes", 60), 10, 1440), Math.clamp(hotspot.getInt("arrivalMinutes", 10), 0, 60),
                        Math.clamp(hotspot.getInt("openMinutes", 35), 5, 1440), number(hotspot, "bonus", 0.5, 10)),
                new LeaderRules(Math.clamp(leaders.getInt("maximumPerAlliance", 2), 0, 20), number(leaders, "chance", 0.35, 1), Math.clamp(leaders.getInt("moveDays", 2), 1, 60),
                        Math.clamp(leaders.getInt("finaleAfterMoves", 3), 1, 50), leaders.getString("finaleEvent", "")),
                List.copyOf(config.getStringList("friends")), Map.copyOf(themes));
    }

    public static @NotNull List<String> validate(@NotNull ConfigurationSection config) {
        List<String> problems = new ArrayList<>();
        if (!config.isBoolean("enabled")) problems.add("enabled must be true or false.");
        check(config, "activeRegions", problems, (section, path) -> {
            integer(section, "minimum", 0, 30, path, problems);
            integer(section, "maximum", 0, 30, path, problems);
            integer(section, "playersPerRegion", 1, 500, path, problems);
            if (section.getInt("minimum") > section.getInt("maximum")) problems.add("activeRegions needs a maximum that is not below the minimum.");
        });
        check(config, "threat", problems, (section, path) -> {
            for (String key : List.of("risePerHour", "occupiedNeighbour", "leader", "completed", "failed", "contract", "leaderDefeated", "caravanArrived", "lostBattle")) {
                decimal(section, key, 0, 100, path, problems);
            }
            decimal(section, "caravanLoss", 0, 1, path, problems);
        });
        check(config, "influence", problems, (section, path) -> {
            for (String key : List.of("perPlayer", "maximumPerIncident", "homeShare", "driftPerDay")) decimal(section, key, 0, 100, path, problems);
            for (String key : List.of("tolerated", "present", "dominant")) integer(section, key, 0, 100, path, problems);
            decimal(section, "presentBonus", 0, 5, path, problems);
            integer(section, "dominantSupplies", 0, 10_000, path, problems);
            if (section.getInt("tolerated") > section.getInt("present") || section.getInt("present") > section.getInt("dominant")) {
                problems.add("influence needs tolerated, present and dominant in rising order.");
            }
        });
        check(config, "incidents", problems, (section, path) -> {
            integer(section, "radius", 24, 96, path, problems);
            decimal(section, "chance", 0, 1, path, problems);
            integer(section, "perRegion", 1, 10, path, problems);
            integer(section, "cooldownMinutes", 1, 1440, path, problems);
            integer(section, "contractCooldownMinutes", 1, 1440, path, problems);
            integer(section, "sitesPerRegion", 1, 30, path, problems);
        });
        check(config, "contracts", problems, (section, path) -> {
            if (!section.isBoolean("enabled")) problems.add("contracts.enabled must be true or false.");
            for (String key : List.of("home", "foreign", "solo", "group")) integer(section, key, 0, 10, path, problems);
            decimal(section, "groupBonus", 0, 10, path, problems);
            if (section.contains("reach")) integer(section, "reach", 0, 100, path, problems);
            if (section.getInt("solo") + section.getInt("group") > section.getInt("home") + section.getInt("foreign")) {
                problems.add("contracts has more solo and group contracts than there are contracts in all.");
            }
            validateBands(section, problems);
        });
        if (config.contains("hotspot")) check(config, "hotspot", problems, (section, path) -> {
            if (!section.isBoolean("enabled")) problems.add("hotspot.enabled must be true or false.");
            integer(section, "everyMinutes", 10, 1440, path, problems);
            integer(section, "arrivalMinutes", 0, 60, path, problems);
            integer(section, "openMinutes", 5, 1440, path, problems);
            decimal(section, "bonus", 0, 10, path, problems);
            if (section.getInt("arrivalMinutes") + section.getInt("openMinutes") > section.getInt("everyMinutes")) {
                problems.add("hotspot.everyMinutes must leave enough time for arriving and for the contract itself.");
            }
        });
        check(config, "leaders", problems, (section, path) -> {
            integer(section, "maximumPerAlliance", 0, 20, path, problems);
            decimal(section, "chance", 0, 1, path, problems);
            integer(section, "moveDays", 1, 60, path, problems);
            integer(section, "finaleAfterMoves", 1, 50, path, problems);
        });
        if (config.getStringList("friends").isEmpty()) problems.add("friends needs at least one mob.");
        check(config, "themes", problems, (section, path) -> {
            if (section.getKeys(false).isEmpty()) problems.add("themes needs at least one group of enemies.");
            for (String id : section.getKeys(false)) {
                ConfigurationSection theme = section.getConfigurationSection(id);
                if (theme == null) problems.add("themes." + id + " must be a section.");
                else Theme.validate(id, theme, problems);
            }
        });
        return problems;
    }

    private static void validateBands(ConfigurationSection contracts, List<String> problems) {
        List<Map<?, ?>> bands = contracts.getMapList("bands");
        if (bands.isEmpty()) problems.add("contracts.bands needs at least one entry.");
        int next = 1;
        for (Map<?, ?> band : bands) {
            if (!(band.get("from") instanceof Integer from) || !(band.get("to") instanceof Integer to) || from > to) {
                problems.add("contracts.bands need whole numbers for from and to, with to not below from.");
                return;
            }
            if (from != next) problems.add("contracts.bands must follow each other without a gap. One should start at level " + next + ", not " + from + ".");
            next = to + 1;
            for (String key : List.of("xp", "supplies")) {
                if (!(band.get(key) instanceof Integer amount) || amount < 0) problems.add("contracts.bands from level " + from + " needs " + key + " as a whole number, 0 or more.");
            }
            if (band.get("xp") instanceof Integer share && share > 100) problems.add("contracts.bands from level " + from + ": xp is a percentage of a level, 100 at most.");
            if (!(band.get("items") instanceof Map<?, ?> items)) {
                if (band.get("items") != null) problems.add("contracts.bands from level " + from + " needs items as pairs of item and amount.");
            } else if (items.values().stream().anyMatch(amount -> !(amount instanceof Integer number) || number < 1)) {
                problems.add("contracts.bands from level " + from + " has an item without an amount of 1 or more.");
            }
        }
    }

    /** The enemies for a region: those made for its level, else the nearest. Always the same for the same region and seed. */
    public @NotNull Theme themeFor(int level, long seed) {
        Collection<Theme> all = themes.values().stream().sorted(java.util.Comparator.comparing(Theme::id)).toList();
        int nearest = all.stream().mapToInt(theme -> theme.distance(level)).min().orElseThrow();
        List<Theme> fitting = all.stream().filter(theme -> theme.distance(level) == nearest).toList();
        return fitting.get(new java.util.Random(seed).nextInt(fitting.size()));
    }

    private interface Check {
        void run(ConfigurationSection section, String path);
    }

    private static void check(ConfigurationSection config, String key, List<String> problems, Check check) {
        ConfigurationSection section = config.getConfigurationSection(key);
        if (section == null) problems.add("Missing '" + key + "' section.");
        else check.run(section, key + ".");
    }

    private static ConfigurationSection section(ConfigurationSection config, String key) {
        ConfigurationSection section = config.getConfigurationSection(key);
        return section == null ? new MemoryConfiguration() : section;
    }

    private static int whole(Object value, int fallback) {
        return value instanceof Number number ? number.intValue() : fallback;
    }

    private static double number(ConfigurationSection config, String key, double fallback, double max) {
        return Math.clamp(config.getDouble(key, fallback), 0, max);
    }

    static void integer(ConfigurationSection config, String key, int min, int max, String path, List<String> problems) {
        if (!config.isInt(key)) problems.add(path + key + " must be a whole number.");
        else if (config.getInt(key) < min || config.getInt(key) > max) problems.add(path + key + " must be between " + min + " and " + max + ".");
    }

    private static void decimal(ConfigurationSection config, String key, double min, double max, String path, List<String> problems) {
        if (!(config.get(key) instanceof Number number)) problems.add(path + key + " must be a number.");
        else if (number.doubleValue() < min || number.doubleValue() > max) problems.add(path + key + " must be between " + min + " and " + max + ".");
    }
}

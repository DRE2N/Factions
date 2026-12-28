package de.erethon.factions.war.campaign;

import de.erethon.factions.economy.resource.Resource;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Content configuration for the war campaign, stored in {@code war/campaign.yml}:
 * resource nodes in war regions, the alliance war effort board, contribution tracks and the weekly chronicle.
 * Hermes edits this file and calls {@link #validate(ConfigurationSection)} before publishing.
 */
public final class CampaignConfig {

    /** Goal key for supplies (rations), next to the resource IDs. */
    public static final String SUPPLIES = "supplies";
    public static final int MAX_TIERS = 5;
    public static final int MAX_GOALS = 10;

    /**
     * A kind of resource node. War regions place nodes as resource structures with {@code node: <id>}.
     *
     * @param production goods added to every town of the holding alliance on each payday
     * @param palettes   build palette IDs that only open for towns whose alliance holds such a node
     */
    public record NodeType(@NotNull String id, @NotNull String displayName, @NotNull Material icon,
                           @NotNull Map<Resource, Integer> production, @NotNull List<String> palettes) {
    }

    /**
     * One tier of the war effort board.
     *
     * @param factor          multiple of the goals needed for this tier
     * @param chestCapacity   extra war chest capacity per good while the tier is reached
     * @param nodeProduction  extra share of resource node production, 0.25 = +25%
     * @param upgradeDiscount share taken off front upgrade costs, 0.1 = 10% cheaper
     */
    public record Tier(@NotNull String name, double factor, int chestCapacity, double nodeProduction, double upgradeDiscount) {
    }

    private final Map<String, NodeType> nodes;
    private final Map<String, Integer> goals;
    private final List<Tier> tiers;
    private final int dailyTownCap;
    private final double leaderFactor;
    private final Map<String, Integer> trackPoints;
    private final Map<WarTrack, List<Map.Entry<Integer, String>>> titles;
    private final boolean chronicleEnabled;
    private final DayOfWeek chronicleDay;
    private final int chronicleHour;
    private final String chronicleChannel;
    private double councilGuardHealth = 0.10;
    private double councilRepairSaving = 0.25;

    private CampaignConfig(Map<String, NodeType> nodes, Map<String, Integer> goals, List<Tier> tiers, int dailyTownCap,
                           double leaderFactor, Map<String, Integer> trackPoints, Map<WarTrack, List<Map.Entry<Integer, String>>> titles,
                           boolean chronicleEnabled, DayOfWeek chronicleDay, int chronicleHour, String chronicleChannel) {
        this.nodes = Collections.unmodifiableMap(nodes);
        this.goals = Collections.unmodifiableMap(goals);
        this.tiers = List.copyOf(tiers);
        this.dailyTownCap = dailyTownCap;
        this.leaderFactor = leaderFactor;
        this.trackPoints = Collections.unmodifiableMap(trackPoints);
        this.titles = titles;
        this.chronicleEnabled = chronicleEnabled;
        this.chronicleDay = chronicleDay;
        this.chronicleHour = chronicleHour;
        this.chronicleChannel = chronicleChannel;
    }

    public static @NotNull CampaignConfig defaults() {
        return load(new YamlConfiguration());
    }

    public static @NotNull CampaignConfig load(@NotNull File file) {
        return file.exists() ? load(YamlConfiguration.loadConfiguration(file)) : defaults();
    }

    /**
     * Loads leniently: broken entries are skipped and numbers are clamped. Use {@link #validate} to report problems.
     */
    public static @NotNull CampaignConfig load(@NotNull ConfigurationSection config) {
        Map<String, NodeType> nodes = new LinkedHashMap<>();
        ConfigurationSection nodeSection = config.getConfigurationSection("nodes");
        if (nodeSection != null) {
            for (String id : nodeSection.getKeys(false)) {
                ConfigurationSection node = nodeSection.getConfigurationSection(id);
                if (node == null) {
                    continue;
                }
                Map<Resource, Integer> production = new EnumMap<>(Resource.class);
                ConfigurationSection productionSection = node.getConfigurationSection("production");
                if (productionSection != null) {
                    for (String key : productionSection.getKeys(false)) {
                        Resource resource = Resource.getById(key);
                        int amount = clamp(productionSection.getInt(key), 0, 100000);
                        if (resource != null && amount > 0) {
                            production.put(resource, amount);
                        }
                    }
                }
                Material icon = Material.matchMaterial(node.getString("icon", "STONE"));
                nodes.put(id, new NodeType(id, node.getString("displayName", id), icon == null ? Material.STONE : icon,
                        Collections.unmodifiableMap(production), List.copyOf(node.getStringList("palettes"))));
            }
        }

        Map<String, Integer> goals = new LinkedHashMap<>();
        ConfigurationSection goalSection = config.getConfigurationSection("effort.goals");
        if (goalSection != null) {
            for (String key : goalSection.getKeys(false)) {
                String id = key.toLowerCase(Locale.ROOT);
                int amount = clamp(goalSection.getInt(key), 0, 10_000_000);
                if ((id.equals(SUPPLIES) || Resource.getById(id) != null) && amount > 0 && goals.size() < MAX_GOALS) {
                    goals.put(id, amount);
                }
            }
        }
        List<Tier> tiers = new ArrayList<>();
        for (Map<?, ?> raw : config.getMapList("effort.tiers")) {
            if (tiers.size() == MAX_TIERS) {
                break;
            }
            double factor = Math.max(0.01, number(raw.get("factor"), tiers.size() + 1));
            double previous = tiers.isEmpty() ? 0 : tiers.getLast().factor();
            if (factor <= previous) {
                continue;
            }
            Object name = raw.get("name");
            tiers.add(new Tier(name == null ? "Tier " + (tiers.size() + 1) : String.valueOf(name), factor,
                    (int) clamp((long) number(raw.get("chestCapacity"), 0), 0, 1_000_000),
                    clamp(number(raw.get("nodeProduction"), 0), 0, 10),
                    clamp(number(raw.get("upgradeDiscount"), 0), 0, 0.9)));
        }
        int dailyTownCap = clamp(config.getInt("effort.dailyTownCap", 500), 0, 1_000_000);
        double leaderFactor = clamp(config.getDouble("effort.leaderFactor", 1.25), 1, 10);

        Map<String, Integer> trackPoints = new LinkedHashMap<>();
        for (TrackEvent event : TrackEvent.values()) {
            trackPoints.put(event.key(), clamp(config.getInt("tracks.points." + event.key(), event.defaultPoints()), 0, 100000));
        }
        Map<WarTrack, List<Map.Entry<Integer, String>>> titles = new EnumMap<>(WarTrack.class);
        for (WarTrack track : WarTrack.values()) {
            List<Map.Entry<Integer, String>> list = new ArrayList<>();
            ConfigurationSection section = config.getConfigurationSection("tracks.titles." + track.key());
            if (section != null) {
                for (String key : section.getKeys(false)) {
                    try {
                        list.add(Map.entry(Math.max(0, Integer.parseInt(key)), section.getString(key, key)));
                    } catch (NumberFormatException ignored) {
                        // validate() reports it
                    }
                }
            }
            list.sort(Map.Entry.comparingByKey());
            titles.put(track, List.copyOf(list));
        }

        DayOfWeek day = parseDay(config.getString("chronicle.day", "SUNDAY"));
        CampaignConfig loaded = new CampaignConfig(nodes, goals, tiers, dailyTownCap, leaderFactor, trackPoints, Collections.unmodifiableMap(titles),
                config.getBoolean("chronicle.enabled", true), day == null ? DayOfWeek.SUNDAY : day,
                clamp(config.getInt("chronicle.hour", 20), 0, 23), config.getString("chronicle.discordChannelId", ""));
        loaded.councilGuardHealth = clamp(config.getDouble("council.guardHealth", 0.10), 0, 1);
        loaded.councilRepairSaving = clamp(config.getDouble("council.repairSaving", 0.25), 0, 0.9);
        return loaded;
    }

    /** @return readable problems, empty when the configuration is valid */
    public static @NotNull List<String> validate(@NotNull ConfigurationSection config) {
        List<String> errors = new ArrayList<>();
        ConfigurationSection nodeSection = config.getConfigurationSection("nodes");
        if (config.contains("nodes") && nodeSection == null) {
            errors.add("nodes must be a section of node types.");
        }
        if (nodeSection != null) {
            for (String id : nodeSection.getKeys(false)) {
                ConfigurationSection node = nodeSection.getConfigurationSection(id);
                if (node == null) {
                    errors.add("nodes." + id + " must be a section.");
                    continue;
                }
                if (!id.matches("[a-z0-9_]+")) {
                    errors.add("nodes." + id + ": IDs use lower case letters, digits and _ only.");
                }
                if (node.contains("icon") && Material.matchMaterial(node.getString("icon", "")) == null) {
                    errors.add("nodes." + id + ": unknown icon '" + node.getString("icon") + "'.");
                }
                ConfigurationSection production = node.getConfigurationSection("production");
                boolean producesSomething = false;
                if (production != null) {
                    for (String key : production.getKeys(false)) {
                        if (Resource.getById(key) == null) {
                            errors.add("nodes." + id + ".production: unknown resource '" + key + "'.");
                        } else if (!production.isInt(key) || production.getInt(key) < 0 || production.getInt(key) > 100000) {
                            errors.add("nodes." + id + ".production." + key + " must be a whole number from 0 to 100000.");
                        } else if (production.getInt(key) > 0) {
                            producesSomething = true;
                        }
                    }
                }
                if (!producesSomething && node.getStringList("palettes").isEmpty()) {
                    errors.add("nodes." + id + " neither produces goods nor opens a palette.");
                }
                if (node.contains("palettes") && !node.isList("palettes")) {
                    errors.add("nodes." + id + ".palettes must be a list of palette IDs.");
                }
            }
        }

        ConfigurationSection goalSection = config.getConfigurationSection("effort.goals");
        if (goalSection == null || goalSection.getKeys(false).isEmpty()) {
            errors.add("effort.goals must list at least one good.");
        } else {
            if (goalSection.getKeys(false).size() > MAX_GOALS) {
                errors.add("effort.goals can list at most " + MAX_GOALS + " goods.");
            }
            for (String key : goalSection.getKeys(false)) {
                if (!key.equalsIgnoreCase(SUPPLIES) && Resource.getById(key) == null) {
                    errors.add("effort.goals: unknown good '" + key + "'.");
                } else if (!goalSection.isInt(key) || goalSection.getInt(key) < 1 || goalSection.getInt(key) > 10_000_000) {
                    errors.add("effort.goals." + key + " must be a whole number from 1 to 10000000.");
                }
            }
        }
        List<Map<?, ?>> tiers = config.getMapList("effort.tiers");
        if (tiers.isEmpty()) {
            errors.add("effort.tiers must list at least one tier.");
        }
        if (tiers.size() > MAX_TIERS) {
            errors.add("effort.tiers can list at most " + MAX_TIERS + " tiers.");
        }
        double previous = 0;
        for (int i = 0; i < tiers.size(); i++) {
            Map<?, ?> tier = tiers.get(i);
            String at = "effort.tiers[" + (i + 1) + "]";
            if (!(tier.get("name") instanceof String name) || name.isBlank()) {
                errors.add(at + " needs a name.");
            }
            if (!(tier.get("factor") instanceof Number factor) || factor.doubleValue() <= 0) {
                errors.add(at + ".factor must be a positive number.");
            } else if (factor.doubleValue() <= previous) {
                errors.add(at + ".factor must be larger than the tier before it.");
            } else {
                previous = factor.doubleValue();
            }
            checkNumber(tier.get("chestCapacity"), at + ".chestCapacity", 0, 1_000_000, true, errors);
            checkNumber(tier.get("nodeProduction"), at + ".nodeProduction", 0, 10, false, errors);
            checkNumber(tier.get("upgradeDiscount"), at + ".upgradeDiscount", 0, 0.9, false, errors);
        }
        checkNumber(config.get("effort.dailyTownCap"), "effort.dailyTownCap", 0, 1_000_000, true, errors);
        checkNumber(config.get("effort.leaderFactor"), "effort.leaderFactor", 1, 10, false, errors);

        for (TrackEvent event : TrackEvent.values()) {
            checkNumber(config.get("tracks.points." + event.key()), "tracks.points." + event.key(), 0, 100000, true, errors);
        }
        ConfigurationSection points = config.getConfigurationSection("tracks.points");
        if (points != null) {
            for (String key : points.getKeys(false)) {
                // Files from before town projects still have points for stacks from the depot. They do nothing.
                if (TrackEvent.byKey(key) == null && !key.equals("paletteStack")) {
                    errors.add("tracks.points: unknown event '" + key + "'.");
                }
            }
        }
        ConfigurationSection titleSection = config.getConfigurationSection("tracks.titles");
        if (titleSection != null) {
            for (String trackKey : titleSection.getKeys(false)) {
                if (WarTrack.byKey(trackKey) == null) {
                    errors.add("tracks.titles: unknown track '" + trackKey + "'.");
                    continue;
                }
                ConfigurationSection track = titleSection.getConfigurationSection(trackKey);
                if (track == null) {
                    errors.add("tracks.titles." + trackKey + " must map points to titles.");
                    continue;
                }
                for (String key : track.getKeys(false)) {
                    if (!key.matches("\\d{1,9}")) {
                        errors.add("tracks.titles." + trackKey + ": '" + key + "' must be a whole number of points.");
                    } else if (track.getString(key, "").isBlank()) {
                        errors.add("tracks.titles." + trackKey + "." + key + " needs a title.");
                    }
                }
            }
        }

        if (config.contains("chronicle.day") && parseDay(config.getString("chronicle.day", "")) == null) {
            errors.add("chronicle.day must be a weekday like SUNDAY.");
        }
        checkNumber(config.get("chronicle.hour"), "chronicle.hour", 0, 23, true, errors);
        checkNumber(config.get("council.guardHealth"), "council.guardHealth", 0, 1, false, errors);
        checkNumber(config.get("council.repairSaving"), "council.repairSaving", 0, 0.9, false, errors);
        String channel = config.getString("chronicle.discordChannelId", "");
        if (channel != null && !channel.isBlank() && !channel.matches("\\d{5,25}")) {
            errors.add("chronicle.discordChannelId must be a Discord channel ID (digits only) or empty.");
        }
        return errors;
    }

    private static void checkNumber(@Nullable Object raw, String path, double min, double max, boolean whole, List<String> errors) {
        if (raw == null) {
            return;
        }
        if (!(raw instanceof Number number) || (whole && !(raw instanceof Integer || raw instanceof Long))) {
            errors.add(path + " must be " + (whole ? "a whole number." : "a number."));
            return;
        }
        if (number.doubleValue() < min || number.doubleValue() > max) {
            errors.add(path + " must be between " + format(min) + " and " + format(max) + ".");
        }
    }

    private static String format(double value) {
        return value == Math.floor(value) ? String.valueOf((long) value) : String.valueOf(value);
    }

    private static double number(@Nullable Object raw, double def) {
        return raw instanceof Number number ? number.doubleValue() : def;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static long clamp(long value, long min, long max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static @Nullable DayOfWeek parseDay(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return DayOfWeek.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /* Getters */

    /** Extra objective guard health while the war council buff is active, as a share (0.1 = +10%). */
    public double getCouncilGuardHealth() {
        return councilGuardHealth;
    }

    /** Share of castle blocks repaired for free while the war council buff is active. */
    public double getCouncilRepairSaving() {
        return councilRepairSaving;
    }

    public @NotNull Map<String, NodeType> getNodes() {
        return nodes;
    }

    public @Nullable NodeType getNode(@Nullable String id) {
        return id == null ? null : nodes.get(id);
    }

    /** @return true if a node type opens this palette, so only alliances holding such a node may use it */
    public boolean isRegionalPalette(@NotNull String paletteId) {
        for (NodeType node : nodes.values()) {
            if (node.palettes().contains(paletteId)) {
                return true;
            }
        }
        return false;
    }

    /** Goal per good ({@link #SUPPLIES} or a resource ID) for the first tier. */
    public @NotNull Map<String, Integer> getGoals() {
        return goals;
    }

    public @NotNull List<Tier> getTiers() {
        return tiers;
    }

    public int getDailyTownCap() {
        return dailyTownCap;
    }

    /** The alliance leading in war score pays this multiple for tiers 2 and up. */
    public double getLeaderFactor() {
        return leaderFactor;
    }

    public int getPoints(@NotNull TrackEvent event) {
        return trackPoints.getOrDefault(event.key(), 0);
    }

    /** @return the best title reached with the points, or null below the first threshold */
    public @Nullable String getTitle(@NotNull WarTrack track, int points) {
        String best = null;
        for (Map.Entry<Integer, String> entry : titles.getOrDefault(track, List.of())) {
            if (points >= entry.getKey()) {
                best = entry.getValue();
            }
        }
        return best;
    }

    /** @return points needed for the next title, or -1 when the last one is reached */
    public int getNextTitlePoints(@NotNull WarTrack track, int points) {
        for (Map.Entry<Integer, String> entry : titles.getOrDefault(track, List.of())) {
            if (points < entry.getKey()) {
                return entry.getKey();
            }
        }
        return -1;
    }

    public boolean isChronicleEnabled() {
        return chronicleEnabled;
    }

    public @NotNull DayOfWeek getChronicleDay() {
        return chronicleDay;
    }

    public int getChronicleHour() {
        return chronicleHour;
    }

    public @NotNull String getChronicleChannel() {
        return chronicleChannel == null ? "" : chronicleChannel.trim();
    }
}

package de.erethon.factions.war;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Content configuration for war logistics, stored in {@code war/logistics.yml}:
 * muster orders (automatic supply caravans), caravan toughness, raids and escorts.
 */
public final class LogisticsConfig {

    /** Number of share buttons the logistics page can show. */
    public static final int MAX_SHARE_OPTIONS = 4;

    private enum Value {
        DISPATCH_INTERVAL("muster.dispatchIntervalMinutes", 30, 5, 1440, false),
        MIN_CARGO("muster.minCargoPerCaravan", 10, 1, 100000, false),
        MAX_CARGO("muster.maxCargoPerCaravan", 200, 1, 100000, false),
        CARAVAN_SPEED("caravan.blocksPerMinute", 120, 10, 1000, false),
        CARAVAN_HEALTH("caravan.health", 13000, 1, 100000, false),
        STRONGER_CARAVANS_BONUS("caravan.strongerCaravansHealthBonus", 0.5, 0, 10, true),
        RAID_LOOT_SHARE("raid.lootShare", 0.3, 0, 1, true),
        RAID_WAR_SCORE("raid.warScore", 5, 0, 1000, false),
        ESCORT_RADIUS("escort.radius", 24, 1, 128, false),
        ESCORT_WAR_SCORE("escort.warScore", 2, 0, 1000, false),
        CAMP_SUPPLIES("camps.supplies", 40, 0, 100000, false),
        CAMP_INTERVAL("camps.intervalMinutes", 10, 1, 1440, false),
        WAR_CHEST_CAPACITY("warChest.capacity", 3000, 0, 1000000, false),
        WAR_CHEST_DAILY_PLAYER_CAP("warChest.dailyPlayerCap", 200, 0, 100000, false),
        WAR_CHEST_DISBANDED_TOWN_SHARE("warChest.disbandedTownShare", 1, 0, 1, true);

        final String path;
        final double defaultValue;
        final double min;
        final double max;
        final boolean decimal;

        Value(String path, double defaultValue, double min, double max, boolean decimal) {
            this.path = path;
            this.defaultValue = defaultValue;
            this.min = min;
            this.max = max;
            this.decimal = decimal;
        }
    }

    private static final List<Integer> DEFAULT_SHARES = List.of(0, 10, 25, 50);

    private final double[] values;
    private final List<Integer> shareOptions;

    private LogisticsConfig(double[] values, List<Integer> shareOptions) {
        this.values = values;
        this.shareOptions = List.copyOf(shareOptions);
    }

    public static @NotNull LogisticsConfig defaults() {
        double[] values = new double[Value.values().length];
        for (Value value : Value.values()) {
            values[value.ordinal()] = value.defaultValue;
        }
        return new LogisticsConfig(values, DEFAULT_SHARES);
    }

    public static @NotNull LogisticsConfig load(@NotNull File file) {
        if (!file.exists()) {
            return defaults();
        }
        return load(YamlConfiguration.loadConfiguration(file));
    }

    /**
     * Loads leniently: invalid values fall back to the defaults and out-of-range values are clamped.
     * Use {@link #validate(ConfigurationSection)} to report problems.
     */
    public static @NotNull LogisticsConfig load(@NotNull ConfigurationSection config) {
        double[] values = new double[Value.values().length];
        for (Value value : Value.values()) {
            double raw = config.isInt(value.path) || config.isDouble(value.path) ? config.getDouble(value.path) : value.defaultValue;
            values[value.ordinal()] = Math.max(value.min, Math.min(value.max, raw));
        }
        if (values[Value.MIN_CARGO.ordinal()] > values[Value.MAX_CARGO.ordinal()]) {
            values[Value.MIN_CARGO.ordinal()] = values[Value.MAX_CARGO.ordinal()];
        }
        List<Integer> shares = new ArrayList<>();
        for (Object raw : config.getList("muster.shareOptions", DEFAULT_SHARES)) {
            if (raw instanceof Number number && number.intValue() >= 0 && number.intValue() <= 100 && !shares.contains(number.intValue())) {
                shares.add(number.intValue());
            }
            if (shares.size() == MAX_SHARE_OPTIONS) {
                break;
            }
        }
        if (shares.isEmpty()) {
            shares.addAll(DEFAULT_SHARES);
        }
        return new LogisticsConfig(values, shares);
    }

    public static @NotNull List<String> validate(@NotNull ConfigurationSection config) {
        List<String> errors = new ArrayList<>();
        for (Value value : Value.values()) {
            if (!config.contains(value.path)) {
                if (value == Value.CARAVAN_SPEED || value == Value.CAMP_SUPPLIES || value == Value.CAMP_INTERVAL) {
                    // Files from before these settings stay valid
                    continue;
                }
                errors.add("Missing '" + value.path + "'.");
                continue;
            }
            boolean number = value.decimal ? (config.isInt(value.path) || config.isDouble(value.path)) : config.isInt(value.path);
            if (!number) {
                errors.add(value.path + " must be " + (value.decimal ? "a number." : "a whole number."));
                continue;
            }
            double raw = config.getDouble(value.path);
            if (raw < value.min || raw > value.max) {
                errors.add(value.path + " must be between " + format(value.min, value.decimal) + " and " + format(value.max, value.decimal) + ".");
            }
        }
        if (config.isInt(Value.MIN_CARGO.path) && config.isInt(Value.MAX_CARGO.path)
                && config.getInt(Value.MIN_CARGO.path) > config.getInt(Value.MAX_CARGO.path)) {
            errors.add("muster.minCargoPerCaravan must not be larger than muster.maxCargoPerCaravan.");
        }
        if (!config.isList("muster.shareOptions")) {
            errors.add("muster.shareOptions must be a list of 1 to " + MAX_SHARE_OPTIONS + " percentages.");
        } else {
            List<?> shares = config.getList("muster.shareOptions");
            if (shares.isEmpty() || shares.size() > MAX_SHARE_OPTIONS) {
                errors.add("muster.shareOptions must contain 1 to " + MAX_SHARE_OPTIONS + " percentages.");
            }
            List<Integer> seen = new ArrayList<>();
            for (Object raw : shares) {
                if (!(raw instanceof Integer share) || share < 0 || share > 100) {
                    errors.add("muster.shareOptions: '" + raw + "' must be a whole percentage from 0 to 100.");
                } else if (seen.contains(share)) {
                    errors.add("muster.shareOptions: " + share + " is listed twice.");
                } else {
                    seen.add(share);
                }
            }
        }
        return errors;
    }

    private static String format(double value, boolean decimal) {
        return decimal ? String.format(Locale.ROOT, "%.2f", value) : String.valueOf((int) value);
    }

    private double get(Value value) {
        return values[value.ordinal()];
    }

    /** Minutes between two automatic dispatches of a faction's muster order. */
    public int getDispatchIntervalMinutes() {
        return (int) get(Value.DISPATCH_INTERVAL);
    }

    /** Muster caravans with less cargo than this stay home. */
    public int getMinCargoPerCaravan() {
        return (int) get(Value.MIN_CARGO);
    }

    /** Most goods (materiel and supplies together) one caravan can carry. */
    public int getMaxCargoPerCaravan() {
        return (int) get(Value.MAX_CARGO);
    }

    /** How fast caravans travel while no player is near. */
    public int getCaravanBlocksPerMinute() {
        return (int) get(Value.CARAVAN_SPEED);
    }

    public int getCaravanHealth() {
        return (int) get(Value.CARAVAN_HEALTH);
    }

    /** Extra caravan health for alliances with the STRONGER_CARAVANS policy, e.g. 0.5 = +50%. */
    public double getStrongerCaravansHealthBonus() {
        return get(Value.STRONGER_CARAVANS_BONUS);
    }

    /** Share of a raided caravan's cargo the raiders carry to their own nearest depot. 0 = all cargo is destroyed. */
    public double getRaidLootShare() {
        return get(Value.RAID_LOOT_SHARE);
    }

    public int getRaidWarScore() {
        return (int) get(Value.RAID_WAR_SCORE);
    }

    /** Players of the caravan's alliance within this many blocks of an arriving caravan count as escorts. */
    public int getEscortRadius() {
        return (int) get(Value.ESCORT_RADIUS);
    }

    public int getEscortWarScore() {
        return (int) get(Value.ESCORT_WAR_SCORE);
    }

    /** Repair supplies in every caravan of a camp. 0 = camps send nothing. */
    public int getCampSupplies() {
        return (int) get(Value.CAMP_SUPPLIES);
    }

    /** Minutes between two caravans of a camp on war nights. */
    public int getCampIntervalMinutes() {
        return (int) get(Value.CAMP_INTERVAL);
    }

    /** Most of each good (and of supplies) an alliance war chest holds. */
    public int getWarChestCapacity() {
        return (int) get(Value.WAR_CHEST_CAPACITY);
    }

    /** Goods one player can add to the war chest per day through PvE (the faction_war_supply action). */
    public int getWarChestDailyPlayerCap() {
        return (int) get(Value.WAR_CHEST_DAILY_PLAYER_CAP);
    }

    /** Share of a disbanded town's war goods and rations that moves into its alliance's war chest. */
    public double getWarChestDisbandedTownShare() {
        return get(Value.WAR_CHEST_DISBANDED_TOWN_SHARE);
    }

    /** Percentages a faction can choose per good in its muster order. */
    public @NotNull List<Integer> getShareOptions() {
        return shareOptions;
    }
}

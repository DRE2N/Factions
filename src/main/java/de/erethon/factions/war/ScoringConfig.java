package de.erethon.factions.war;

import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Content configuration for war score sources, stored in {@code war/scoring.yml}.
 * <p>
 * War score moves from passive holding to actions: captures scaled by objective tier, defense
 * (kills by the owner on its own objectives, repairs, beaten-back attacks), upgrades, a reduced
 * holding tick and open-field kills with diminishing returns per victim. Objectives of the
 * season leader carry a bounty on capture.
 */
public final class ScoringConfig {

    private enum Value {
        CAPTURE_CAMP("capture.camp", 10, 0, 10000, false),
        CAPTURE_TOWER("capture.tower", 20, 0, 10000, false),
        CAPTURE_CASTLE("capture.castle", 30, 0, 10000, false),
        CAPTURE_FORTRESS("capture.fortress", 40, 0, 10000, false),
        CAPTURE_CAPITAL("capture.capital", 80, 0, 10000, false),
        LEADER_BOUNTY("capture.leaderBounty", 0.25, 0, 5, true),
        DEFENSE_KILL("defense.kill", 3, 0, 1000, false),
        DEFENSE_REPAIR("defense.repair", 2, 0, 1000, false),
        DEFENSE_HOLD("defense.hold", 10, 0, 10000, false),
        DEFENSE_HOLD_MIN_PROGRESS("defense.holdMinProgress", 0.25, 0, 1, true),
        UPGRADE("upgrade.perLevel", 5, 0, 1000, false),
        HOLDING_FACTOR("holding.factor", 0.5, 0, 10, true),
        KILL_SCORE("kills.openField", 1, 0, 1000, false),
        KILL_REPEAT_MINUTES("kills.repeatVictimMinutes", 30, 0, 1440, false),
        KILL_REPEAT_FACTOR("kills.repeatFactor", 0.5, 0, 1, true);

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

    private final double[] values;

    private ScoringConfig(double[] values) {
        this.values = values;
    }

    public static @NotNull ScoringConfig defaults() {
        double[] values = new double[Value.values().length];
        for (Value value : Value.values()) {
            values[value.ordinal()] = value.defaultValue;
        }
        return new ScoringConfig(values);
    }

    /** Loads leniently: invalid values fall back to the defaults, out-of-range values are clamped. */
    public static @NotNull ScoringConfig load(@NotNull ConfigurationSection config) {
        double[] values = new double[Value.values().length];
        for (Value value : Value.values()) {
            double raw = config.isInt(value.path) || config.isDouble(value.path) ? config.getDouble(value.path) : value.defaultValue;
            values[value.ordinal()] = Math.max(value.min, Math.min(value.max, raw));
        }
        return new ScoringConfig(values);
    }

    public static @NotNull List<String> validate(@NotNull ConfigurationSection config) {
        List<String> errors = new ArrayList<>();
        for (Value value : Value.values()) {
            if (!config.contains(value.path)) {
                if (value == Value.CAPTURE_CASTLE) {
                    // Files from before castles stay valid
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
        return errors;
    }

    private static String format(double value, boolean decimal) {
        return decimal ? String.format(Locale.ROOT, "%.2f", value) : String.valueOf((int) value);
    }

    private double get(Value value) {
        return values[value.ordinal()];
    }

    /**
     * @param attackingLeader whether the captured objective belonged to the alliance leading the season
     * @return the one-off score for capturing an objective of this tier
     */
    public int getCaptureScore(@NotNull WarObjectiveTier tier, boolean attackingLeader) {
        double base = switch (tier) {
            case CAMP -> get(Value.CAPTURE_CAMP);
            case TOWER -> get(Value.CAPTURE_TOWER);
            case CASTLE -> get(Value.CAPTURE_CASTLE);
            case FORTRESS -> get(Value.CAPTURE_FORTRESS);
            case CAPITAL -> get(Value.CAPTURE_CAPITAL);
        };
        return (int) Math.round(attackingLeader ? base * (1 + get(Value.LEADER_BOUNTY)) : base);
    }

    public double getLeaderBounty() {
        return get(Value.LEADER_BOUNTY);
    }

    /**
     * @param earlierKills kills of the same victim by the same killer inside the repeat window
     * @return the score for a kill by the owner inside its own war objective region
     */
    public int getDefenseKillScore(int earlierKills) {
        return repeat(get(Value.DEFENSE_KILL), earlierKills);
    }

    public int getRepairScore() {
        return (int) get(Value.DEFENSE_REPAIR);
    }

    /** Score for the owner when an attack that reached {@link #getHoldMinProgress()} falls back to zero. */
    public int getHoldScore() {
        return (int) get(Value.DEFENSE_HOLD);
    }

    /** Share of the capture timer an attack must reach before beating it back counts as a hold. */
    public double getHoldMinProgress() {
        return get(Value.DEFENSE_HOLD_MIN_PROGRESS);
    }

    public int getUpgradeScore() {
        return (int) get(Value.UPGRADE);
    }

    /** Multiplier for the 20-minute holding tick (region value). */
    public double getHoldingFactor() {
        return get(Value.HOLDING_FACTOR);
    }

    /**
     * @param earlierKills kills of the same victim by the same killer inside the repeat window
     * @return the score for an open-field kill, shrinking with every repeat
     */
    public int getKillScore(int earlierKills) {
        return repeat(get(Value.KILL_SCORE), earlierKills);
    }

    private int repeat(double base, int earlierKills) {
        double score = base * Math.pow(get(Value.KILL_REPEAT_FACTOR), Math.max(0, earlierKills));
        return (int) Math.floor(score + 1e-9);
    }

    public int getRepeatVictimMinutes() {
        return (int) get(Value.KILL_REPEAT_MINUTES);
    }
}

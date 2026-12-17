package de.erethon.factions.alliance;

import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Content configuration for alliance join balancing, stored in {@code war/population.yml}.
 * <p>
 * New players see each alliance's active population. Joining the smallest one grants a recruit
 * bonus; joining an alliance with a dominant share needs a confirmation. Alliances can be switched
 * freely until the player reaches a level or a number of days have passed, whichever comes first.
 */
public final class PopulationConfig {

    private enum Value {
        ACTIVE_DAYS("activeDays", 14, 1, 90, false),
        MIN_ACTIVE("minActivePlayers", 10, 0, 10000, false),
        DOMINANT_SHARE("dominantShare", 0.40, 0.34, 1, true),
        FREE_MAX_LEVEL("freeSwitch.maxLevel", 10, 0, 100, false),
        FREE_DAYS("freeSwitch.days", 7, 0, 60, false),
        RECRUIT_DAYS("recruit.days", 14, 0, 90, false),
        RECRUIT_VAULT("recruit.vaultBonus", 0.5, 0, 5, true);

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
    private final List<String> recruitCommands;

    private PopulationConfig(double[] values, List<String> recruitCommands) {
        this.values = values;
        this.recruitCommands = recruitCommands;
    }

    public static @NotNull PopulationConfig defaults() {
        double[] values = new double[Value.values().length];
        for (Value value : Value.values()) {
            values[value.ordinal()] = value.defaultValue;
        }
        return new PopulationConfig(values, List.of());
    }

    /** Loads leniently: invalid values fall back to the defaults, out-of-range values are clamped. */
    public static @NotNull PopulationConfig load(@NotNull ConfigurationSection config) {
        double[] values = new double[Value.values().length];
        for (Value value : Value.values()) {
            double raw = config.isInt(value.path) || config.isDouble(value.path) ? config.getDouble(value.path) : value.defaultValue;
            values[value.ordinal()] = Math.max(value.min, Math.min(value.max, raw));
        }
        List<String> commands = config.getStringList("recruit.commands").stream()
                .map(command -> command.startsWith("/") ? command.substring(1) : command)
                .filter(command -> !command.isBlank())
                .toList();
        return new PopulationConfig(values, commands);
    }

    public static @NotNull List<String> validate(@NotNull ConfigurationSection config) {
        List<String> errors = new ArrayList<>();
        for (Value value : Value.values()) {
            if (!config.contains(value.path)) {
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
        if (config.contains("recruit.commands") && !config.isList("recruit.commands")) {
            errors.add("recruit.commands must be a list of commands.");
        }
        return errors;
    }

    private static String format(double value, boolean decimal) {
        return decimal ? String.format(Locale.ROOT, "%.2f", value) : String.valueOf((int) value);
    }

    private double get(Value value) {
        return values[value.ordinal()];
    }

    public long getActiveWindowMillis() {
        return TimeUnit.DAYS.toMillis((long) get(Value.ACTIVE_DAYS));
    }

    public int getActiveDays() {
        return (int) get(Value.ACTIVE_DAYS);
    }

    /** Below this many active players in total, no alliance counts as smallest or dominant. */
    public int getMinActivePlayers() {
        return (int) get(Value.MIN_ACTIVE);
    }

    public double getDominantShare() {
        return get(Value.DOMINANT_SHARE);
    }

    public int getFreeSwitchMaxLevel() {
        return (int) get(Value.FREE_MAX_LEVEL);
    }

    public int getFreeSwitchDays() {
        return (int) get(Value.FREE_DAYS);
    }

    public long getRecruitMillis() {
        return TimeUnit.DAYS.toMillis((long) get(Value.RECRUIT_DAYS));
    }

    public int getRecruitDays() {
        return (int) get(Value.RECRUIT_DAYS);
    }

    /** Extra chronicle vault progress for recruits (0.5 = +50%). Read by the vault once it exists. */
    public double getRecruitVaultBonus() {
        return get(Value.RECRUIT_VAULT);
    }

    /** Console commands run once when a player earns the recruit bonus; {@code %player%} is replaced. */
    public @NotNull List<String> getRecruitCommands() {
        return recruitCommands;
    }

    /* Pure rules, kept here so they can be tested without a server */

    /**
     * @param counts active players per alliance id; every alliance must be present, even with 0
     * @return the id of the one alliance with the fewest active players, or -1 if there is a tie
     *         or too few active players to tell
     */
    public int smallest(@NotNull Map<Integer, Integer> counts) {
        int total = counts.values().stream().mapToInt(Integer::intValue).sum();
        if (counts.size() < 2 || total < getMinActivePlayers()) {
            return -1;
        }
        int best = -1;
        int bestCount = Integer.MAX_VALUE;
        boolean tie = false;
        for (Map.Entry<Integer, Integer> entry : counts.entrySet()) {
            if (entry.getValue() < bestCount) {
                best = entry.getKey();
                bestCount = entry.getValue();
                tie = false;
            } else if (entry.getValue() == bestCount) {
                tie = true;
            }
        }
        return tie ? -1 : best;
    }

    /** Whether joining this alliance needs a confirmation because it already holds a dominant share. */
    public boolean isDominant(@NotNull Map<Integer, Integer> counts, int allianceId) {
        int total = counts.values().stream().mapToInt(Integer::intValue).sum();
        if (total < getMinActivePlayers() || total == 0) {
            return false;
        }
        return counts.getOrDefault(allianceId, 0) / (double) total > getDominantShare();
    }

    /**
     * The free switch ends when the player reaches the level limit or the days have passed,
     * whichever comes first.
     *
     * @param firstJoin when the player first joined an alliance, 0 if unknown
     * @param level the player's level, or -1 if unknown
     */
    public boolean isFreeSwitch(long firstJoin, long now, int level) {
        if (firstJoin <= 0) {
            return false;
        }
        if (level >= 0 && level >= getFreeSwitchMaxLevel()) {
            return false;
        }
        return now < firstJoin + TimeUnit.DAYS.toMillis(getFreeSwitchDays());
    }
}

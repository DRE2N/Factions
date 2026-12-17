package de.erethon.factions.war.landsturm;

import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Content configuration for the Landsturm and mercenary contracts, stored in {@code war/landsturm.yml}.
 * <p>
 * The Landsturm raises militia guards at the objectives of a war region when its defenders are clearly
 * outnumbered. Mercenaries are players who sign on with an outnumbered alliance for one war night;
 * they stay disabled until {@code mercenaries.enabled} is set.
 */
public record LandsturmConfig(boolean enabled, int checkSeconds, double ratio, int minAttackers, int playersPerMilitia,
                              int maxMilitiaPerRegion, double militiaHealthMultiplier, Mercenaries mercenaries) {

    public record Mercenaries(boolean enabled, int minLevel, int maxPerAlliance, int wageHerone, int weaponsCost,
                              boolean outnumberedOnly) {

        public static @NotNull Mercenaries defaults() {
            return new Mercenaries(false, 20, 5, 500, 10, true);
        }

        static @NotNull Mercenaries load(@Nullable ConfigurationSection section) {
            Mercenaries d = defaults();
            if (section == null) {
                return d;
            }
            return new Mercenaries(
                    section.getBoolean("enabled", d.enabled()),
                    Math.max(1, section.getInt("minLevel", d.minLevel())),
                    Math.max(0, section.getInt("maxPerAlliance", d.maxPerAlliance())),
                    Math.max(0, section.getInt("wageHerone", d.wageHerone())),
                    Math.max(0, section.getInt("weaponsCost", d.weaponsCost())),
                    section.getBoolean("outnumberedOnly", d.outnumberedOnly()));
        }
    }

    public static @NotNull LandsturmConfig defaults() {
        return new LandsturmConfig(true, 30, 1.5, 4, 2, 6, 0.75, Mercenaries.defaults());
    }

    public static @NotNull LandsturmConfig load(@NotNull ConfigurationSection config) {
        LandsturmConfig d = defaults();
        return new LandsturmConfig(
                config.getBoolean("enabled", d.enabled()),
                Math.clamp(config.getInt("checkSeconds", d.checkSeconds()), 5, 600),
                Math.max(1.0, config.getDouble("ratio", d.ratio())),
                Math.max(1, config.getInt("minAttackers", d.minAttackers())),
                Math.max(1, config.getInt("playersPerMilitia", d.playersPerMilitia())),
                Math.clamp(config.getInt("maxMilitiaPerRegion", d.maxMilitiaPerRegion()), 0, 50),
                Math.clamp(config.getDouble("militiaHealthMultiplier", d.militiaHealthMultiplier()), 0.1, 10.0),
                Mercenaries.load(config.getConfigurationSection("mercenaries")));
    }

    public static @NotNull List<String> validate(@NotNull ConfigurationSection config) {
        List<String> problems = new ArrayList<>();
        bool(config, "enabled", problems);
        integer(config, "checkSeconds", 5, 600, problems);
        number(config, "ratio", 1.0, 10.0, problems);
        integer(config, "minAttackers", 1, 500, problems);
        integer(config, "playersPerMilitia", 1, 100, problems);
        integer(config, "maxMilitiaPerRegion", 0, 50, problems);
        number(config, "militiaHealthMultiplier", 0.1, 10.0, problems);
        ConfigurationSection mercenaries = config.getConfigurationSection("mercenaries");
        if (mercenaries == null) {
            problems.add("Missing 'mercenaries' section.");
            return problems;
        }
        bool(mercenaries, "enabled", problems);
        bool(mercenaries, "outnumberedOnly", problems);
        integer(mercenaries, "minLevel", 1, 100, problems);
        integer(mercenaries, "maxPerAlliance", 0, 100, problems);
        integer(mercenaries, "wageHerone", 0, 1_000_000, problems);
        integer(mercenaries, "weaponsCost", 0, 100_000, problems);
        return problems;
    }

    private static void bool(ConfigurationSection config, String key, List<String> problems) {
        if (!config.contains(key)) {
            problems.add("Missing '" + config.getCurrentPath() + (config.getCurrentPath().isEmpty() ? "" : ".") + key + "'.");
        } else if (!config.isBoolean(key)) {
            problems.add(key + " must be true or false.");
        }
    }

    private static void integer(ConfigurationSection config, String key, int min, int max, List<String> problems) {
        if (!config.contains(key)) {
            problems.add("Missing '" + key + "'.");
        } else if (!config.isInt(key)) {
            problems.add(key + " must be a whole number.");
        } else if (config.getInt(key) < min || config.getInt(key) > max) {
            problems.add(key + " must be between " + min + " and " + max + ".");
        }
    }

    private static void number(ConfigurationSection config, String key, double min, double max, List<String> problems) {
        if (!config.contains(key)) {
            problems.add("Missing '" + key + "'.");
        } else if (!(config.get(key) instanceof Number)) {
            problems.add(key + " must be a number.");
        } else if (config.getDouble(key) < min || config.getDouble(key) > max) {
            problems.add(key + " must be between " + min + " and " + max + ".");
        }
    }
}

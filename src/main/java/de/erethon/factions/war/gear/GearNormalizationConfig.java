package de.erethon.factions.war.gear;

import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Content configuration for gear normalization in scaled PvP regions, stored in {@code war/gear.yml}.
 * <p>
 * Equipped Hephaestus gear has its base stats rescaled from its item level to a baseline item level,
 * keeping the quality of the roll. Orbs that need a higher item level than the baseline do not count.
 */
public record GearNormalizationConfig(boolean enabled, int baselineItemLevel, boolean liftLowerGear, boolean capOrbs) {

    public static final int MAX_ITEM_LEVEL = 100;

    public static @NotNull GearNormalizationConfig defaults() {
        return new GearNormalizationConfig(true, 30, true, true);
    }

    public static @NotNull GearNormalizationConfig load(@NotNull ConfigurationSection config) {
        GearNormalizationConfig defaults = defaults();
        return new GearNormalizationConfig(
                config.getBoolean("enabled", defaults.enabled()),
                Math.clamp(config.getInt("baselineItemLevel", defaults.baselineItemLevel()), 1, MAX_ITEM_LEVEL),
                config.getBoolean("liftLowerGear", defaults.liftLowerGear()),
                config.getBoolean("capOrbs", defaults.capOrbs()));
    }

    public static @NotNull List<String> validate(@NotNull ConfigurationSection config) {
        List<String> problems = new ArrayList<>();
        for (String flag : List.of("enabled", "liftLowerGear", "capOrbs")) {
            if (!config.contains(flag)) {
                problems.add("Missing '" + flag + "'.");
            } else if (!config.isBoolean(flag)) {
                problems.add(flag + " must be true or false.");
            }
        }
        if (!config.contains("baselineItemLevel")) {
            problems.add("Missing 'baselineItemLevel'.");
        } else if (!config.isInt("baselineItemLevel")) {
            problems.add("baselineItemLevel must be a whole number.");
        } else if (config.getInt("baselineItemLevel") < 1 || config.getInt("baselineItemLevel") > MAX_ITEM_LEVEL) {
            problems.add("baselineItemLevel must be between 1 and " + MAX_ITEM_LEVEL + ".");
        }
        return problems;
    }
}

package de.erethon.factions.war.gear;

import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Content configuration for gear normalization in scaled PvP regions, stored in {@code war/gear.yml}.
 * <p>
 * Equipped Hephaestus gear has its base stats rescaled from its item level to a baseline item level,
 * and orbs are scaled in the same way.
 *
 * @param equalStats whether lucky rolls and reinforcing count for nothing, so that only the choice of items and orbs matters
 * @param loan       the armor whose stats players without their own get, from head to feet
 */
public record GearNormalizationConfig(boolean enabled, int baselineItemLevel, boolean liftLowerGear, boolean capOrbs, boolean equalStats, @NotNull Loan loan) {

    /** Items by their ID, for the wearers of light and of heavy armor. */
    public record Loan(@NotNull List<String> light, @NotNull List<String> heavy) {
        public static final int PIECES = 4;
        static final Loan NONE = new Loan(List.of(), List.of());
        static final Loan DEFAULT = new Loan(pieces("hardened"), pieces("steel"));

        private static List<String> pieces(String material) {
            return List.of("erethon:" + material + "_helmet", "erethon:" + material + "_chestplate", "erethon:" + material + "_leggings", "erethon:" + material + "_boots");
        }
    }

    public static final int MAX_ITEM_LEVEL = 100;

    public static @NotNull GearNormalizationConfig defaults() {
        return new GearNormalizationConfig(true, 30, true, true, true, Loan.DEFAULT);
    }

    public static @NotNull GearNormalizationConfig load(@NotNull ConfigurationSection config) {
        GearNormalizationConfig defaults = defaults();
        return new GearNormalizationConfig(
                config.getBoolean("enabled", defaults.enabled()),
                Math.clamp(config.getInt("baselineItemLevel", defaults.baselineItemLevel()), 1, MAX_ITEM_LEVEL),
                config.getBoolean("liftLowerGear", defaults.liftLowerGear()),
                config.getBoolean("capOrbs", defaults.capOrbs()),
                config.getBoolean("equalStats", defaults.equalStats()),
                config.contains("loan") ? new Loan(List.copyOf(config.getStringList("loan.light")), List.copyOf(config.getStringList("loan.heavy"))) : defaults.loan());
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
        if (config.contains("equalStats") && !config.isBoolean("equalStats")) {
            problems.add("equalStats must be true or false.");
        }
        for (String weight : List.of("light", "heavy")) {
            int pieces = config.getStringList("loan." + weight).size();
            if (pieces != 0 && pieces != Loan.PIECES) {
                problems.add("loan." + weight + " needs a helmet, a chestplate, leggings and boots, or nothing.");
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

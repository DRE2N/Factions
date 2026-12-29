package de.erethon.factions.war;

import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * How war objectives behave, stored in {@code war/objectives.yml}. Strength is measured in the seconds one attacker needs,
 * so that it does not depend on weapons or levels.
 */
public final class ObjectiveConfig {

    private record Value(String path, double defaultValue, double min, double max) {
    }

    private static final Map<String, Value> VALUES = new TreeMap<>();

    static {
        tiers("capture.seconds", 30, 60, 120, 300, 600);
        tiers("gates.strength", 120, 180, 480, 720, 900);
        tiers("crystals.strength", 180, 240, 420, 600, 900);
        value("capture.extraPlayerSpeed", 0.1, 0, 5);
        value("capture.maxSpeed", 2, 1, 20);
        value("capture.protectionMinutes", 5, 0, 240);
        value("gates.repairPerSecond", 3, 0, 1000);
        value("gates.strengthPerSupply", 6, 0.1, 1000);
        value("gates.repairDelaySeconds", 10, 0, 600);
        value("crystals.siegeMinutes", 25, 1, 600);
        value("crystals.chargeShare", 0.34, 0.01, 1);
        value("crystals.carrierMinutes", 4, 0.1, 120);
        value("crystals.carrierMinDistance", 45, 5, 500);
        value("crystals.carrierMaxDistance", 100, 10, 500);
        value("walls.repairPerSecond", 5, 1, 200);
        value("explosives.gateDamage", 25, 0, 10000);
        value("explosives.cooldownSeconds", 20, 0, 3600);
    }

    private final Map<String, Double> values = new TreeMap<>();

    private ObjectiveConfig() {
    }

    private static void value(String path, double defaultValue, double min, double max) {
        VALUES.put(path, new Value(path, defaultValue, min, max));
    }

    private static void tiers(String path, double... defaults) {
        for (WarObjectiveTier tier : WarObjectiveTier.values()) {
            value(path(path, tier), defaults[tier.ordinal()], 1, 100000);
        }
    }

    private static String path(String path, WarObjectiveTier tier) {
        return path + "." + tier.name().toLowerCase(Locale.ROOT);
    }

    /** Loads leniently: missing values fall back to the defaults, others are clamped. */
    public static @NotNull ObjectiveConfig load(@NotNull ConfigurationSection section) {
        ObjectiveConfig config = new ObjectiveConfig();
        for (Value value : VALUES.values()) {
            double raw = section.get(value.path) instanceof Number number ? number.doubleValue() : value.defaultValue;
            config.values.put(value.path, Math.clamp(raw, value.min, value.max));
        }
        return config;
    }

    public static @NotNull List<String> validate(@NotNull ConfigurationSection section) {
        List<String> problems = new ArrayList<>();
        for (Value value : VALUES.values()) {
            if (!(section.get(value.path) instanceof Number number)) {
                problems.add(section.contains(value.path) ? value.path + " must be a number." : "Missing '" + value.path + "'.");
            } else if (number.doubleValue() < value.min || number.doubleValue() > value.max) {
                problems.add(value.path + " must be between " + value.min + " and " + value.max + ".");
            }
        }
        if (problems.isEmpty() && section.getDouble("crystals.carrierMinDistance") > section.getDouble("crystals.carrierMaxDistance")) {
            problems.add("crystals.carrierMinDistance must not be larger than crystals.carrierMaxDistance.");
        }
        return problems;
    }

    private double get(String path) {
        return values.get(path);
    }

    public double captureSeconds(@NotNull WarObjectiveTier tier) {
        return get(path("capture.seconds", tier));
    }

    /** @param lead how many players the strongest alliance has more than the next one */
    public double captureSpeed(int lead) {
        return Math.min(get("capture.maxSpeed"), 1 + Math.max(0, lead - 1) * get("capture.extraPlayerSpeed"));
    }

    public double protectionMinutes() {
        return get("capture.protectionMinutes");
    }

    public double gateStrength(@NotNull WarObjectiveTier tier) {
        return get(path("gates.strength", tier));
    }

    public double gateRepairPerSecond() {
        return get("gates.repairPerSecond");
    }

    public double gateStrengthPerSupply() {
        return get("gates.strengthPerSupply");
    }

    public long gateRepairDelayMillis() {
        return (long) (get("gates.repairDelaySeconds") * 1000);
    }

    public double crystalStrength(@NotNull WarObjectiveTier tier) {
        return get(path("crystals.strength", tier));
    }

    public double siegeSeconds() {
        return get("crystals.siegeMinutes") * 60;
    }

    public double chargeShare() {
        return get("crystals.chargeShare");
    }

    public long carrierMillis() {
        return (long) (get("crystals.carrierMinutes") * 60_000);
    }

    public double carrierMinDistance() {
        return get("crystals.carrierMinDistance");
    }

    public double carrierMaxDistance() {
        return Math.max(get("crystals.carrierMinDistance"), get("crystals.carrierMaxDistance"));
    }

    public double wallRepairPerSecond() {
        return get("walls.repairPerSecond");
    }

    public double explosiveGateDamage() {
        return get("explosives.gateDamage");
    }

    public long explosiveCooldownMillis() {
        return (long) (get("explosives.cooldownSeconds") * 1000);
    }
}

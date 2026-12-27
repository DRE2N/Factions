package de.erethon.factions.region.living;

import net.kyori.adventure.text.Component;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;

/** What makes a leader different to fight. Aether does the ones that happen during the fight. */
public enum LeaderTrait {

    ARMORED(1.5, 1, 0.95),
    BRUTAL(1, 1.3, 1),
    SWIFT(0.9, 1, 1.2),
    CALLS_ARCHERS(1, 1, 1),
    FLEES_ONCE(1, 1, 1);

    private final double health;
    private final double damage;
    private final double speed;

    LeaderTrait(double health, double damage, double speed) {
        this.health = health;
        this.damage = damage;
        this.speed = speed;
    }

    public double health() {
        return health;
    }

    public double damage() {
        return damage;
    }

    public double speed() {
        return speed;
    }

    public @NotNull String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public @NotNull Component displayName() {
        return Component.translatable("factions.living.trait." + id());
    }
}

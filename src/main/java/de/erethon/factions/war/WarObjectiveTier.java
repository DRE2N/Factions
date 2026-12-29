package de.erethon.factions.war;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public enum WarObjectiveTier {

    /** A post in the open that sends supplies. */
    CAMP(1, false),
    /** A gate and a capture circle. */
    TOWER(3, false),
    /** Two rings of walls that a faction builds itself. */
    CASTLE(5, true),
    /** One of the anchors the season is about. */
    FORTRESS(6, true),
    /** Theanor. */
    CAPITAL(10, true);

    private final int defaultPointValue;
    private final boolean supportsWaypoint;

    WarObjectiveTier(int defaultPointValue, boolean supportsWaypoint) {
        this.defaultPointValue = defaultPointValue;
        this.supportsWaypoint = supportsWaypoint;
    }

    public int getDefaultPointValue() {
        return defaultPointValue;
    }

    public boolean supportsWaypoint() {
        return supportsWaypoint;
    }

    public static @Nullable WarObjectiveTier getByName(@NotNull String name) {
        for (WarObjectiveTier tier : values()) {
            if (tier.name().equalsIgnoreCase(name)) {
                return tier;
            }
        }
        return null;
    }
}

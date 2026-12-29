package de.erethon.factions.war;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * War objective upgrades. Costs and maximum levels are content configuration,
 * see {@link WarUpgradeConfig} ({@code war/upgrades.yml}).
 */
public enum WarObjectiveUpgrade {

    POINT_VALUE,
    CRYSTAL_CAPACITY,
    CRYSTAL_RECHARGE,
    GATE_STRENGTH,
    REPAIR_RATE,
    OBJECTIVE_GUARDS,
    WAYPOINT;

    public static @Nullable WarObjectiveUpgrade getByName(@NotNull String name) {
        for (WarObjectiveUpgrade upgrade : values()) {
            if (upgrade.name().equalsIgnoreCase(name)) {
                return upgrade;
            }
        }
        return null;
    }
}

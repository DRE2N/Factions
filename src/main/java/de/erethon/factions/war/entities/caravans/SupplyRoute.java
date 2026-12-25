package de.erethon.factions.war.entities.caravans;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** @param route null unless it was found */
public record SupplyRoute(@NotNull CaravanRoutePlanner.Status status, @Nullable CaravanRoute route) {

    public static final SupplyRoute NONE = new SupplyRoute(CaravanRoutePlanner.Status.NONE, null);
}

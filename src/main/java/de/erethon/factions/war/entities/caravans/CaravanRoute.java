package de.erethon.factions.war.entities.caravans;

import de.erethon.factions.region.Region;
import de.erethon.factions.region.RoadMap;
import de.erethon.factions.region.WarRegion;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/** @param nodes short steps from the start to the end */
public record CaravanRoute(@NotNull Region start, @NotNull WarRegion end, @NotNull List<RoadMap.Point> nodes) {
}

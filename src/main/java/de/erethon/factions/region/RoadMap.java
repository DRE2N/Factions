package de.erethon.factions.region;

import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Finds ways through the world that follow roads and go around water and mountains. The plugin that knows the terrain
 * registers it as a Bukkit service.
 */
public interface RoadMap {

    /** A block, seen from above. */
    record Point(int x, int z) {
    }

    /**
     * Returns at once and searches in the background. The result arrives on any thread.
     *
     * @param world the id of the world
     * @return the bends of the way with both of its ends, empty if there is no way. Fails if the terrain is not known (yet)
     */
    @NotNull CompletableFuture<List<Point>> findWay(@NotNull UUID world, @NotNull Point from, @NotNull Point to);
}

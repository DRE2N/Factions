package de.erethon.factions.building;

import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Counts the blocks in a box, one chunk after the other. Only reads copies of the chunks, so it can run on any thread.
 *
 * @param <T> the type of a block
 */
final class BlockScan<T> {

    /** The blocks of one chunk: x and z from 0 to 15. */
    interface Section<T> {

        @NotNull T get(int x, int y, int z);
    }

    /** All limits are part of the box. */
    record Box(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
    }

    private final Box box;
    private final Set<T> wanted;
    private final Map<T, Integer> counts = new HashMap<>();
    private final Map<T, Set<BuildSiteCoordinate>> found = new HashMap<>();

    /** @param wanted the types whose coordinates are kept as well */
    BlockScan(@NotNull Box box, @NotNull Set<T> wanted) {
        this.box = box;
        this.wanted = wanted;
    }

    void add(int chunkX, int chunkZ, @NotNull Section<T> blocks) {
        int startX = chunkX << 4, startZ = chunkZ << 4;
        for (int y = box.minY; y <= box.maxY; y++) {
            for (int x = Math.max(box.minX, startX); x <= Math.min(box.maxX, startX + 15); x++) {
                for (int z = Math.max(box.minZ, startZ); z <= Math.min(box.maxZ, startZ + 15); z++) {
                    T type = blocks.get(x - startX, y, z - startZ);
                    counts.merge(type, 1, Integer::sum);
                    if (wanted.contains(type)) {
                        found.computeIfAbsent(type, key -> new HashSet<>()).add(new BuildSiteCoordinate(x, y, z));
                    }
                }
            }
        }
    }

    @NotNull Map<T, Integer> getCounts() {
        return counts;
    }

    @NotNull Map<T, Set<BuildSiteCoordinate>> getFound() {
        return found;
    }
}

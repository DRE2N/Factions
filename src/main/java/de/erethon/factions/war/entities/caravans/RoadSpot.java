package de.erethon.factions.war.entities.caravans;

import de.erethon.factions.region.RoadMap;
import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.jetbrains.annotations.NotNull;

import java.util.Set;

/** Finds the block of a road for a caravan to stand on. */
final class RoadSpot {

    /** The road map only knows squares of 4 blocks. */
    private static final int ROAD_RADIUS = 4;
    /** Away from the roads on the map there may still be a small path. */
    private static final int RADIUS = 16;
    private static final Set<String> BIOMES = Set.of("erethon:road", "erethon:path");
    private static final Set<Material> BLOCKS = Set.of(Material.DIRT_PATH, Material.GRAVEL, Material.COBBLESTONE, Material.MOSSY_COBBLESTONE);

    private RoadSpot() {
    }

    /** @return the closest road or path, or the same place if there is none in the loaded chunks around it */
    static @NotNull RoadMap.Point near(@NotNull World world, @NotNull RoadMap.Point place) {
        int radius = place.road() ? ROAD_RADIUS : RADIUS;
        RoadMap.Point best = place;
        int nearest = Integer.MAX_VALUE;
        for (int dz = -radius; dz <= radius; dz++) {
            for (int dx = -radius; dx <= radius; dx++) {
                int distance = dx * dx + dz * dz;
                if (distance < nearest && isRoad(world, place.x() + dx, place.z() + dz)) {
                    nearest = distance;
                    best = new RoadMap.Point(place.x() + dx, place.z() + dz, true);
                }
            }
        }
        return best;
    }

    private static boolean isRoad(World world, int x, int z) {
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            return false;
        }
        Block block = world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        return !block.isLiquid() && (BLOCKS.contains(block.getType()) || BIOMES.contains(block.getBiome().getKey().toString()));
    }
}

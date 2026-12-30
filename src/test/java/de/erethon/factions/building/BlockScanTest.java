package de.erethon.factions.building;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BlockScanTest {

    @Test
    void countsExactlyTheBlocksOfTheBox() {
        // Across several chunks and below zero, where rounding goes wrong first.
        BlockScan.Box box = new BlockScan.Box(-19, -3, 5, 17, 9, 40);
        Map<BuildSiteCoordinate, String> world = new HashMap<>();
        Random random = new Random(1);
        String[] types = {"air", "log", "stone"};
        Map<String, Integer> counts = new HashMap<>();
        Set<BuildSiteCoordinate> logs = new HashSet<>();
        for (int x = -40; x < 40; x++) {
            for (int y = -10; y < 20; y++) {
                for (int z = -10; z < 60; z++) {
                    String type = types[random.nextInt(types.length)];
                    BuildSiteCoordinate coordinate = new BuildSiteCoordinate(x, y, z);
                    world.put(coordinate, type);
                    if (x >= -19 && x <= 17 && y >= -3 && y <= 9 && z >= 5 && z <= 40) {
                        counts.merge(type, 1, Integer::sum);
                        if (type.equals("log")) logs.add(coordinate);
                    }
                }
            }
        }

        BlockScan<String> scan = new BlockScan<>(box, Set.of("log"));
        for (int chunkX = -19 >> 4; chunkX <= 17 >> 4; chunkX++) {
            for (int chunkZ = 5 >> 4; chunkZ <= 40 >> 4; chunkZ++) {
                int startX = chunkX << 4, startZ = chunkZ << 4;
                scan.add(chunkX, chunkZ, (x, y, z) -> world.get(new BuildSiteCoordinate(startX + x, y, startZ + z)));
            }
        }
        assertEquals(counts, scan.getCounts());
        assertEquals(Map.of("log", logs), scan.getFound());
    }
}

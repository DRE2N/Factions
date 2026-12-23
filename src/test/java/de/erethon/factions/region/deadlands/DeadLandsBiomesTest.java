package de.erethon.factions.region.deadlands;

import net.minecraft.core.IdMapper;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DeadLandsBiomesTest {

    private static PalettedContainer<String> section() {
        IdMapper<String> biomes = new IdMapper<>();
        biomes.add("plains");
        biomes.add("dead");
        return new PalettedContainer<>("plains", Strategy.createForBiomes(biomes), null);
    }

    @Test
    void allCellsCoverTheWholeSection() {
        PalettedContainer<String> section = section();
        for (int cell = 0; cell < 64; cell++) {
            DeadLandsBiomes.fillCell(section, cell & 3, cell >> 4, cell >> 2 & 3, "dead");
        }
        for (int i = 0; i < 4096; i++) {
            assertEquals("dead", section.get(i & 15, i >> 8, i >> 4 & 15), "block " + i);
        }
    }

    @Test
    void oneCellOnlyPaintsItsOwnBlocks() {
        PalettedContainer<String> section = section();
        DeadLandsBiomes.fillCell(section, 1, 2, 3, "dead");
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    boolean inside = x >> 2 == 1 && y >> 2 == 2 && z >> 2 == 3;
                    assertEquals(inside ? "dead" : "plains", section.get(x, y, z));
                }
            }
        }
    }
}

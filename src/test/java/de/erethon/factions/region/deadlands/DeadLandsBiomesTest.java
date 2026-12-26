package de.erethon.factions.region.deadlands;

import net.minecraft.core.IdMapper;
import net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket.ChunkBiomeData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    @Test
    void manyChunksAreSplitIntoSmallPackets() {
        List<ChunkBiomeData> chunks = new ArrayList<>();
        for (int i = 0; i < 700; i++) {
            chunks.add(new ChunkBiomeData(new ChunkPos(i, 0), new byte[10_000 + i]));
        }
        List<List<ChunkBiomeData>> packets = DeadLandsBiomes.split(chunks);
        for (List<ChunkBiomeData> packet : packets) {
            assertTrue(packet.stream().mapToInt(chunk -> chunk.buffer().length).sum() <= DeadLandsBiomes.MAX_PACKET_BYTES);
        }
        assertEquals(chunks, packets.stream().flatMap(List::stream).toList());
        assertTrue(DeadLandsBiomes.split(List.of()).isEmpty());
    }
}

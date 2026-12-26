package de.erethon.factions.region.deadlands;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeadLandsServiceTest {

    @Test
    void warmthFadesFasterDeeperInTheFog() {
        assertEquals(1, DeadLandsService.depthDrain(0));
        assertEquals(2, DeadLandsService.depthDrain(16));
        assertEquals(3, DeadLandsService.depthDrain(200));
        for (int depth = 0; depth < 32; depth++) {
            assertTrue(DeadLandsService.depthDrain(depth) < DeadLandsService.depthDrain(depth + 1), "depth " + depth);
        }
    }
}

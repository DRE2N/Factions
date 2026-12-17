package de.erethon.factions.atmosphere;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AtmosphereViewTest {

    private static final int CELLS = AtmosphereView.GRID * AtmosphereView.GRID;

    @Test
    void packsTwoCellsIntoOneValue() {
        MoodMap.Cell[] cells = new MoodMap.Cell[CELLS];
        cells[0] = new MoodMap.Cell(60, 3);
        cells[1] = new MoodMap.Cell(75, 0);
        cells[CELLS - 1] = new MoodMap.Cell(64, 15);
        Map<Integer, Integer> slots = slots(AtmosphereView.payload(cells, -2, 1, 1234, 255, 127));
        assertEquals(8388608 - 64, slots.get(383));
        assertEquals(8388608 + 32, slots.get(384));
        assertEquals((60 + 2048) << 12 | 1, slots.get(385));
        assertEquals(1234, slots.get(386));
        assertEquals(127 << 8 | 255, slots.get(387));
        assertEquals((1 << 4 | 3) << 12 | 16 << 4, slots.get(400));
        assertEquals(0, slots.get(401));
        assertEquals(5 << 4 | 15, slots.get(497));
    }

    @Test
    void staysInItsSlotsAndFitsHighMountains() {
        MoodMap.Cell[] cells = new MoodMap.Cell[CELLS];
        for (int i = 0; i < cells.length; i++) {
            cells[i] = new MoodMap.Cell(-60 + i * 5, i % 16);
        }
        Map<Integer, Integer> slots = slots(AtmosphereView.payload(cells, 0, 0, 23999, 0, 255));
        assertTrue(slots.keySet().stream().allMatch(slot -> slot >= 382 && slot < 498 || slot == 511));
        int step = slots.get(385) & 4095, highest = slots.get(497) >> 4 & 255;
        assertEquals(-60 + (CELLS - 1) * 5, -60 + (highest - 1) * step, step);
        slots.values().forEach(value -> assertEquals(value & 0xFFFFFF, value));
    }

    @Test
    void everyMoodHasAVoiceAtAnyTime() {
        for (Mood mood : Mood.values()) {
            for (double random = 0; random < 1; random += 0.05) {
                assertNotEquals(Mood.Time.NIGHT, mood.pickVoice(true, random).time());
                assertNotEquals(Mood.Time.DAY, mood.pickVoice(false, random).time());
            }
        }
    }

    private static Map<Integer, Integer> slots(int[] payload) {
        Map<Integer, Integer> slots = new HashMap<>();
        for (int i = 0; i < payload.length; i += 2) {
            assertNull(slots.put(payload[i], payload[i + 1]), "Slot used twice");
        }
        return slots;
    }
}

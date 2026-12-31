package de.erethon.factions.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RepeatFilterTest {

    private final RepeatFilter filter = new RepeatFilter(1000);

    @Test
    void holdsBackRepeatsAndCountsThem() {
        assertEquals(0, filter.pass("Broken", 0));
        assertEquals(-1, filter.pass("Broken", 1));
        assertEquals(-1, filter.pass("Broken", 999));
        assertEquals(2, filter.pass("Broken", 1000));
        assertEquals(-1, filter.pass("Broken", 1001));
        assertEquals(1, filter.pass("Broken", 2000));
    }

    @Test
    void messagesThatDifferInNumbersOrIdsAreTheSame() {
        assertEquals(0, filter.pass("Chunk (12, -4) of 0ea1b2c3-1bb2-4f5e-8f1a-3ba4cb5d6e7f", 0));
        assertEquals(-1, filter.pass("Chunk (7, -133) of ddf1c2a3-4a5b-46c7-9bdf-1bb2bc3d4e5f", 1));
        assertEquals(0, filter.pass("Region (7, -133) of ddf1c2a3-4a5b-46c7-9bdf-1bb2bc3d4e5f", 1));
    }

    @Test
    void forgetsOldMessages() {
        for (int i = 0; i < 1000; i++) {
            assertEquals(0, filter.pass("Error " + "x".repeat(i), i * 10L));
        }
        assertEquals(0, filter.pass("Error ", 20_000));
    }
}

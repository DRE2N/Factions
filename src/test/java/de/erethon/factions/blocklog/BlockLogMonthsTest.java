package de.erethon.factions.blocklog;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockLogMonthsTest {

    private static final List<String> PARTITIONS = List.of("block_log_2026_12", "block_log_2026_06", "block_log_2026_07", "block_log_default", "block_log_2026_07_old");

    private static List<String> expired(LocalDate today, int days) {
        return List.copyOf(BlockLogMonths.expired(PARTITIONS, today, days).values());
    }

    @Test
    void keepsEverythingByDefault() {
        assertTrue(expired(LocalDate.of(2099, 1, 1), 0).isEmpty());
    }

    @Test
    void dropsAMonthOnlyWhenItsLastDayIsTooOld() {
        assertEquals(List.of("block_log_2026_06"), expired(LocalDate.of(2026, 8, 30), 30));
        assertEquals(List.of("block_log_2026_06", "block_log_2026_07"), expired(LocalDate.of(2026, 8, 31), 30));
    }
}

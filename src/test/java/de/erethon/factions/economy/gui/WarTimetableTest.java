package de.erethon.factions.economy.gui;

import de.erethon.factions.war.WarPhase;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WarTimetableTest {
    private static final ZonedDateTime NOON = ZonedDateTime.of(2026, 1, 5, 12, 3, 0, 0, ZoneId.of("Europe/Berlin"));

    @Test
    void findsTheMinuteAPhaseStarts() {
        Function<ZonedDateTime, WarPhase> schedule = time -> {
            LocalTime clock = time.toLocalTime();
            return clock.isBefore(LocalTime.of(19, 0)) || !clock.isBefore(LocalTime.of(21, 30)) ? WarPhase.PEACE : WarPhase.SCORING;
        };
        List<WarTimetable.Entry> entries = WarTimetable.scan(NOON, schedule);
        assertEquals(new WarTimetable.Entry(WarPhase.PEACE, NOON, NOON.withHour(19).withMinute(0)), entries.get(0));
        assertEquals(new WarTimetable.Entry(WarPhase.SCORING, NOON.withHour(19).withMinute(0), NOON.withHour(21).withMinute(30)), entries.get(1));
        assertEquals(28, entries.size());
    }

    @Test
    void aPhaseWithoutAnEndHasNoEntry() {
        assertTrue(WarTimetable.scan(NOON, time -> WarPhase.PEACE).isEmpty());
    }
}

package de.erethon.factions.war;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import java.io.File;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * @author Fyreum
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class WarPhaseManagerTest {

    private WarPhaseManager warPhaseManager;

    @BeforeAll
    void beforeClass() {
        warPhaseManager = new WarPhaseManager(new File("test", "schedule.yml"));
    }

    /** Wednesday has a war evening, Thursday is peaceful. */
    private Map<Integer, WarPhaseStage> days() {
        Map<Integer, WarPhaseStage> days = new HashMap<>();
        for (int day = 1; day <= 7; day++) {
            days.put(day, new WarPhaseStage(24 * HOUR, 0, WarPhase.PEACE));
        }
        WarPhaseStage truce = new WarPhaseStage(19 * HOUR, 0, WarPhase.TRUCE);
        truce.setNextStage(new WarPhaseStage(5 * HOUR, 19 * HOUR, WarPhase.SCORING));
        days.put(3, truce);
        return days;
    }

    private static final long HOUR = 3_600_000;
    private static final ZonedDateTime WEDNESDAY = ZonedDateTime.parse("2026-12-23T00:00:00+01:00[Europe/Berlin]");

    @Test
    void advancesWithinTheDay() {
        warPhaseManager.setPosition(WEDNESDAY, days());
        assertEquals(WarPhase.SCORING, warPhaseManager.advance(WEDNESDAY.plusHours(19)).getWarPhase());
    }

    @Test
    void entersTheFirstPhaseOfTheNextDayJustBeforeAndJustAfterMidnight() {
        for (long offset : new long[]{-30, 0, 30}) {
            Map<Integer, WarPhaseStage> days = days();
            WarPhaseStage scoring = days.get(3).getNextStage();
            days.put(3, scoring);
            warPhaseManager.setPosition(WEDNESDAY, days);
            WarPhaseStage next = warPhaseManager.advance(WEDNESDAY.plusDays(1).plusNanos(offset * 1_000_000));
            assertSame(days.get(4), next, "offset " + offset);
            // The old stage stays until the switch, which compares the two
            assertSame(scoring, warPhaseManager.getCurrentWarPhaseStage());
        }
    }

    @Test
    void theWeekFollowsTheCalendar() {
        java.time.LocalDate start = java.time.LocalDate.parse("2026-12-23");
        assertEquals(1, WarPhaseManager.weekOf(start, start.plusDays(4), 6));
        assertEquals(2, WarPhaseManager.weekOf(start, start.plusDays(5), 6));
        assertEquals(1, WarPhaseManager.weekOf(start, start.plusWeeks(6), 6));
    }

    @Test
    void calculateWeeks() {
        String week = "3-2";
        String[] split = week.split("-");
        int start = Integer.parseInt(split[0]);
        int end = Integer.parseInt(split[1]);
        System.out.println(start);
        while (start != end) {
            if (++start > 7) {
                start -= 7;
            }
            System.out.println(start);
        }
    }

}

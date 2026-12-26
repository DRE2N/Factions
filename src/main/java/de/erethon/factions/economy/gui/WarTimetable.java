package de.erethon.factions.economy.gui;

import de.erethon.factions.Factions;
import de.erethon.factions.util.FUtil;
import de.erethon.factions.war.WarPhase;
import de.erethon.factions.war.WarPhaseManager;

import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** The war phases of the next two weeks. */
final class WarTimetable {
    private static final int DAYS = 14;
    private static final int STEP_MINUTES = 5;

    /** One phase. The first one started before now, and the last one may go on. */
    record Entry(WarPhase phase, ZonedDateTime start, ZonedDateTime end) { }

    private ZonedDateTime read;
    private List<Entry> entries = List.of();

    /** @return the phases from now on, empty if they are switched by hand */
    List<Entry> entries() {
        WarPhaseManager manager = Factions.get().getWar().getPhaseManager();
        if (manager.isDebugMode()) return List.of();
        ZonedDateTime now = FUtil.getDateTime().truncatedTo(ChronoUnit.MINUTES);
        if (!now.equals(read)) {
            entries = scan(now, manager::getScheduledPhaseAt);
            read = now;
        }
        return entries;
    }

    static List<Entry> scan(ZonedDateTime now, Function<ZonedDateTime, WarPhase> schedule) {
        List<Entry> entries = new ArrayList<>();
        ZonedDateTime end = now.plusDays(DAYS), start = now, at = now;
        WarPhase phase = schedule.apply(now);
        while (at.isBefore(end)) {
            ZonedDateTime next = at.plusMinutes(STEP_MINUTES);
            if (schedule.apply(next) == phase) {
                at = next;
                continue;
            }
            do at = at.plusMinutes(1);
            while (schedule.apply(at) == phase);
            entries.add(new Entry(phase, start, at));
            start = at;
            phase = schedule.apply(at);
        }
        return entries;
    }
}

package de.erethon.factions.economy;

import de.erethon.factions.util.FUtil;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PaydayTest {

    private static String latest(String time) {
        return TaxManager.latestPayday(LocalDateTime.parse(time).atZone(FUtil.ZONE_ID)).toString();
    }

    @Test
    void changesAtNoon() {
        assertEquals("2026-12-25", latest("2026-12-26T00:00:00"));
        assertEquals("2026-12-25", latest("2026-12-26T11:59:59"));
        assertEquals("2026-12-26", latest("2026-12-26T12:00:00"));
        assertEquals("2026-12-26", latest("2026-12-26T23:59:59"));
    }

    @Test
    void happensOncePerDayEvenWhenTheClockChanges() {
        LocalDate last = LocalDate.parse("2026-03-26");
        int paydays = 0;
        for (var now = LocalDateTime.parse("2026-03-27T00:00:00").atZone(FUtil.ZONE_ID); now.getDayOfMonth() < 31; now = now.plusMinutes(1)) {
            LocalDate latest = TaxManager.latestPayday(now);
            if (!latest.isAfter(last)) continue;
            last = latest;
            paydays++;
        }
        assertEquals(4, paydays);
    }
}

package de.erethon.factions.faction;

import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FactionCacheTest {

    private static final long NOW = TimeUnit.DAYS.toMillis(20_000);

    private static boolean inactiveAfter(int daysAway, int limit) {
        return FactionCache.isInactive(NOW - TimeUnit.DAYS.toMillis(daysAway), limit, NOW);
    }

    @Test
    void membersAreInactiveOnceTheLimitIsReached() {
        assertFalse(inactiveAfter(59, 60));
        assertTrue(inactiveAfter(60, 60));
    }

    @Test
    void nobodyIsInactiveWithoutALastVisit() {
        assertFalse(FactionCache.isInactive(0, 60, NOW));
    }

    @Test
    void zeroDaysTurnsItOff() {
        assertFalse(inactiveAfter(5000, 0));
    }
}

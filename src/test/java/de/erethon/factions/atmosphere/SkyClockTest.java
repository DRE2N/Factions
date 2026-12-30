package de.erethon.factions.atmosphere;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.function.LongUnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkyClockTest {

    private final SkyClock clock = new SkyClock();

    /** Updates every 5 ticks and checks what the shader shows. @return the different values that were sent */
    private Set<Integer> run(long from, long to, LongUnaryOperator playerTime) {
        Set<Integer> sent = new HashSet<>();
        for (long tick = from; tick < to; tick += 5) {
            long time = playerTime.applyAsLong(tick);
            int value = clock.update(time, tick);
            long shown = Math.floorMod((value >= SkyClock.FIXED ? 0 : tick) + (value & 65535), 24000L);
            long difference = Math.floorMod(shown - time + 12000, 24000L) - 12000;
            assertTrue(Math.abs(difference) <= 20, "Shows " + shown + " at " + time);
            sent.add(value);
        }
        return sent;
    }

    @Test
    void runningClockIsSentOnce() {
        assertEquals(Set.of(1000), run(5000, 100_000, tick -> tick + 1000));
    }

    @Test
    void frozenClockIsSentOnceMore() {
        assertEquals(2, run(5000, 100_000, tick -> 6000).size());
        assertEquals(SkyClock.FIXED | 6000, clock.update(6000, 100_000));
    }

    @Test
    void followsAChangeBetweenBoth() {
        run(0, 10_000, tick -> tick);
        run(10_000, 20_000, tick -> 10_000);
        assertEquals(1, run(20_100, 40_000, tick -> 10_000).size());
        run(40_000, 60_000, tick -> tick - 30_000);
        assertEquals(1, run(60_000, 80_000, tick -> tick - 30_000).size());
    }

    @Test
    void sleepingJumps() {
        run(0, 13_000, tick -> tick);
        assertTrue(run(13_000, 40_000, tick -> tick + 11_000).size() <= 3);
    }
}

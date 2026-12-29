package de.erethon.factions.war.structure;

import de.erethon.factions.war.structure.CaptureProgress.Outcome;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CaptureProgressTest {

    private final CaptureProgress<String> progress = new CaptureProgress<>();

    private Outcome run(int seconds, Map<String, Integer> players) {
        Outcome outcome = Outcome.NOTHING;
        for (int i = 0; i < seconds; i++) {
            outcome = progress.advance(players, "owner", 10, lead -> 1);
        }
        return outcome;
    }

    @Test
    void oneAttackerCapturesInTime() {
        assertEquals(Outcome.NOTHING, run(9, Map.of("red", 1)));
        assertEquals(Outcome.CAPTURED, run(1, Map.of("red", 1)));
        assertEquals("red", progress.attacker());
    }

    @Test
    void aTieStopsAndDefendersPushBack() {
        run(5, Map.of("red", 2));
        assertEquals(Outcome.CONTESTED, run(3, Map.of("red", 1, "owner", 1)));
        assertEquals(5, progress.seconds());
        assertEquals(Outcome.REPELLED, run(5, Map.of("red", 1, "owner", 2)));
        assertNull(progress.attacker());
        assertEquals(5, progress.takePeak());
    }

    @Test
    void anotherAttackerStartsFromZero() {
        run(4, Map.of("red", 1));
        run(4, Map.of("blue", 1));
        assertEquals("blue", progress.attacker());
        assertEquals(0, progress.seconds());
        assertEquals(Outcome.CAPTURED, run(10, Map.of("blue", 1)));
    }

    @Test
    void clickingFasterDoesNotBreakGatesFaster() {
        SiegeTarget.HitClock clock = new SiegeTarget.HitClock();
        UUID slow = UUID.randomUUID(), fast = UUID.randomUUID();
        double slowDamage = 0, fastDamage = 0;
        for (long time = 0; time <= 20_000; time += 50) {
            fastDamage += clock.hit(fast, time);
            if (time % 1000 == 0) {
                slowDamage += clock.hit(slow, time);
            }
        }
        assertEquals(slowDamage, fastDamage, 0.01);
        assertEquals(20.5, fastDamage, 0.01);
    }
}

package de.erethon.factions.war.structure;

import de.erethon.factions.player.FPlayer;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Something attackers have to break. */
public interface SiegeTarget {

    /** @param seconds how long the attacker worked on it */
    void damage(double seconds, @NotNull FPlayer attacker);

    @NotNull HitClock getHitClock();

    /**
     * Turns hits into working time. Everybody who keeps hitting does the same damage, no matter how fast they click
     * or what they wield.
     */
    final class HitClock {

        static final double LONGEST_PAUSE = 1.5;
        static final double FIRST_HIT = 0.5;

        private final Map<UUID, Long> lastHits = new HashMap<>();

        double hit(@NotNull UUID player, long millis) {
            Long last = lastHits.put(player, millis);
            if (last == null) {
                return FIRST_HIT;
            }
            double pause = (millis - last) / 1000.0;
            return pause > LONGEST_PAUSE * 4 ? FIRST_HIT : Math.clamp(pause, 0, LONGEST_PAUSE);
        }

        void clear() {
            lastHits.clear();
        }
    }
}

package de.erethon.factions.war.structure;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.function.IntToDoubleFunction;

/** How far an attacker has come in a capture circle. The side with the most players in it moves the progress. */
final class CaptureProgress<A> {

    enum Outcome {
        NOTHING, CONTESTED, CAPTURED,
        /** An attack was pushed back completely. */
        REPELLED
    }

    private @Nullable A attacker;
    private double seconds;
    private double peak;

    /**
     * Advances by one second.
     *
     * @param players how many players each side has in the circle
     * @param speed   how fast a side is by its lead over the next one
     */
    @NotNull Outcome advance(@NotNull Map<A, Integer> players, @Nullable A owner, double duration, @NotNull IntToDoubleFunction speed) {
        A strongest = null;
        int most = 0, second = 0;
        for (Map.Entry<A, Integer> side : players.entrySet()) {
            if (side.getValue() > most) {
                second = most;
                most = side.getValue();
                strongest = side.getKey();
            } else {
                second = Math.max(second, side.getValue());
            }
        }
        if (strongest != null && most == second) {
            return Outcome.CONTESTED;
        }
        if (strongest == null || strongest.equals(owner)) {
            return fallBack(strongest == null ? 1 : speed.applyAsDouble(most - second), null);
        }
        if (attacker != null && !strongest.equals(attacker)) {
            return fallBack(speed.applyAsDouble(most - second), strongest);
        }
        attacker = strongest;
        seconds += speed.applyAsDouble(most - second);
        peak = Math.max(peak, seconds);
        return seconds >= duration ? Outcome.CAPTURED : Outcome.NOTHING;
    }

    private Outcome fallBack(double amount, @Nullable A next) {
        if (attacker == null) {
            return Outcome.NOTHING;
        }
        seconds -= amount;
        if (seconds > 0) {
            return Outcome.NOTHING;
        }
        seconds = 0;
        attacker = next;
        return Outcome.REPELLED;
    }

    void reset() {
        attacker = null;
        seconds = 0;
        peak = 0;
    }

    /** @return the furthest any attack came since the last call */
    double takePeak() {
        double value = peak;
        peak = 0;
        return value;
    }

    @Nullable A attacker() {
        return attacker;
    }

    double seconds() {
        return seconds;
    }
}

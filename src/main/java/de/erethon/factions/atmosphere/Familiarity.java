package de.erethon.factions.atmosphere;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.Map;

/**
 * How used a player is to each atmosphere. One is strongest when the player arrives, and settles down while they stay,
 * so that it does not get in the way of those who live and build there. Once they leave, it slowly becomes new again.
 */
final class Familiarity {

    static final double SETTLE_SECONDS = 5 * 60, FORGET_SECONDS = 20 * 60;
    /** The share of the full effect that is shown on arrival, and to those who have been there for a while. */
    static final double ARRIVAL = 0.85, SETTLED = 0.4;

    private final Map<Mood, Double> levels = new EnumMap<>(Mood.class);
    private boolean arrived;

    void update(@Nullable Mood here, double seconds) {
        levels.replaceAll((mood, level) -> mood == here ? level : Math.max(0, level - seconds / FORGET_SECONDS));
        if (here != null) {
            levels.merge(here, seconds / SETTLE_SECONDS, (level, more) -> Math.min(1, level + more));
            // Those who log in somewhere have been there before.
            if (!arrived) {
                levels.put(here, 1.0);
            }
        }
        arrived = true;
    }

    /** 0 for a place that is new to the player, 1 for one they are used to. */
    double get(@NotNull Mood mood) {
        return levels.getOrDefault(mood, 0.0);
    }

    double getStrength(@NotNull Mood mood) {
        return ARRIVAL + (SETTLED - ARRIVAL) * get(mood);
    }
}

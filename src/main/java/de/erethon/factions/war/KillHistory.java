package de.erethon.factions.war;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Remembers recent kills per killer and victim, so repeated kills of the same player score less.
 */
public final class KillHistory {

    private final Map<UUID, Map<UUID, Deque<Long>>> kills = new HashMap<>();

    /**
     * Records a kill and returns how many kills of the same victim by the same killer happened inside the window before it.
     */
    public int record(@NotNull UUID killer, @NotNull UUID victim, long now, long windowMillis) {
        Deque<Long> times = kills.computeIfAbsent(killer, k -> new HashMap<>()).computeIfAbsent(victim, v -> new ArrayDeque<>());
        while (!times.isEmpty() && now - times.peekFirst() >= windowMillis) {
            times.pollFirst();
        }
        int earlier = times.size();
        if (windowMillis > 0) {
            times.addLast(now);
        }
        prune(now, windowMillis);
        return earlier;
    }

    private void prune(long now, long windowMillis) {
        if (kills.size() < 512) {
            return;
        }
        kills.values().forEach(victims -> victims.values().removeIf(times -> times.isEmpty() || now - times.peekLast() >= windowMillis));
        kills.values().removeIf(Map::isEmpty);
    }
}

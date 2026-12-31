package de.erethon.factions.util;

import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Lets a message pass only once in a while. Messages that differ only in their numbers or UUIDs count as the same one,
 * as an error often comes with the coordinates or the id of whatever it is about.
 */
public class RepeatFilter {

    private static final Pattern VARIABLE = Pattern.compile("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}|\\d+");
    private static final int CLEANED_UP_FROM = 200;

    private final long interval;
    private final Map<String, Seen> seen = new HashMap<>();

    /** @param interval how long a message is held back after it passed, in milliseconds */
    public RepeatFilter(long interval) {
        this.interval = interval;
    }

    /** @return how many like it were held back since the last one passed, or -1 if this one is held back too */
    public synchronized int pass(@NotNull String message, long now) {
        String key = VARIABLE.matcher(message).replaceAll("#");
        Seen last = seen.get(key);
        if (last != null && now - last.passedAt < interval) {
            last.heldBack++;
            return -1;
        }
        if (seen.size() >= CLEANED_UP_FROM) {
            seen.values().removeIf(entry -> now - entry.passedAt >= interval);
        }
        seen.put(key, new Seen(now));
        return last == null ? 0 : last.heldBack;
    }

    private static class Seen {

        private final long passedAt;
        private int heldBack;

        private Seen(long passedAt) {
            this.passedAt = passedAt;
        }
    }
}

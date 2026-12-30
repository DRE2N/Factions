package de.erethon.factions.data;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Saves that collect their state on the main thread. What changed is saved once at the next tick, no matter how often it changed until then.
 * The regular saves of everything are spread over as many ticks as they need.
 */
public final class PendingSaves {

    private final Consumer<Throwable> errors;
    private final Map<Object, Runnable> changed = new LinkedHashMap<>();
    private final Deque<Runnable> regular = new ArrayDeque<>();

    public PendingSaves(@NotNull Consumer<Throwable> errors) {
        this.errors = errors;
    }

    /**
     * Saves something at the next tick. Can be called from any thread.
     *
     * @param key what is saved. Of several saves with the same key only the last one runs
     */
    public synchronized void soon(@NotNull Object key, @NotNull Runnable save) {
        changed.put(key, save);
    }

    /** Adds saves that have time. Does nothing if the last ones are not finished yet. */
    public synchronized void regular(@NotNull Collection<Runnable> saves) {
        if (regular.isEmpty()) {
            regular.addAll(saves);
        }
    }

    /** Saves what changed, and some of the rest. Call this once per tick on the main thread. */
    public void tick(long nanos) {
        flush();
        long end = System.nanoTime() + nanos;
        do {
            Runnable save = pollRegular();
            if (save == null) {
                return;
            }
            run(save);
        } while (System.nanoTime() < end);
    }

    /** Saves everything that changed right away. */
    public void flush() {
        List<Runnable> saves;
        synchronized (this) {
            if (changed.isEmpty()) {
                return;
            }
            saves = new ArrayList<>(changed.values());
            changed.clear();
        }
        saves.forEach(this::run);
    }

    /** Saves everything that is left right away, the regular saves as well. Main thread only. */
    public void finish() {
        flush();
        Runnable save;
        while ((save = pollRegular()) != null) {
            run(save);
        }
        flush();
    }

    private synchronized Runnable pollRegular() {
        return regular.poll();
    }

    /** Drops the regular saves that did not run yet. */
    public synchronized void cancelRegular() {
        regular.clear();
    }

    private void run(Runnable save) {
        try {
            save.run();
        } catch (Exception | LinkageError e) {
            // One broken entry must not keep all others from being saved.
            errors.accept(e);
        }
    }
}

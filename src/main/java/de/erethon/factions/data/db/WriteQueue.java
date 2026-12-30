package de.erethon.factions.data.db;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Writes complete states of rows in the background, one after the other.
 * A newer state replaces one of the same row that still waits, so an older state never lands after a newer one.
 * Failed writes are tried again. Readers call {@link #settle} first, so that they never see an older state than the one saved last.
 */
class WriteQueue {

    static final int ATTEMPTS = 5;

    /** A row: the table and what identifies the row in it. */
    record Key(@NotNull String table, @NotNull Object id) {
    }

    private record Write(Runnable action, int attempt) {
    }

    private final Executor executor;
    private final long retryDelay;
    private final Consumer<String> errors;

    private final Map<Key, Write> waiting = new LinkedHashMap<>();
    private final Set<Key> running = new HashSet<>();
    private boolean working;
    private boolean closed;

    /**
     * @param executor   runs the writes, at most one at a time
     * @param retryDelay the pause after a failed write in milliseconds
     */
    WriteQueue(@NotNull Executor executor, long retryDelay, @NotNull Consumer<String> errors) {
        this.executor = executor;
        this.retryDelay = retryDelay;
        this.errors = errors;
    }

    /** Takes a write from any thread. The state has to be complete already, the action runs on another thread. */
    void submit(@NotNull Key key, @NotNull Runnable action) {
        synchronized (this) {
            if (!closed) {
                waiting.put(key, new Write(action, 1));
                if (!working) {
                    working = true;
                    executor.execute(this::work);
                }
                return;
            }
        }
        errors.accept("Could not save " + key + ": the database is already closed");
    }

    private void work() {
        while (true) {
            Key key;
            Write write;
            synchronized (this) {
                key = closed ? null : next(any -> true);
                if (key == null) {
                    working = false;
                    notifyAll();
                    return;
                }
                write = waiting.remove(key);
                running.add(key);
            }
            if (!run(key, write)) {
                // The database may be gone for a moment. The thread is free for other work meanwhile.
                CompletableFuture.delayedExecutor(retryDelay, TimeUnit.MILLISECONDS, executor).execute(this::work);
                return;
            }
        }
    }

    private @Nullable Key next(Predicate<Key> filter) {
        for (Key key : waiting.keySet()) {
            if (!running.contains(key) && filter.test(key)) {
                return key;
            }
        }
        return null;
    }

    /** Runs a write that was moved to {@link #running} before. */
    private boolean run(Key key, Write write) {
        Throwable error = null;
        try {
            write.action.run();
        } catch (Exception | LinkageError e) {
            error = e;
        }
        boolean again = error != null && write.attempt < ATTEMPTS;
        synchronized (this) {
            running.remove(key);
            if (again) {
                waiting.putIfAbsent(key, new Write(write.action, write.attempt + 1));
            }
            notifyAll();
        }
        if (error != null) {
            errors.accept("Could not save " + key + (again ? ", trying again: " : ", giving up: ") + error.getMessage());
        }
        return error == null;
    }

    /** Makes sure that everything saved so far for the matching rows is in the database. Waiting writes run on the calling thread. */
    void settle(@NotNull Predicate<Key> filter) {
        settle(filter, Long.MAX_VALUE);
    }

    private boolean settle(Predicate<Key> filter, long deadline) {
        Set<Key> failed = new HashSet<>();
        while (true) {
            Key key;
            Write write;
            synchronized (this) {
                key = next(candidate -> filter.test(candidate) && !failed.contains(candidate));
                if (key == null) {
                    if (running.stream().noneMatch(filter)) {
                        return failed.isEmpty();
                    }
                    if (!await(deadline)) {
                        return false;
                    }
                    continue;
                }
                if (System.currentTimeMillis() >= deadline) {
                    return false;
                }
                write = waiting.remove(key);
                running.add(key);
            }
            if (!run(key, write)) {
                failed.add(key);
            }
        }
    }

    private boolean await(long deadline) {
        long left = deadline - System.currentTimeMillis();
        if (left <= 0) {
            return false;
        }
        try {
            wait(Math.min(left, 1000));
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    synchronized int size() {
        return waiting.size() + running.size();
    }

    /**
     * Writes everything that is left on the calling thread and takes nothing more.
     *
     * @param millis how long this may take before the rest is given up
     */
    void close(long millis) {
        long deadline = System.currentTimeMillis() + millis;
        // Twice, as a single write may fail for reasons that are gone a moment later.
        if (!settle(key -> true, deadline)) {
            settle(key -> true, deadline);
        }
        synchronized (this) {
            closed = true;
            if (!waiting.isEmpty()) {
                errors.accept("Lost " + waiting.size() + " writes on shutdown: " + waiting.keySet());
            }
            waiting.clear();
        }
    }
}

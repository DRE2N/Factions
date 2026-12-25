package de.erethon.factions.war.entities.caravans;

import de.erethon.factions.region.RoadMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Asks the {@link RoadMap} for the ways of caravans and remembers them. Only one search runs at a time, so that players
 * who look for their own way do not have to wait. Only for the main thread.
 */
public final class CaravanRoutePlanner {

    /** Blocks between two nodes. */
    static final int NODE_DISTANCE = 16;
    /** Somebody may build a road or scan the world again. */
    private static final long FOUND_MILLIS = TimeUnit.MINUTES.toMillis(60);
    private static final long NONE_MILLIS = TimeUnit.MINUTES.toMillis(10);
    private static final long FAILED_MILLIS = TimeUnit.MINUTES.toMillis(1);
    /** The first scan of the world takes a few minutes, and searches wait for it. */
    private static final int TIMEOUT_MINUTES = 15;

    public enum Status {
        FOUND,
        /** The first search is not done yet. */
        SEARCHING,
        /** There is no road map, or it does not work. */
        UNAVAILABLE,
        /** Nobody gets there on foot. */
        NONE
    }

    /** @param nodes empty unless the way was found */
    public record Way(@NotNull Status status, @NotNull List<RoadMap.Point> nodes) {
    }

    private record Trip(@NotNull UUID world, @NotNull RoadMap.Point from, @NotNull RoadMap.Point to) {
    }

    private static final class Entry {
        private Way way = new Way(Status.SEARCHING, List.of());
        private boolean queued;
        private long askAgain = Long.MIN_VALUE;
    }

    private final Supplier<@Nullable RoadMap> roadMap;
    private final Executor mainThread;
    private final LongSupplier clock;
    private final Consumer<String> log;
    private final Map<Trip, Entry> entries = new HashMap<>();
    private final Queue<Trip> queue = new ArrayDeque<>();
    private boolean searching;
    private boolean problemLogged;

    /** @param clock in milliseconds */
    public CaravanRoutePlanner(@NotNull Supplier<@Nullable RoadMap> roadMap, @NotNull Executor mainThread, @NotNull LongSupplier clock, @NotNull Consumer<String> log) {
        this.roadMap = roadMap;
        this.mainThread = mainThread;
        this.clock = clock;
        this.log = log;
    }

    /** Returns what is known right now and starts a search if that is nothing, or old. */
    public @NotNull Way find(@NotNull UUID world, @NotNull RoadMap.Point from, @NotNull RoadMap.Point to) {
        Trip trip = new Trip(world, from, to);
        Entry entry = entries.computeIfAbsent(trip, key -> new Entry());
        if (!entry.queued && clock.getAsLong() >= entry.askAgain) {
            entry.queued = true;
            queue.add(trip);
            searchNext();
        }
        return entry.way;
    }

    private void searchNext() {
        while (!searching && !queue.isEmpty()) {
            Trip trip = queue.remove();
            RoadMap map = roadMap.get();
            if (map == null) {
                fail(trip, "no plugin offers a road map (is Atlas installed, with its minimap turned on?)");
                continue;
            }
            CompletableFuture<List<RoadMap.Point>> search;
            try {
                search = map.findWay(trip.world(), trip.from(), trip.to());
            } catch (RuntimeException e) {
                fail(trip, e.toString());
                continue;
            }
            searching = true;
            search.orTimeout(TIMEOUT_MINUTES, TimeUnit.MINUTES).whenCompleteAsync((bends, error) -> {
                searching = false;
                if (error != null) {
                    fail(trip, error.toString());
                } else {
                    finish(trip, bends);
                }
                searchNext();
            }, mainThread);
        }
    }

    private void finish(Trip trip, List<RoadMap.Point> bends) {
        if (problemLogged) {
            problemLogged = false;
            log.accept("Caravans can plan their routes again.");
        }
        Entry entry = entries.get(trip);
        entry.queued = false;
        entry.way = bends.isEmpty() ? new Way(Status.NONE, List.of()) : new Way(Status.FOUND, nodes(bends));
        entry.askAgain = clock.getAsLong() + (bends.isEmpty() ? NONE_MILLIS : FOUND_MILLIS);
    }

    /** What was known before stays valid. */
    private void fail(Trip trip, String reason) {
        if (!problemLogged) {
            problemLogged = true;
            log.accept("Caravans cannot plan new routes: " + reason + ". They try again every minute.");
        }
        Entry entry = entries.get(trip);
        entry.queued = false;
        entry.askAgain = clock.getAsLong() + FAILED_MILLIS;
        if (entry.way.status() == Status.SEARCHING) {
            entry.way = new Way(Status.UNAVAILABLE, List.of());
        }
    }

    /** Divides a way into short steps, because caravans only walk to places close to them. */
    static @NotNull List<RoadMap.Point> nodes(@NotNull List<RoadMap.Point> bends) {
        List<RoadMap.Point> nodes = new ArrayList<>();
        nodes.add(bends.getFirst());
        for (int i = 1; i < bends.size(); i++) {
            RoadMap.Point from = bends.get(i - 1), to = bends.get(i);
            int dx = to.x() - from.x(), dz = to.z() - from.z();
            int steps = (int) Math.ceil(Math.hypot(dx, dz) / NODE_DISTANCE);
            for (int step = 1; step < steps; step++) {
                double along = step / (double) steps;
                nodes.add(new RoadMap.Point((int) Math.round(from.x() + dx * along), (int) Math.round(from.z() + dz * along)));
            }
            if (steps > 0) {
                nodes.add(to);
            }
        }
        return List.copyOf(nodes);
    }
}

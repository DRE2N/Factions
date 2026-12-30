package de.erethon.factions.building;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The input and output chests of all sites by position. Main thread only.
 *
 * @param <T> what a chest belongs to
 */
final class ContainerIndex<T> {

    record Position(@NotNull UUID world, int x, int y, int z) {
    }

    private final Map<Position, T> owners = new HashMap<>();

    /** Replaces everything the owner had before, as sites are loaded and activated more than once. */
    void set(@NotNull T owner, @Nullable Position... positions) {
        owners.values().removeIf(other -> other == owner);
        for (Position position : positions) {
            if (position != null) {
                owners.put(position, owner);
            }
        }
    }

    @Nullable T get(@NotNull Position position) {
        return owners.get(position);
    }

    int size() {
        return owners.size();
    }
}

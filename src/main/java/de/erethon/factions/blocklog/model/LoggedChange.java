package de.erethon.factions.blocklog.model;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serializable;
import java.util.function.ToIntFunction;

/**
 * A change that still waits for the database. Block states that are given as data get their palette id only when they are written,
 * as a new state has to be stored first.
 */
public record LoggedChange(@NotNull BlockChange change, byte @Nullable [] oldData, byte @Nullable [] newData) implements Serializable {

    public LoggedChange(@NotNull BlockChange change) {
        this(change, null, null);
    }

    public @NotNull BlockChange resolve(@NotNull ToIntFunction<byte[]> palette) {
        if (oldData == null && newData == null) {
            return change;
        }
        return new BlockChange(change.id(), change.regionId(), change.x(), change.y(), change.z(), change.worldName(),
                oldData == null ? change.oldBlockId() : palette.applyAsInt(oldData),
                newData == null ? change.newBlockId() : palette.applyAsInt(newData),
                change.changeType(), change.causeUuid(), change.causeName(), change.timestamp(), change.baselineVersion());
    }
}

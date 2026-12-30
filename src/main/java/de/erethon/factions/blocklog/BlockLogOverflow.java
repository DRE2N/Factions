package de.erethon.factions.blocklog;

import de.erethon.factions.blocklog.model.LoggedChange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Keeps block changes on disk that the database could not take yet. Each file holds one list and is removed once it was written.
 */
class BlockLogOverflow {

    private static final String SUFFIX = ".changes";

    private final Path folder;
    private long last;

    BlockLogOverflow(@NotNull Path folder) {
        this.folder = folder;
    }

    synchronized void store(@NotNull List<LoggedChange> changes) throws IOException {
        Files.createDirectories(folder);
        last = Math.max(System.currentTimeMillis(), last + 1);
        Path file = folder.resolve(last + SUFFIX), unfinished = folder.resolve(last + ".tmp");
        try (ObjectOutputStream out = new ObjectOutputStream(new BufferedOutputStream(Files.newOutputStream(unfinished)))) {
            out.writeObject(new ArrayList<>(changes));
        }
        Files.move(unfinished, file, StandardCopyOption.ATOMIC_MOVE);
    }

    @Nullable Path oldest() throws IOException {
        if (!Files.isDirectory(folder)) {
            return null;
        }
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(file -> file.getFileName().toString().endsWith(SUFFIX)).min(Path::compareTo).orElse(null);
        }
    }

    @NotNull List<LoggedChange> read(@NotNull Path file) throws IOException {
        try (ObjectInputStream in = new ObjectInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            List<LoggedChange> changes = new ArrayList<>();
            for (Object change : (List<?>) in.readObject()) {
                changes.add((LoggedChange) change);
            }
            return changes;
        } catch (ClassNotFoundException | ClassCastException e) {
            throw new IOException(e);
        }
    }

    void remove(@NotNull Path file) throws IOException {
        Files.delete(file);
    }

    /** Keeps an unreadable file for a look by hand, without trying it again. */
    void setAside(@NotNull Path file) throws IOException {
        Files.move(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
    }
}

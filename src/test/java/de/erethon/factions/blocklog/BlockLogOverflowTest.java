package de.erethon.factions.blocklog;

import de.erethon.factions.blocklog.model.BlockChange;
import de.erethon.factions.blocklog.model.ChangeType;
import de.erethon.factions.blocklog.model.LoggedChange;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BlockLogOverflowTest {

    @TempDir
    Path folder;

    private static BlockChange change(int x) {
        return new BlockChange(3, x, 64, -5, "Erethon", 7, 0, ChangeType.PLAYER_BREAK, null, "Someone", new Timestamp(1000), 2);
    }

    @Test
    void changesComeBackInTheOrderTheyWereStored() throws IOException {
        BlockLogOverflow overflow = new BlockLogOverflow(folder.resolve("overflow"));
        assertNull(overflow.oldest());
        overflow.store(List.of(new LoggedChange(change(1)), new LoggedChange(change(2), new byte[]{1, 2}, null)));
        overflow.store(List.of(new LoggedChange(change(3))));

        Path first = overflow.oldest();
        List<LoggedChange> changes = overflow.read(first);
        assertEquals(change(1), changes.get(0).change());
        assertEquals(2, changes.get(1).resolve(data -> data.length).oldBlockId());
        assertEquals(0, changes.get(1).resolve(data -> data.length).newBlockId());
        overflow.remove(first);

        Path second = overflow.oldest();
        assertEquals(change(3), overflow.read(second).getFirst().resolve(data -> -1));
        overflow.remove(second);
        assertNull(overflow.oldest());
    }

    @Test
    void brokenFilesAreKeptButNotTriedAgain() throws IOException {
        BlockLogOverflow overflow = new BlockLogOverflow(folder);
        Files.writeString(folder.resolve("1.changes"), "broken");
        Path file = overflow.oldest();
        assertThrows(IOException.class, () -> overflow.read(file));
        overflow.setAside(file);
        assertNull(overflow.oldest());
        assertEquals("broken", Files.readString(folder.resolve("1.changes.broken")));
    }
}

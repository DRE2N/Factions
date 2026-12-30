package de.erethon.factions.data;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PendingSavesTest {

    private final List<Throwable> errors = new ArrayList<>();
    private final List<String> saved = new ArrayList<>();
    private final PendingSaves saves = new PendingSaves(errors::add);

    @Test
    void savesOnceHoweverOftenSomethingChanged() {
        for (int i = 0; i < 5; i++) saves.soon("town", () -> saved.add("town"));
        saves.soon("city", () -> saved.add("city"));
        saves.tick(0);
        saves.tick(0);
        assertEquals(List.of("town", "city"), saved);
    }

    @Test
    void aChangeDuringTheSaveIsSavedWithTheNextTick() {
        saves.soon("town", () -> {
            saved.add("first");
            saves.soon("town", () -> saved.add("second"));
        });
        saves.tick(0);
        assertEquals(List.of("first"), saved);
        saves.tick(0);
        assertEquals(List.of("first", "second"), saved);
    }

    @Test
    void spreadsTheRegularSaves() {
        saves.regular(List.of(() -> saved.add("a"), () -> saved.add("b"), () -> saved.add("c")));
        saves.tick(0);
        assertEquals(List.of("a"), saved);
        saves.regular(List.of(() -> saved.add("again"))); // Still busy
        saves.tick(0);
        saves.tick(0);
        saves.tick(0);
        assertEquals(List.of("a", "b", "c"), saved);
    }

    @Test
    void nothingIsLeftOnceItFinished() {
        saves.regular(List.of(() -> saved.add("a"), () -> saves.soon("late", () -> saved.add("late")), () -> saved.add("b")));
        saves.soon("town", () -> saved.add("town"));
        saves.tick(0);
        saves.finish();
        assertEquals(List.of("town", "a", "b", "late"), saved);
        saves.tick(1_000_000);
        assertEquals(4, saved.size());
    }

    @Test
    void aBrokenEntryDoesNotStopTheOthers() {
        saves.soon("broken", () -> {
            throw new IllegalStateException("no admin");
        });
        saves.soon("town", () -> saved.add("town"));
        saves.flush();
        assertEquals(List.of("town"), saved);
        assertEquals(1, errors.size());
    }
}

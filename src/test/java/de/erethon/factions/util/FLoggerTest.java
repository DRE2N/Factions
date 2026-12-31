package de.erethon.factions.util;

import de.erethon.factions.util.FLogger.Output;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FLoggerTest {

    @TempDir
    Path folder;

    @AfterEach
    void defaults() {
        FLogger.closeWriter();
        FLogger.loadOutputs(folder.resolve("missing.yml").toFile());
    }

    @Test
    void onlyVerboseShowsDetailsOnTheConsole() {
        assertTrue(Output.CONSOLE.reachesConsole(false));
        assertFalse(Output.CONSOLE.reachesConsole(true));
        assertTrue(Output.VERBOSE.reachesConsole(true));
        assertFalse(Output.FILE.reachesConsole(false));
        assertTrue(Output.FILE.reachesFile());
        assertFalse(Output.OFF.reachesFile());
    }

    @Test
    void takesOverTheOldSwitches() throws IOException {
        Path file = folder.resolve("logger.yml");
        Files.writeString(file, "DEBUG: true\nECONOMY: true\nWAR: false\nREGION: false\n");
        FLogger.loadOutputs(file.toFile());
        assertEquals(Output.FILE, FLogger.DEBUG.getOutput());
        assertEquals(Output.CONSOLE, FLogger.ECONOMY.getOutput());
        assertEquals(Output.OFF, FLogger.WAR.getOutput());
        assertEquals(Output.OFF, FLogger.REGION.getOutput());
        // The same again from the file it wrote
        String written = Files.readString(file);
        assertTrue(written.contains("ECONOMY: CONSOLE"), written);
        FLogger.loadOutputs(file.toFile());
        assertEquals(Output.FILE, FLogger.DEBUG.getOutput());
        assertEquals(Output.OFF, FLogger.WAR.getOutput());
        assertEquals(written, Files.readString(file));
    }

    @Test
    void readsWhatIsWrittenByHand() throws IOException {
        Path file = folder.resolve("logger.yml");
        Files.writeString(file, "ECONOMY: verbose\nPLAYER: OFF\nWEB: nonsense\n");
        FLogger.loadOutputs(file.toFile());
        assertEquals(Output.VERBOSE, FLogger.ECONOMY.getOutput());
        assertEquals(Output.OFF, FLogger.PLAYER.getOutput());
        assertEquals(Output.CONSOLE, FLogger.WEB.getOutput());
    }

    @Test
    void detailsAreInTheDebugFileAndTheLastOneIsKept() throws IOException {
        Path file = folder.resolve("debug.txt");
        Files.writeString(file, "from the last start");
        FLogger.load(folder.resolve("logger.yml").toFile(), file.toFile());
        FLogger.ECONOMY.detail("Produced 5 of WOOD");
        FLogger.REGION.log("Caching chunk");
        String written = Files.readString(file);
        assertTrue(written.contains("[ECONOMY] Produced 5 of WOOD"), written);
        assertFalse(written.contains("Caching"), written);
        assertEquals("from the last start", Files.readString(folder.resolve("debug-previous.txt")));
    }
}

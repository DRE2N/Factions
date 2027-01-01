package de.erethon.factions.atmosphere;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

class AtmospherePackTest {

    private static final String SOUNDS = """
            {"atmosphere.loop.mire": {"sounds": [{"name": "factions:a", "volume": 0.1, "stream": true}]},
             "other": {"sounds": [{"name": "factions:b", "volume": 0.1}]}}""";

    @TempDir
    Path folder;

    @Test
    void onlyTheAtmosphereGetsTheVolume() throws IOException {
        assertTrue(AtmospherePack.write(folder, SOUNDS, 1.5));
        JsonObject events = read();
        assertEquals(0.15, volume(events, "atmosphere.loop.mire"), 1e-6);
        assertEquals(0.1, volume(events, "other"), 1e-6);
        assertTrue(sound(events, "atmosphere.loop.mire").get("stream").getAsBoolean());
    }

    @Test
    void thePackOnlyChangesWithTheVolume() throws IOException {
        assertTrue(AtmospherePack.write(folder, SOUNDS, 1.5));
        assertFalse(AtmospherePack.write(folder, SOUNDS, 1.5));
        assertTrue(AtmospherePack.write(folder, SOUNDS, 2));
        try (var files = Files.list(folder)) {
            assertEquals(1, files.count());
        }
    }

    @Test
    void itReplacesTheSoundsOfTheOtherFragment() {
        assertTrue(AtmospherePack.FILE_NAME.compareTo("factions-dead-lands-fragment.zip") > 0);
        assertTrue(Files.isRegularFile(Path.of("src/main/pack").resolve(AtmospherePack.SOUNDS)));
    }

    /** From 1 on a louder sound is only heard from further away. */
    @Test
    void theRealSoundsHaveRoomForTheVolume() throws IOException {
        JsonObject events = JsonParser.parseString(AtmospherePack.scale(
                Files.readString(Path.of("src/main/pack").resolve(AtmospherePack.SOUNDS)), 1.5)).getAsJsonObject();
        for (Mood mood : Mood.values()) {
            assertTrue(volume(events, "atmosphere.loop." + mood.name().toLowerCase()) < 1, mood.name());
        }
        for (Voice voice : Voice.values()) {
            for (int i = 1; i <= voice.getRecordings(); i++) {
                assertTrue(volume(events, voice.getSound(i).value()) * Voice.volume(-42, 48) < 1, voice.name());
            }
        }
    }

    private JsonObject read() throws IOException {
        try (ZipFile zip = new ZipFile(folder.resolve(AtmospherePack.FILE_NAME).toFile())) {
            return JsonParser.parseString(new String(zip.getInputStream(zip.getEntry(AtmospherePack.SOUNDS)).readAllBytes(),
                    StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static JsonObject sound(JsonObject events, String event) {
        return events.getAsJsonObject(event).getAsJsonArray("sounds").get(0).getAsJsonObject();
    }

    private static double volume(JsonObject events, String event) {
        return sound(events, event).get("volume").getAsDouble();
    }
}

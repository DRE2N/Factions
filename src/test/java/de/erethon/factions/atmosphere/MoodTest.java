package de.erethon.factions.atmosphere;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class MoodTest {

    private static final Path ASSETS = Path.of("src/main/pack/assets/factions");

    @Test
    void everyVoiceAndLoopHasItsRecordingsInThePack() throws IOException {
        JsonObject events = JsonParser.parseString(Files.readString(ASSETS.resolve("sounds.json"))).getAsJsonObject();
        for (Mood mood : Mood.values()) {
            assertRecorded(events, "atmosphere.loop." + mood.name().toLowerCase());
            for (boolean day : new boolean[]{true, false}) {
                for (double random = 0; random < 1; random += 0.02) {
                    assertRecorded(events, mood.pickVoice(day, random).sound().value());
                }
            }
        }
    }

    private static void assertRecorded(JsonObject events, String event) {
        assertTrue(events.has(event), event);
        events.getAsJsonObject(event).getAsJsonArray("sounds").forEach(sound -> {
            String name = sound.getAsJsonObject().get("name").getAsString().substring("factions:".length());
            assertTrue(Files.isRegularFile(ASSETS.resolve("sounds/" + name + ".ogg")), name);
        });
    }
}

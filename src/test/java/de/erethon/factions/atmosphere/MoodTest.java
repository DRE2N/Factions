package de.erethon.factions.atmosphere;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class MoodTest {

    private static final Path ASSETS = Path.of("src/main/pack/assets/factions");

    @Test
    void everyVoiceAndLoopHasItsRecordingsInThePack() throws IOException {
        JsonObject events = JsonParser.parseString(Files.readString(ASSETS.resolve("sounds.json"))).getAsJsonObject();
        for (Mood mood : Mood.values()) {
            recording(events, "atmosphere.loop." + mood.name().toLowerCase());
        }
        for (Voice voice : Voice.values()) {
            double longest = 0;
            for (int i = 1; i <= voice.getRecordings(); i++) {
                JsonObject recording = recording(events, voice.getSound(i).value());
                assertEquals(Voice.ATTENUATION_DISTANCE, recording.get("attenuation_distance").getAsInt());
                longest = Math.max(longest, seconds(file(recording)));
            }
            assertEquals(Math.ceil(longest), voice.getSeconds(), voice.name());
            assertFalse(events.has(voice.getSound(voice.getRecordings() + 1).value()), voice.name());
        }
    }

    @Test
    void onlyTheMoodsOfTheShaderHaveAnId() {
        assertEquals(1, Mood.EXALTED.getId());
        assertEquals(15, Mood.AUTUMN.getId());
        for (Mood mood : Mood.values()) {
            assertEquals(mood.ordinal() < 15 ? mood.ordinal() + 1 : 0, mood.getId());
        }
    }

    @Test
    void voicesFitTheTimeOfDayAndDoNotRepeat() {
        for (Mood mood : Mood.values()) {
            for (boolean day : new boolean[]{true, false}) {
                Voice last = null;
                for (double random = 0; random < 1; random += 0.02) {
                    Mood.Call call = mood.pickCall(day, last, random);
                    if (call == null) {
                        break;
                    }
                    assertTrue(call.time().includes(day));
                    Voice previous = last;
                    Mood.Call first = mood.pickCall(day, null, 0), other = mood.pickCall(day, null, 0.99);
                    assertTrue(call.voice() != previous || first == other, mood.name());
                    last = call.voice();
                }
            }
        }
        assertNull(Mood.WATERFALL.pickCall(true, null, 0));
        assertNull(Mood.COAST.pickCall(false, null, 0));
    }

    @Test
    void voicesAreAsLoudFromAnyDistance() {
        assertEquals(1, Voice.volume(-20, 0), 1e-9);
        // The client lets a sound fade evenly over its distance.
        assertEquals(0.1, Voice.volume(-40, 32) * (1 - 32 / 128.0), 1e-9);
        assertEquals(0.1, Voice.volume(-40, 48) * (1 - 48 / 128.0), 1e-9);
    }

    private static JsonObject recording(JsonObject events, String event) {
        assertTrue(events.has(event), event);
        JsonObject recording = events.getAsJsonObject(event).getAsJsonArray("sounds").get(0).getAsJsonObject();
        assertTrue(Files.isRegularFile(file(recording)), event);
        return recording;
    }

    private static Path file(JsonObject recording) {
        return ASSETS.resolve("sounds/" + recording.get("name").getAsString().substring("factions:".length()) + ".ogg");
    }

    /** The last page of an Ogg file counts all samples. The sample rate is in the first one. */
    private static double seconds(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        String text = new String(bytes, StandardCharsets.ISO_8859_1);
        return (double) data.getLong(text.lastIndexOf("OggS") + 6) / data.getInt(text.indexOf("vorbis") + 11);
    }
}

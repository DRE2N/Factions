package de.erethon.factions.atmosphere;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import de.erethon.factions.Factions;
import de.erethon.hecate.Hecate;
import org.bukkit.Bukkit;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.logging.Level;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The sounds.json of the resource pack with the volume from the config. Only the client knows how loud the loops are,
 * as it plays them by itself.
 */
public final class AtmospherePack {

    /** Hecate takes the last file in the order of the alphabet, so this comes after factions-dead-lands-fragment.zip. */
    static final String FILE_NAME = "factions-sound-volume.zip";
    static final String SOUNDS = "assets/factions/sounds.json";
    /** The same content has to give the same file, or else every start would make players download the pack again. */
    private static final LocalDateTime ENTRY_TIME = LocalDateTime.of(2000, 1, 1, 0, 0);

    private AtmospherePack() {
    }

    public static void install(@NotNull Factions plugin, double volume) {
        Path fragments = plugin.getDataFolder().toPath().resolveSibling("Hecate").resolve("pack-fragments");
        try (InputStream input = plugin.getResource("atmosphere-pack/" + SOUNDS)) {
            if (input == null) {
                throw new IOException("Missing bundled " + SOUNDS);
            }
            boolean changed = write(fragments, new String(input.readAllBytes(), StandardCharsets.UTF_8), volume);
            // If Hecate starts later, it finds the file by itself
            if (changed && Bukkit.getPluginManager().isPluginEnabled("Hecate") && Hecate.getInstance().getResourcePackServer() != null) {
                Hecate.getInstance().getResourcePackServer().fragmentsChanged();
            }
        } catch (IOException exception) {
            plugin.getLogger().log(Level.WARNING, "Could not set the volume of the atmosphere", exception);
        }
    }

    /** @return whether the pack is different from the one that was there */
    static boolean write(@NotNull Path folder, @NotNull String sounds, double volume) throws IOException {
        Files.createDirectories(folder);
        Path temporary = Files.createTempFile(folder, "sound-volume-", ".tmp");
        try {
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(temporary))) {
                ZipEntry entry = new ZipEntry(SOUNDS);
                entry.setTimeLocal(ENTRY_TIME);
                zip.putNextEntry(entry);
                zip.write(scale(sounds, volume).getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            Path destination = folder.resolve(FILE_NAME);
            if (Files.isRegularFile(destination) && Files.mismatch(temporary, destination) < 0) {
                return false;
            }
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static @NotNull String scale(@NotNull String sounds, double volume) {
        JsonObject events = JsonParser.parseString(sounds).getAsJsonObject();
        for (Map.Entry<String, JsonElement> event : events.entrySet()) {
            if (!event.getKey().startsWith("atmosphere.")) {
                continue;
            }
            for (JsonElement element : event.getValue().getAsJsonObject().getAsJsonArray("sounds")) {
                JsonObject sound = element.getAsJsonObject();
                sound.add("volume", new JsonPrimitive((float) (sound.get("volume").getAsDouble() * volume)));
            }
        }
        return events.toString();
    }
}

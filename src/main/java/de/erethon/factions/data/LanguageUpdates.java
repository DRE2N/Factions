package de.erethon.factions.data;

import de.erethon.factions.util.FLogger;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Brings changed texts of an update into the language files of the server. Bedrock only adds missing ones, so old texts
 * would stay forever. Texts that someone changed on the server stay as they are.
 */
public final class LanguageUpdates {

    private static final String[] FILES = {"english.yml", "german.yml"};

    private LanguageUpdates() {
    }

    /** Has to run before the language files are loaded. */
    public static void apply(@NotNull Plugin plugin) {
        for (String file : FILES) {
            File edited = new File(plugin.getDataFolder(), "languages/" + file);
            File last = new File(plugin.getDataFolder(), "language-defaults/" + file);
            try (InputStreamReader reader = new InputStreamReader(plugin.getResource("languages/" + file), StandardCharsets.UTF_8)) {
                YamlConfiguration shipped = YamlConfiguration.loadConfiguration(reader);
                if (edited.exists() && last.exists()) {
                    YamlConfiguration texts = YamlConfiguration.loadConfiguration(edited);
                    int updated = update(texts, YamlConfiguration.loadConfiguration(last), shipped);
                    if (updated > 0) {
                        texts.save(edited);
                        FLogger.INFO.log("Updated " + updated + " texts in " + file);
                    }
                }
                shipped.save(last);
            } catch (IOException e) {
                FLogger.ERROR.log("Could not update the texts in " + file + ": " + e.getMessage());
            }
        }
    }

    /** @return how many texts nobody had changed since the last version, but the new version did */
    static int update(YamlConfiguration texts, YamlConfiguration last, YamlConfiguration shipped) {
        int updated = 0;
        for (String key : shipped.getKeys(true)) {
            if (!shipped.isString(key) || !texts.isString(key)) continue;
            String before = last.getString(key), after = shipped.getString(key);
            if (after.equals(before) || !texts.getString(key).equals(before)) continue;
            texts.set(key, after);
            updated++;
        }
        return updated;
    }
}

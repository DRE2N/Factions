package de.erethon.factions.data;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LanguageUpdatesTest {

    @Test
    void keepsTextsThatSomeoneChanged() {
        YamlConfiguration last = texts("old", "old"), shipped = texts("new", "new"), server = texts("old", "ours");
        assertEquals(1, LanguageUpdates.update(server, last, shipped));
        assertEquals("new", server.getString("a.untouched"));
        assertEquals("ours", server.getString("a.edited"));
    }

    private static YamlConfiguration texts(String untouched, String edited) {
        YamlConfiguration config = new YamlConfiguration();
        config.set("a.untouched", untouched);
        config.set("a.edited", edited);
        return config;
    }
}

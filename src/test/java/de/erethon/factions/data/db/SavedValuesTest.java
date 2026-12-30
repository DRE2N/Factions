package de.erethon.factions.data.db;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class SavedValuesTest {

    private static YamlConfiguration region() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("name", "Harbour: \u00e4");
        config.set("chunks", List.of("1,2", "3,4"));
        config.set("alliances.1", 0.5);
        config.set("alliances.2", 7);
        config.set("structures", Map.of("0", Map.of("type", "gate", "hp", 20)));
        config.set("empty", List.of());
        return config;
    }

    @Test
    void writesTheSameText() {
        assertEquals(region().saveToString(), SavedValues.of(region()).toText());
    }

    @Test
    void noticesEveryChange() {
        YamlConfiguration config = region();
        SavedValues before = SavedValues.of(config);
        config.set("alliances", null);
        config.set("alliances.1", 0.5);
        config.set("alliances.2", 7);
        config.set("chunks", List.of("1,2", "3,4"));
        assertEquals(before, SavedValues.of(config));
        config.set("alliances.2", 8);
        assertNotEquals(before, SavedValues.of(config));
        config.set("alliances.2", null);
        assertNotEquals(before, SavedValues.of(config));
        // The older values are still the old ones.
        assertEquals(region().saveToString(), before.toText());
    }
}

package de.erethon.factions.data.db;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;

import java.util.Map;

/**
 * The values of a configuration at one moment, by their full paths. They can be compared with later ones and turned into text on another thread,
 * both of which is a lot cheaper for the main thread than writing the text there. The values themselves must not change any more.
 */
record SavedValues(@NotNull Map<String, Object> values) {

    static @NotNull SavedValues of(@NotNull ConfigurationSection config) {
        Map<String, Object> values = config.getValues(true);
        values.values().removeIf(ConfigurationSection.class::isInstance);
        return new SavedValues(values);
    }

    @NotNull String toText() {
        YamlConfiguration config = new YamlConfiguration();
        values.forEach(config::set);
        return config.saveToString();
    }
}

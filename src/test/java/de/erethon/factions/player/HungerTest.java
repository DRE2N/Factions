package de.erethon.factions.player;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HungerTest {

    @Test
    void lowerEverywhereAndOffInWarZones() {
        YamlConfiguration file = YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(getClass().getClassLoader().getResourceAsStream("defaults/hunger.yml")), StandardCharsets.UTF_8));
        assertEquals(List.of(), Hunger.Settings.validate(file));
        Hunger.Settings settings = Hunger.Settings.load(file);
        assertEquals(0.25, settings.rate(false), 1e-9);
        assertEquals(0, settings.rate(true), 1e-9);
        file.set("offInWarZones", false);
        assertEquals(0.25, Hunger.Settings.load(file).rate(true), 1e-9);
        file.set("rate", 5);
        assertEquals(1, Hunger.Settings.validate(file).size());
    }
}

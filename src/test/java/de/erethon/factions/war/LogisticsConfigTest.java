package de.erethon.factions.war;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogisticsConfigTest {

    private static YamlConfiguration defaultFile() {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(LogisticsConfigTest.class.getClassLoader().getResourceAsStream("defaults/logistics.yml")),
                StandardCharsets.UTF_8));
    }

    @Test
    void defaultFileIsValidAndMatchesBuiltInDefaults() {
        YamlConfiguration file = defaultFile();
        assertEquals(List.of(), LogisticsConfig.validate(file));
        LogisticsConfig loaded = LogisticsConfig.load(file);
        LogisticsConfig defaults = LogisticsConfig.defaults();
        assertEquals(defaults.getDispatchIntervalMinutes(), loaded.getDispatchIntervalMinutes());
        assertEquals(defaults.getMinCargoPerCaravan(), loaded.getMinCargoPerCaravan());
        assertEquals(defaults.getMaxCargoPerCaravan(), loaded.getMaxCargoPerCaravan());
        assertEquals(defaults.getCaravanBlocksPerMinute(), loaded.getCaravanBlocksPerMinute());
        assertEquals(defaults.getCaravanHealth(), loaded.getCaravanHealth());
        assertEquals(defaults.getStrongerCaravansHealthBonus(), loaded.getStrongerCaravansHealthBonus());
        assertEquals(defaults.getRaidLootShare(), loaded.getRaidLootShare());
        assertEquals(defaults.getRaidWarScore(), loaded.getRaidWarScore());
        assertEquals(defaults.getEscortRadius(), loaded.getEscortRadius());
        assertEquals(defaults.getEscortWarScore(), loaded.getEscortWarScore());
        assertEquals(defaults.getShareOptions(), loaded.getShareOptions());
        assertEquals(defaults.getWarChestCapacity(), loaded.getWarChestCapacity());
        assertEquals(defaults.getWarChestDailyPlayerCap(), loaded.getWarChestDailyPlayerCap());
        assertEquals(defaults.getWarChestDisbandedTownShare(), loaded.getWarChestDisbandedTownShare());
    }

    @Test
    void rejectsOutOfRangeAndBrokenValues() {
        YamlConfiguration file = defaultFile();
        file.set("caravan.health", 500000);
        file.set("raid.lootShare", 1.5);
        file.set("muster.minCargoPerCaravan", 500);
        file.set("muster.shareOptions", List.of(10, 10, 200, 0, 25));
        file.set("escort.radius", null);
        file.set("warChest.disbandedTownShare", 2);
        List<String> errors = LogisticsConfig.validate(file);
        assertTrue(errors.stream().anyMatch(e -> e.startsWith("caravan.health")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.startsWith("raid.lootShare")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.startsWith("warChest.disbandedTownShare")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.contains("must not be larger")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.contains("1 to 4")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.contains("listed twice")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.contains("'200'")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.contains("escort.radius")), errors.toString());
    }

    @Test
    void filesWithoutACaravanSpeedStayValid() {
        YamlConfiguration file = defaultFile();
        file.set("caravan.blocksPerMinute", null);
        assertEquals(List.of(), LogisticsConfig.validate(file));
        assertEquals(LogisticsConfig.defaults().getCaravanBlocksPerMinute(), LogisticsConfig.load(file).getCaravanBlocksPerMinute());
        file.set("caravan.blocksPerMinute", 0);
        assertEquals(1, LogisticsConfig.validate(file).size());
    }

    @Test
    void loadClampsCaravanHealthToMinecraftCap() {
        YamlConfiguration file = defaultFile();
        file.set("caravan.health", 1000000);
        assertEquals(100000, LogisticsConfig.load(file).getCaravanHealth());
    }
}

package de.erethon.factions.home;

import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HomeConfigTest {

    private static YamlConfiguration defaults() {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                HomeConfigTest.class.getResourceAsStream("/defaults/home.yml"), StandardCharsets.UTF_8));
    }

    @Test
    void defaultsAreValid() {
        YamlConfiguration config = defaults();
        assertEquals(List.of(), HomeConfig.validate(config, material -> true));
        HomeConfig home = HomeConfig.load(config);
        assertEquals(Set.of("miner", "coachman", "joiner"), home.residents().keySet());
        assertEquals("Bergmann", home.residents().get("miner").trade().get(Locale.GERMANY));
        assertTrue(home.residents().get("miner").perk().helps("goldsmith"));
        assertFalse(home.residents().get("miner").perk().helps("cook"));
    }

    @Test
    void colourVariantsAreOneKind() {
        HomeConfig home = HomeConfig.load(defaults());
        assertEquals(List.of("bed", "carpet"), home.furnishingsAmong(Set.of(Material.RED_BED, Material.BLUE_BED, Material.WHITE_CARPET, Material.STONE))
                .stream().map(HomeConfig.Furnishing::id).toList());
        assertTrue(HomeConfig.materials("*_bed").contains(Material.PINK_BED));
        assertEquals(Set.of(Material.BARREL), HomeConfig.materials("minecraft:barrel"));
        assertEquals(Set.of(), HomeConfig.materials("no_such_block"));
    }

    @Test
    void varietyLengthensRestUpToTheLimit() {
        HomeConfig.Rested rested = HomeConfig.load(defaults()).rested();
        assertEquals(30, rested.minutes(0));
        assertEquals(45, rested.minutes(5));
        assertEquals(60, rested.minutes(12));
        assertEquals(10, rested.companyMinutes(2));
        assertEquals(20, rested.companyMinutes(9));
    }

    @Test
    void onlyNewRestTimeAddsExperience() {
        HomeConfig.Rested rested = HomeConfig.load(defaults()).rested();
        long minute = 60_000;
        assertEquals(300, rested.refill(0, 0, 30 * minute));
        assertEquals(10, rested.refill(0, 29 * minute, 30 * minute));
        assertEquals(0, rested.refill(0, 30 * minute, 30 * minute));
        assertEquals(300, rested.refill(250, 0, 30 * minute));
        assertEquals(500, rested.refill(500, 0, 30 * minute));
    }

    @Test
    void settingsFromBeforeStillWork() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("rested.baseMinutes", 30);
        config.set("rested.professionXp", 0.1);
        assertEquals(List.of(), HomeConfig.validate(config, material -> true));
        assertEquals(HomeConfig.load(defaults()).rested(), HomeConfig.load(config).rested());
        assertEquals(HomeConfig.load(defaults()).hearth(), HomeConfig.load(config).hearth());
    }

    @Test
    void mistakesAreReported() {
        YamlConfiguration config = defaults();
        config.set("rested.maxMinutes", 10);
        config.set("rested.recovery", "fast");
        config.set("rested.digSpeed", 3);
        config.set("rested.noHunger", "never");
        config.set("furnishings.bed.blocks", List.of("*_bedd"));
        config.set("residents.miner.skin", "http://example.com/skin.png");
        config.set("residents.coachman.perk", null);
        config.set("residents.joiner.gift.item", "linen");
        assertEquals(8, HomeConfig.validate(config, material -> true).size(), () -> String.join("\n", HomeConfig.validate(config, material -> true)));
    }
}

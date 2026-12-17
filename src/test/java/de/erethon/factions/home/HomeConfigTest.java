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
        HomeConfig.Rested rested = new HomeConfig.Rested(30, 60, 3, 1.5, 0.1);
        assertEquals(30, rested.minutes(0));
        assertEquals(45, rested.minutes(5));
        assertEquals(60, rested.minutes(12));
    }

    @Test
    void mistakesAreReported() {
        YamlConfiguration config = defaults();
        config.set("rested.maxMinutes", 10);
        config.set("rested.recovery", "fast");
        config.set("furnishings.bed.blocks", List.of("*_bedd"));
        config.set("residents.miner.skin", "http://example.com/skin.png");
        config.set("residents.coachman.perk", null);
        config.set("residents.joiner.gift.item", "linen");
        assertEquals(6, HomeConfig.validate(config, material -> true).size(), () -> String.join("\n", HomeConfig.validate(config, material -> true)));
    }
}

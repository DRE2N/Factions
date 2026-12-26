package de.erethon.factions.buildpalette;

import de.erethon.factions.economy.resource.Resource;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuildPaletteTest {

    // Material.isBlock() needs a running server registry, so these tests stay with checks that work without one.

    @Test
    void defaultPalettesResolve() {
        for (String id : List.of("stone", "wood", "brick", "glass")) {
            YamlConfiguration config = YamlConfiguration.loadConfiguration(new InputStreamReader(
                    getClass().getResourceAsStream("/defaults/palettes/" + id + ".yml"), StandardCharsets.UTF_8));
            assertNotNull(Resource.getById(config.getString("resource")), id + ": resource");
            assertNotNull(Material.matchMaterial(config.getString("icon")), id + ": icon");
            List<String> blocks = config.getStringList("blocks");
            assertTrue(!blocks.isEmpty() && blocks.size() <= 45, id + ": block count");
            for (String block : blocks) {
                assertNotNull(Material.matchMaterial(block), id + ": " + block);
            }
            assertTrue(config.getInt("stackSize") >= 1 && config.getInt("stackSize") <= 64, id + ": stackSize");
            assertTrue(config.getInt("unitsPerStack") >= 1, id + ": unitsPerStack");
        }
    }

    @Test
    void reportsBadDefinitions() throws InvalidConfigurationException {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString("""
                resource: unobtainium
                stackSize: 65
                heronesPerStack: -1
                unitsPerStack: lots
                blocks: [NOT_A_BLOCK]
                """);
        List<String> errors = BuildPalette.validate(config);
        assertTrue(errors.contains("unknown resource 'unobtainium'"), errors.toString());
        assertTrue(errors.contains("unknown block 'NOT_A_BLOCK'"), errors.toString());
        assertTrue(errors.contains("stackSize must be between 1 and 64"), errors.toString());
        assertTrue(errors.contains("heronesPerStack must be between 0 and 1000000"), errors.toString());
        assertTrue(errors.contains("unitsPerStack must be a whole number"), errors.toString());
    }

    @Test
    void requiresResourceAndBlocks() throws InvalidConfigurationException {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString("displayName: Empty\n");
        List<String> errors = BuildPalette.validate(config);
        assertTrue(errors.contains("resource is required"), errors.toString());
        assertTrue(errors.contains("blocks must list at least one block"), errors.toString());
    }

    @Test
    void checksPricesOfSingleBlocks() throws InvalidConfigurationException {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString("""
                resource: wood
                blocks: [OAK_LOG, OAK_PLANKS]
                blockPrices:
                  OAK_PLANKS: {unitsPerStack: 0, heronesPerStack: 4}
                  STONE: {unitsPerStack: 1}
                """);
        List<String> errors = new ArrayList<>();
        BuildPalette.validatePrices(config, config.getStringList("blocks"), errors);
        assertTrue(errors.contains("OAK_PLANKS: unitsPerStack must be between 1 and 10000"), errors.toString());
        assertTrue(errors.contains("blockPrices has 'STONE', which is not a block of this palette"), errors.toString());
    }

    @Test
    void blocksCanHaveTheirOwnPrice() {
        BuildPalette palette = new BuildPalette("wood", "Wood", Material.OAK_LOG, Resource.WOOD, 4, 64, 8, 15, null,
                List.of(Material.OAK_LOG, Material.OAK_PLANKS), Map.of(Material.OAK_PLANKS, new BuildPalette.Price(1, 4)));
        assertEquals(new BuildPalette.Price(4, 15), palette.price(Material.OAK_LOG));
        assertEquals(new BuildPalette.Price(1, 4), palette.price(Material.OAK_PLANKS));
    }
}

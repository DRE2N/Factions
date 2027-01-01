package de.erethon.factions.buildpalette;

import de.erethon.factions.buildpalette.BlockConversion.Step;
import de.erethon.factions.economy.EconomyRules;
import de.erethon.factions.economy.resource.Resource;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockConversionTest {

    private static YamlConfiguration file(String name) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(BlockConversionTest.class.getResourceAsStream("/defaults/" + name + ".yml"), StandardCharsets.UTF_8));
    }

    /** Checking whether something is a block needs a running server, so this reads the file on its own. */
    private static BuildPalette palette(String id) {
        YamlConfiguration config = file("palettes/" + id);
        List<Material> blocks = config.getStringList("blocks").stream().map(Material::matchMaterial).toList();
        Map<Material, BuildPalette.Price> prices = new HashMap<>();
        ConfigurationSection own = config.getConfigurationSection("blockPrices");
        if (own != null) own.getKeys(false).forEach(block -> prices.put(Material.matchMaterial(block), new BuildPalette.Price(own.getInt(block + ".unitsPerStack", config.getInt("unitsPerStack")), 0)));
        return new BuildPalette(id, id, blocks.getFirst(), Resource.getById(config.getString("resource")), config.getInt("unitsPerStack"), config.getInt("stackSize"), 0, 0, null, blocks, prices);
    }

    private static Step step(Material result, int amount, Material... ingredients) {
        return new Step(java.util.Arrays.stream(ingredients).map(Set::of).toList(), result, amount);
    }

    /** Blocks out of the depot, handed in again as they are or after crafting, never give a town more goods than they cost. */
    @Test
    void depotNeverGainsGoods() {
        List<BuildPalette> palettes = new ArrayList<>();
        for (String id : List.of("stone", "wood", "brick", "glass")) palettes.add(palette(id));
        Map<Material, Double> cheapest = BlockConversion.cheapest(palettes, List.of(step(Material.COBBLESTONE, 1, Material.STONE)));
        ConfigurationSection deliveries = file("economy").getConfigurationSection("deliveries");
        for (String key : deliveries.getKeys(false)) {
            Material item = EconomyRules.Delivery.vanilla(deliveries.getString(key + ".item"));
            int items = deliveries.getInt(key + ".itemsPerUnit");
            assertTrue(items >= BlockConversion.leastItemsPerUnit(item, cheapest), key + " needs " + BlockConversion.leastItemsPerUnit(item, cheapest) + " items");
        }
    }

    @Test
    void followsChainsOfRecipes() {
        BuildPalette palette = new BuildPalette("stone", "Stone", Material.STONE, Resource.STONE, 4, 64, 8, 15, null, List.of(Material.STONE), Map.of());
        Map<Material, Double> cheapest = BlockConversion.cheapest(List.of(palette), List.of(
                step(Material.STONE_BRICK_SLAB, 2, Material.STONE_BRICKS), step(Material.STONE_BRICKS, 4, Material.STONE, Material.STONE, Material.STONE, Material.STONE)));
        assertEquals(1 / 32.0, cheapest.get(Material.STONE_BRICK_SLAB), 1e-9);
        assertEquals(32, BlockConversion.leastItemsPerUnit(Material.STONE_BRICK_SLAB, cheapest));
        assertEquals(1, BlockConversion.leastItemsPerUnit(Material.WHEAT, cheapest));
    }
}

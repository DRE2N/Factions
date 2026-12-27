package de.erethon.factions.building.effects;

import de.erethon.factions.building.BuildingEffectData;
import de.erethon.factions.economy.resource.Resource;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BlockDependentResourceProductionTest {

    @Test
    void farmMakesWhatItsFieldsGive() throws Exception {
        assertEquals(33, farm(Map.of(Material.CARROTS, 60, Material.POTATOES, 40)), 1e-6);
        assertEquals(0, farm(Map.of(Material.WHEAT, 100)), 1e-6);
    }

    @Test
    void countsEachBlockUpToTheMaximum() throws Exception {
        assertEquals(66, farm(Map.of(Material.CARROTS, 500)), 1e-6);
        assertEquals(132, farm(Map.of(Material.CARROTS, 500, Material.POTATOES, 500)), 1e-6);
    }

    private static double farm(Map<Material, Integer> blocks) throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString("""
                production: {vegetables: 1}
                blockModifiers: {carrots: 0.33, potatoes: 0.33, beetroots: 0.33}
                """);
        BuildingEffectData data = new BuildingEffectData(config, "BlockDependentResourceProduction");
        return BlockDependentResourceProduction.amounts(data, material -> blocks.getOrDefault(material, 0)).get(Resource.VEGETABLES);
    }
}

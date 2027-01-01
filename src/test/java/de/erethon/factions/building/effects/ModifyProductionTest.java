package de.erethon.factions.building.effects;

import de.erethon.factions.building.BuildingEffectData;
import de.erethon.factions.economy.resource.Resource;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ModifyProductionTest {

    @Test
    void halfTheGrainMakesTheMillTwoToOne() {
        assertEquals(220, ModifyProduction.scaled(440, 0.5));
        assertEquals(384, ModifyProduction.scaled(120, 3.2));
    }

    @Test
    void smallAmountsOnlyDisappearIfNothingIsLeft() {
        assertEquals(1, ModifyProduction.scaled(1, 0.1));
        assertEquals(0, ModifyProduction.scaled(1, 0));
        assertEquals(0, ModifyProduction.scaled(0, 5));
    }

    @Test
    void withoutOthersNothingChanges() {
        assertEquals(1, ModifyProduction.factor(List.of(), "mill", Resource.GRAIN, false));
    }

    @Test
    void readsSharesAndBuildings() throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString("""
                buildings: [Mill, bakery]
                consumption: {grain: -0.5, nothing: 3}
                """);
        BuildingEffectData data = new BuildingEffectData(config, "ModifyProduction");
        assertEquals(Set.of("mill", "bakery"), ModifyProduction.buildings(data));
        assertEquals(Map.of(Resource.GRAIN, -0.5), ModifyProduction.shares(data, "consumption"));
        assertEquals(Map.of(), ModifyProduction.shares(data, "production"));
    }
}

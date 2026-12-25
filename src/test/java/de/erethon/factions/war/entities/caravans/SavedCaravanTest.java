package de.erethon.factions.war.entities.caravans;

import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.region.RoadMap;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SavedCaravanTest {

    private static YamlConfiguration yaml(String text) throws InvalidConfigurationException {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(text);
        return config;
    }

    @Test
    void keepsItsWay() throws InvalidConfigurationException {
        SavedCaravan caravan = new SavedCaravan(27, 38, List.of(new RoadMap.Point(-5, 10, true), new RoadMap.Point(11, 10)), 1, 12,
                Map.of(Resource.WEAPONS, 30), 4);
        YamlConfiguration config = new YamlConfiguration();
        caravan.write(config.createSection("active.0"));
        assertEquals(List.of(caravan), SavedCaravan.readAll(yaml(config.saveToString())));
    }

    @Test
    void readsCaravansFromManualRoutes() throws InvalidConfigurationException {
        List<SavedCaravan> caravans = SavedCaravan.readAll(yaml("""
                active:
                  '0':
                    startRegion: 27
                    endRegion: 38
                    startStructure: ResourceStructure_0
                    endStructure: WarCastleStructure_0
                    currentNodeIndex: 14
                    supplies: 5
                    senderFaction: 3
                    cargo:
                      %s: 7
                      not_a_resource: 2
                """.formatted(Resource.WEAPONS.getId())));
        assertEquals(List.of(new SavedCaravan(27, 38, List.of(), 0, 5, Map.of(Resource.WEAPONS, 7), 3)), caravans);
    }

    @Test
    void survivesBrokenData() throws InvalidConfigurationException {
        assertTrue(SavedCaravan.readAll(yaml("active: {}")).isEmpty());
        assertTrue(SavedCaravan.readAll(yaml("routes: {}")).isEmpty());
        SavedCaravan caravan = SavedCaravan.readAll(yaml("active: {'0': {nodes: '1,2;x', currentNodeIndex: 9}}")).getFirst();
        assertTrue(caravan.nodes().isEmpty());
        caravan = SavedCaravan.readAll(yaml("active: {'0': {nodes: '1,2;3,4', currentNodeIndex: 9}}")).getFirst();
        assertEquals(1, caravan.currentNodeIndex());
    }
}

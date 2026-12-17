package de.erethon.factions.war.logistics;

import de.erethon.factions.economy.resource.Resource;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WarChestTest {

    @Test
    void roundTripsThroughAllianceState() {
        YamlConfiguration stored = new YamlConfiguration();
        stored.set("warChest.supplies", 120);
        stored.set("warChest.destination", 42);
        stored.set("warChest.goods." + Resource.WEAPONS.getId(), 30);
        stored.set("warChest.goods.not_a_resource", 5);
        stored.set("warChest.goods." + Resource.STONE.getId(), 0);

        WarChest chest = new WarChest();
        chest.load(stored.getConfigurationSection("warChest"));
        assertEquals(120, chest.get(null));
        assertEquals(30, chest.get(Resource.WEAPONS));
        assertEquals(Map.of(Resource.WEAPONS, 30), chest.getGoods());
        assertEquals(42, chest.getDestinationRegionId());

        YamlConfiguration saved = new YamlConfiguration();
        saved.set("warChest", chest.serialize());
        WarChest reloaded = new WarChest();
        reloaded.load(YamlConfiguration.loadConfiguration(new StringReader(saved.saveToString())).getConfigurationSection("warChest"));
        assertEquals(chest.getGoods(), reloaded.getGoods());
        assertEquals(120, reloaded.get(null));
        assertEquals(42, reloaded.getDestinationRegionId());
    }

    @Test
    void removeNeverGoesBelowZero() {
        WarChest chest = new WarChest();
        assertTrue(chest.isEmpty());
        assertEquals(0, chest.remove(Resource.WEAPONS, 10));
        assertEquals(0, chest.remove(null, 10));
        chest.load(null);
        assertEquals(-1, chest.getDestinationRegionId());
    }
}

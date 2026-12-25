package de.erethon.factions.war;

import de.erethon.factions.economy.resource.Resource;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WarUpgradeConfigTest {

    private static YamlConfiguration defaultFile() {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(WarUpgradeConfigTest.class.getClassLoader().getResourceAsStream("defaults/upgrades.yml")),
                StandardCharsets.UTF_8));
    }

    @Test
    void defaultFileIsValidAndMatchesBuiltInDefaults() {
        YamlConfiguration file = defaultFile();
        assertEquals(List.of(), WarUpgradeConfig.validate(file));
        WarUpgradeConfig loaded = WarUpgradeConfig.load(file);
        WarUpgradeConfig defaults = WarUpgradeConfig.defaults();
        for (WarObjectiveTier tier : WarObjectiveTier.values()) {
            assertEquals(defaults.getDepotCapacity(tier), loaded.getDepotCapacity(tier), tier.name());
        }
        for (WarObjectiveUpgrade upgrade : WarObjectiveUpgrade.values()) {
            assertEquals(defaults.getMaxLevel(upgrade), loaded.getMaxLevel(upgrade), upgrade.name());
            for (int level = 1; level <= loaded.getMaxLevel(upgrade); level++) {
                assertEquals(defaults.getCost(upgrade, level), loaded.getCost(upgrade, level), upgrade.name() + " level " + level);
            }
        }
        assertEquals(defaults.getSupplyRations(), loaded.getSupplyRations());
    }

    @Test
    void readsMixedCosts() {
        WarUpgradeConfig config = WarUpgradeConfig.load(defaultFile());
        WarUpgradeConfig.UpgradeCost guards = config.getCost(WarObjectiveUpgrade.OBJECTIVE_GUARDS, 1);
        assertEquals(100, guards.herone());
        assertEquals(40, guards.materiel().get(Resource.WEAPONS));
        assertEquals(20, guards.materiel().get(Resource.ARMOR));
        assertEquals(1, config.getMaxLevel(WarObjectiveUpgrade.WAYPOINT));
        assertNull(config.getCost(WarObjectiveUpgrade.WAYPOINT, 2));
        assertEquals("150 bricks, 80 supplies, 500 herone", config.getCost(WarObjectiveUpgrade.WAYPOINT, 1).describe());
    }

    @Test
    void discountRoundsUp() {
        WarUpgradeConfig.UpgradeCost cost = new WarUpgradeConfig.UpgradeCost(100, 7, java.util.Map.of(Resource.STONE, 201));
        WarUpgradeConfig.UpgradeCost discounted = cost.scaled(0.85);
        assertEquals(85, discounted.herone());
        assertEquals(6, discounted.supplies());
        assertEquals(171, discounted.materiel().get(Resource.STONE));
    }

    @Test
    void reportsBadDefinitions() throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString("""
                depotCapacity:
                  CAMP: 100
                  FORT: 5
                supplyRations: [bread, mud]
                upgrades:
                  REPAIR_RATE:
                    levels:
                      1: { stone: 50, pebbles: 3, herone: -1 }
                      3: { stone: 60 }
                  OBJECTIVE_GUARDS:
                    levels:
                      1: { weapons: 500 }
                  DRAGONS:
                    levels:
                      1: { herone: 1 }
                """);
        List<String> errors = WarUpgradeConfig.validate(config);
        assertHas(errors, "unknown objective tier 'FORT'");
        assertHas(errors, "missing tier 'CAPITAL'");
        assertHas(errors, "supplyRations: unknown resource 'mud'");
        assertHas(errors, "unknown cost 'pebbles'");
        assertHas(errors, "'herone' must be a whole number");
        assertHas(errors, "without gaps (expected 2)");
        assertHas(errors, "could never be bought");
        assertHas(errors, "unknown upgrade 'DRAGONS'");
        assertHas(errors, "missing upgrade 'WAYPOINT'");

        // Loading stays lenient: valid parts are used, missing ones fall back to the defaults.
        WarUpgradeConfig loaded = WarUpgradeConfig.load(config);
        assertEquals(100, loaded.getDepotCapacity(WarObjectiveTier.CAMP));
        assertEquals(1200, loaded.getDepotCapacity(WarObjectiveTier.CAPITAL));
        assertEquals(1, loaded.getMaxLevel(WarObjectiveUpgrade.REPAIR_RATE));
        assertEquals(List.of(Resource.BREAD), loaded.getSupplyRations());
        assertEquals(1, loaded.getMaxLevel(WarObjectiveUpgrade.WAYPOINT));
    }

    private static void assertHas(List<String> errors, String fragment) {
        assertTrue(errors.stream().anyMatch(error -> error.contains(fragment)), "Expected an error containing '" + fragment + "' in " + errors);
    }
}

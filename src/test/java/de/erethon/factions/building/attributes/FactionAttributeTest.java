package de.erethon.factions.building.attributes;

import org.bukkit.attribute.AttributeModifier.Operation;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FactionAttributeTest {

    private final FactionAttribute housing = new FactionStatAttribute(10);

    private static FactionAttributeModifier house(UUID site, double amount) {
        return FactionAttributeModifier.ofSite(site, "housing:PEASANT", amount, Operation.ADD_NUMBER);
    }

    @Test
    void everyBuildingCounts() {
        housing.addModifier(house(UUID.randomUUID(), 2));
        housing.addModifier(house(UUID.randomUUID(), 18));
        housing.addModifier(house(UUID.randomUUID(), 18));
        assertEquals(48, housing.getValue());
    }

    @Test
    void removingAnUnrelatedModifierKeepsTheOthers() {
        FactionAttributeModifier house = house(UUID.randomUUID(), 18);
        housing.addModifier(house);
        housing.removeModifier(new FactionAttributeModifier(5, Operation.ADD_NUMBER));
        assertEquals(28, housing.getValue());
        housing.removeModifier(house);
        assertEquals(10, housing.getValue());
    }

    @Test
    void loadingABuildingAgainDoesNotStack() {
        UUID site = UUID.randomUUID();
        housing.addModifier(house(site, 18));
        housing.addModifier(house(site, 20));
        assertEquals(30, housing.getValue());
    }

    @Test
    void theDefaultCountsOnce() {
        assertEquals(1.0, FactionAttribute.combine(1.0, 1.0, 1.0)); // No bonus anywhere
        assertEquals(0.75, FactionAttribute.combine(1.0, 0.75, 1.0)); // Faction bonus only
        assertEquals(28, FactionAttribute.combine(0, 28, 0));
    }

    @Test
    void numbersAreAddedBeforeMultiplying() {
        housing.addModifier(new FactionAttributeModifier(2, Operation.ADD_SCALAR));
        housing.addModifier(house(UUID.randomUUID(), 5));
        assertEquals(30, housing.getValue());
    }
}

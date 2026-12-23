package de.erethon.factions.economy.resource;

import de.erethon.factions.economy.population.PopulationLevel;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResourceTest {

    @Test
    void retiredResourcesAreHiddenButStillReadable() {
        assertFalse(Resource.active().contains(Resource.SPICES));
        assertEquals(Resource.SPICES, Resource.getById("spices"));
        assertEquals(26, Resource.active().size());
    }

    @Test
    void everythingThePopulationNeedsIsActive() {
        for (PopulationLevel level : PopulationLevel.values()) {
            for (Resource resource : level.getResources()) {
                assertFalse(resource.isRetired(), level + " needs " + resource);
            }
        }
        assertTrue(Resource.active().containsAll(List.of(Resource.BARRELS, Resource.COPPER, Resource.WAX)));
    }
}

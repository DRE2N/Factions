package de.erethon.factions.building.effects;

import de.erethon.factions.economy.resource.Resource;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ResourceConsumptionTest {

    private static final Map<Resource, Integer> MILL = Map.of(Resource.GRAIN, 440);

    @Test
    void usesWhatIsThere() {
        for (int stock = 0; stock <= 440; stock++) {
            int grain = stock;
            double share = ResourceConsumption.share(MILL, resource -> grain, false);
            assertEquals(grain, ResourceConsumption.amount(440, share));
            assertEquals(grain / 4, (int) Math.floor(110 * share + 1e-6));
        }
        assertEquals(1, ResourceConsumption.share(MILL, resource -> 9000, false));
    }

    @Test
    void stopsWithoutEverythingIfItNeedsAll() {
        assertEquals(0, ResourceConsumption.share(MILL, resource -> 439, true));
        assertEquals(1, ResourceConsumption.share(MILL, resource -> 440, true));
    }

    @Test
    void scarcestInputDecides() {
        Map<Resource, Integer> needed = Map.of(Resource.WOOD, 100, Resource.IRON, 50);
        double share = ResourceConsumption.share(needed, resource -> resource == Resource.IRON ? 10 : 100, false);
        assertEquals(20, ResourceConsumption.amount(100, share));
        assertEquals(10, ResourceConsumption.amount(50, share));
    }
}

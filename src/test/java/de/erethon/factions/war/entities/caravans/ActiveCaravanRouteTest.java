package de.erethon.factions.war.entities.caravans;

import de.erethon.factions.region.RoadMap;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ActiveCaravanRouteTest {

    private final ActiveCaravanRoute caravan = new ActiveCaravanRoute(new CaravanRoute(null, null, List.of(new RoadMap.Point(0, 0),
            new RoadMap.Point(16, 0), new RoadMap.Point(32, 0), new RoadMap.Point(32, 10))), 5, Map.of(), -1);

    @Test
    void travelsByDistance() {
        caravan.travel(10, node -> false);
        assertEquals(0, caravan.currentNodeIndex());
        caravan.travel(10, node -> false);
        assertEquals(1, caravan.currentNodeIndex());
        caravan.travel(12, node -> false);
        assertEquals(2, caravan.currentNodeIndex());
        assertFalse(caravan.isAtEnd());
        caravan.travel(500, node -> false);
        assertTrue(caravan.isAtEnd());
    }

    @Test
    void isBetweenItsNodes() {
        caravan.travel(20, node -> false);
        assertEquals(new RoadMap.Point(20, 0), caravan.place());
        caravan.travel(500, node -> false);
        assertEquals(new RoadMap.Point(32, 10), caravan.place());
    }

    @Test
    void appearsWhereItLeftTheRoad() {
        ActiveCaravanRoute caravan = new ActiveCaravanRoute(new CaravanRoute(null, null, List.of(new RoadMap.Point(0, 0, true),
                new RoadMap.Point(16, 0, true), new RoadMap.Point(32, 0), new RoadMap.Point(48, 0))), 2, 5, Map.of(), -1);
        caravan.appear(node -> false);
        assertEquals(2, caravan.currentNodeIndex());
        caravan.appear(node -> true);
        assertEquals(1, caravan.currentNodeIndex());
    }

    @Test
    void doesNotSkipPlacesWithPlayers() {
        caravan.travel(500, node -> node.x() == 16);
        assertEquals(1, caravan.currentNodeIndex());
        // Moves on even if it could not appear there
        caravan.travel(16, node -> true);
        assertEquals(2, caravan.currentNodeIndex());
    }
}

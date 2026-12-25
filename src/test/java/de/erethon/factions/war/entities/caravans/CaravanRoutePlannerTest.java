package de.erethon.factions.war.entities.caravans;

import de.erethon.factions.region.RoadMap;
import de.erethon.factions.war.entities.caravans.CaravanRoutePlanner.Status;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CaravanRoutePlannerTest {

    private static final UUID WORLD = new UUID(0, 1);
    private static final RoadMap.Point TOWN = new RoadMap.Point(0, 0), FRONT = new RoadMap.Point(100, 0), OTHER = new RoadMap.Point(0, 500);

    private final List<CompletableFuture<List<RoadMap.Point>>> searches = new ArrayList<>();
    private final List<String> log = new ArrayList<>();
    private RoadMap roadMap = (world, from, to) -> {
        CompletableFuture<List<RoadMap.Point>> search = new CompletableFuture<>();
        searches.add(search);
        return search;
    };
    private long now;
    private final CaravanRoutePlanner planner = new CaravanRoutePlanner(() -> roadMap, Runnable::run, () -> now, log::add);

    private Status status(RoadMap.Point to) {
        return planner.find(WORLD, TOWN, to).status();
    }

    @Test
    void remembersAWay() {
        assertEquals(Status.SEARCHING, status(FRONT));
        assertEquals(Status.SEARCHING, status(FRONT));
        searches.getFirst().complete(List.of(TOWN, new RoadMap.Point(100, 100), FRONT));

        CaravanRoutePlanner.Way way = planner.find(WORLD, TOWN, FRONT);
        assertEquals(Status.FOUND, way.status());
        assertEquals(TOWN, way.nodes().getFirst());
        assertEquals(FRONT, way.nodes().getLast());
        assertTrue(way.nodes().contains(new RoadMap.Point(100, 100)));
        assertEquals(1, searches.size());
        assertTrue(log.isEmpty());
    }

    @Test
    void searchesOneAfterTheOther() {
        status(FRONT);
        status(OTHER);
        assertEquals(1, searches.size());
        searches.getFirst().complete(List.of());
        assertEquals(2, searches.size());
        assertEquals(Status.NONE, status(FRONT));
        assertEquals(Status.SEARCHING, status(OTHER));
    }

    @Test
    void keepsTheOldWayDuringANewSearchAndAfterAFailure() {
        status(FRONT);
        searches.getFirst().complete(List.of(TOWN, FRONT));
        now += TimeUnit.HOURS.toMillis(2);
        assertEquals(Status.FOUND, status(FRONT));
        assertEquals(2, searches.size());
        searches.get(1).completeExceptionally(new IllegalStateException());
        assertEquals(Status.FOUND, status(FRONT));
    }

    @Test
    void triesAgainWithoutARoadMap() {
        RoadMap working = roadMap;
        roadMap = null;
        assertEquals(Status.UNAVAILABLE, status(FRONT));
        assertEquals(Status.UNAVAILABLE, status(OTHER));
        assertEquals(1, log.size(), log.toString());

        roadMap = working;
        assertEquals(Status.UNAVAILABLE, status(FRONT));
        assertTrue(searches.isEmpty());
        now += TimeUnit.MINUTES.toMillis(1);
        status(FRONT);
        searches.getFirst().complete(List.of(TOWN, FRONT));
        assertEquals(Status.FOUND, status(FRONT));
        assertEquals(2, log.size(), log.toString());
    }

    @Test
    void survivesABrokenRoadMap() {
        roadMap = (world, from, to) -> {
            throw new IllegalStateException("broken");
        };
        assertEquals(Status.UNAVAILABLE, status(FRONT));
        roadMap = (world, from, to) -> CompletableFuture.failedFuture(new IllegalStateException("no terrain"));
        assertEquals(Status.UNAVAILABLE, status(OTHER));
    }

    @Test
    void nodesKnowWhetherTheyAreOnARoad() {
        List<RoadMap.Point> way = List.of(new RoadMap.Point(0, 0, true), new RoadMap.Point(16, 0, true), new RoadMap.Point(30, 0));
        assertEquals(way, CaravanRoutePlanner.nodes(way));
    }

    @Test
    void nodesAreCloseTogether() {
        List<RoadMap.Point> nodes = CaravanRoutePlanner.nodes(List.of(TOWN, TOWN, new RoadMap.Point(100, 37), new RoadMap.Point(103, -200)));
        assertEquals(new RoadMap.Point(103, -200), nodes.getLast());
        for (int i = 1; i < nodes.size(); i++) {
            double distance = Math.hypot(nodes.get(i).x() - nodes.get(i - 1).x(), nodes.get(i).z() - nodes.get(i - 1).z());
            assertTrue(distance > 0 && distance <= CaravanRoutePlanner.NODE_DISTANCE + 1, nodes.toString());
        }
    }
}

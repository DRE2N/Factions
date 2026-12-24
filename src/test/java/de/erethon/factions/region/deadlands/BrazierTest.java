package de.erethon.factions.region.deadlands;

import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BrazierTest {

    @Test
    void lightGrowsAndShrinks() {
        Brazier brazier = new Brazier(0, 64, 0, 26, 600);
        assertEquals(0, brazier.currentRadius(1000));
        brazier.ignite(1000);
        assertTrue(brazier.isBurning());
        assertEquals(0, brazier.currentRadius(1000), 0.01);
        assertEquals(26, brazier.currentRadius(1060), 0.01);
        brazier.douse(1100);
        assertFalse(brazier.isBurning());
        assertEquals(26, brazier.currentRadius(1100), 0.01);
        assertEquals(0, brazier.currentRadius(1170), 0.01);
    }

    @Test
    void goesOutOnceWhenDrained() {
        Brazier brazier = new Brazier(0, 64, 0, 26, 60);
        brazier.ignite(0);
        assertFalse(brazier.tick(20));
        brazier.drain(61_000);
        assertTrue(brazier.tick(40));
        assertFalse(brazier.tick(60));
        assertTrue(brazier.canKindle());
    }

    @Test
    void keepsBurningAfterARestart() {
        Brazier brazier = new Brazier(-5, 70, 12, 30, 300);
        brazier.ignite(0);
        Brazier loaded = Brazier.deserialize(brazier.serialize());
        assertEquals(Brazier.State.LIT, loaded.getState());
        assertEquals(30, loaded.currentRadius(0));
        assertEquals(brazier.serialize(), loaded.serialize());
    }

    @Test
    void onlyABurningBrazierLightsItsSurroundings() {
        Brazier brazier = new Brazier(0, 64, 0, 20, 600);
        Location near = new Location(null, 15, 64, 0);
        assertFalse(brazier.lights(near, 1000));
        brazier.ignite(1000);
        assertTrue(brazier.lights(near, 1100));
        assertFalse(brazier.lights(new Location(null, 25, 64, 0), 1100));
        brazier.douse(2000);
        assertFalse(brazier.lights(near, 2100));
    }
}

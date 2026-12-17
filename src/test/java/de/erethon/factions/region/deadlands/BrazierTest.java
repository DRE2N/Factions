package de.erethon.factions.region.deadlands;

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
}

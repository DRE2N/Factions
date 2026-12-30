package de.erethon.factions.building;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ContainerIndexTest {

    private static final UUID WORLD = new UUID(0, 1);

    private static ContainerIndex.Position at(int x, int z) {
        return new ContainerIndex.Position(WORLD, x, 64, z);
    }

    @Test
    void setAgainDoesNotAddUp() {
        ContainerIndex<Object> index = new ContainerIndex<>();
        Object site = new Object();
        for (int i = 0; i < 20; i++) {
            index.set(site, at(0, 1), at(0, -1));
        }
        assertEquals(2, index.size());
        assertSame(site, index.get(at(0, 1)));
        assertSame(site, index.get(at(0, -1)));
    }

    @Test
    void forgetsOldPositionsOfTheSameSiteOnly() {
        ContainerIndex<Object> index = new ContainerIndex<>();
        Object site = new Object(), neighbour = new Object();
        index.set(site, at(0, 1), null);
        index.set(neighbour, null, at(5, 5));
        index.set(site, at(0, 2), null);
        assertNull(index.get(at(0, 1)));
        assertSame(site, index.get(at(0, 2)));
        assertSame(neighbour, index.get(at(5, 5)));
    }

    @Test
    void tellsWorldsApart() {
        ContainerIndex<Object> index = new ContainerIndex<>();
        index.set(new Object(), at(0, 1));
        assertNull(index.get(new ContainerIndex.Position(new UUID(0, 2), 0, 64, 1)));
    }
}

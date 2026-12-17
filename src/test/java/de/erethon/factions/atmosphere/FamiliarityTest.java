package de.erethon.factions.atmosphere;

import org.junit.jupiter.api.Test;

import static de.erethon.factions.atmosphere.Familiarity.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class FamiliarityTest {

    @Test
    void settlesWhileStayingAndIsNewAgainAfterLeaving() {
        Familiarity familiarity = new Familiarity();
        familiarity.update(null, 1);
        assertEquals(ARRIVAL, familiarity.getStrength(Mood.GREENWOOD), 1e-9);
        familiarity.update(Mood.GREENWOOD, SETTLE_SECONDS / 2);
        assertEquals((ARRIVAL + SETTLED) / 2, familiarity.getStrength(Mood.GREENWOOD), 1e-9);
        familiarity.update(Mood.GREENWOOD, SETTLE_SECONDS * 3);
        assertEquals(SETTLED, familiarity.getStrength(Mood.GREENWOOD), 1e-9);
        familiarity.update(Mood.TAIGA, FORGET_SECONDS / 2);
        assertEquals(0.5, familiarity.get(Mood.GREENWOOD), 1e-9);
        familiarity.update(null, FORGET_SECONDS);
        assertEquals(ARRIVAL, familiarity.getStrength(Mood.GREENWOOD), 1e-9);
    }

    @Test
    void placeOfLoginIsFamiliar() {
        Familiarity familiarity = new Familiarity();
        familiarity.update(Mood.BIRCH, 0.25);
        assertEquals(SETTLED, familiarity.getStrength(Mood.BIRCH), 1e-9);
        familiarity.update(Mood.PINE, 0.25);
        assertEquals(ARRIVAL, familiarity.getStrength(Mood.PINE), 0.01);
    }
}

package de.erethon.factions.economy;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnrestDecayTest {

    @Test
    void unrestReachesZero() {
        double unrest = 30;
        int paydays = 0;
        while (unrest > 0 && paydays < 1000) {
            unrest = FEconomy.decayUnrest(unrest, 0.05);
            paydays++;
        }
        assertEquals(0, unrest);
        assertTrue(paydays > 50, "the cutoff must not end real unrest early");
    }

    @Test
    void leftoverCountsAsNone() {
        assertEquals(0, FEconomy.decayUnrest(0.003, 0.05));
        assertEquals(9.5, FEconomy.decayUnrest(10, 0.05), 1e-9);
    }
}

package de.erethon.factions.economy;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FAccountImplTest {

    @Test
    void amountsBelowHalfAUnitMoveNothing() {
        assertEquals(0, FAccountImpl.rounded(0));
        assertEquals(0, FAccountImpl.rounded(0.4));
        assertEquals(0, FAccountImpl.rounded(-0.4));
    }

    @Test
    void depositsAndWithdrawalsRoundTheSameWay() {
        for (double amount : new double[]{0.5, 1.5, 2.49, 100}) {
            assertEquals(FAccountImpl.rounded(amount), -FAccountImpl.rounded(-amount));
        }
    }
}

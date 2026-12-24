package de.erethon.factions.util;

import io.papermc.paper.math.Position;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PositionStringTest {

    @Test
    void readsWhatItWrites() {
        assertEquals("3967;14;-2365", FUtil.positionToString(Position.fine(3967.0, 14.5, -2365.0)));
        assertEquals(Position.block(3967, 14, -2365), FUtil.parsePosition("3967;14;-2365"));
    }

    @Test
    void readsPositionsSavedWithDecimals() {
        assertEquals(Position.block(3967, 14, -2365), FUtil.parsePosition("3967.0;14.5;-2365.0"));
        assertEquals(Position.block(-3, 14, 0), FUtil.parsePosition("-2.5;14.0;0.0"));
    }
}

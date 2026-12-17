package de.erethon.factions.atmosphere;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FrameDisplayTest {

    @Test
    void storesSlotInGlyphAndValueInColour() {
        List<Component> runs = FrameDisplay.glyphs(new int[]{0, 0xDEAD1A, 40, 0, 41, 0, 42, 0x010203}).children();
        assertEquals(3, runs.size());
        assertRun(runs.get(0), "\uE000", 0xDEAD1A);
        assertRun(runs.get(1), "\uE028\uE029", 0);
        assertRun(runs.get(2), "\uE02A", 0x010203);
    }

    private static void assertRun(Component run, String glyphs, int value) {
        assertEquals(glyphs, ((TextComponent) run).content());
        assertEquals(value, run.color().value());
    }
}

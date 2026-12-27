package de.erethon.factions.region.living;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;

/** How much a region has been taken over by enemies, in steps of a value from 0 to 100. */
public enum Threat {

    CALM(0, 0x7BC86C),
    UNEASY(25, 0xE8C547),
    THREATENED(50, 0xE8873A),
    OCCUPIED(75, 0xD2413A);

    public static final double MAXIMUM = 100;

    private final int from;
    private final TextColor color;

    Threat(int from, int color) {
        this.from = from;
        this.color = TextColor.color(color);
    }

    public static @NotNull Threat of(double value) {
        Threat found = CALM;
        for (Threat threat : values()) {
            if (value >= threat.from) found = threat;
        }
        return found;
    }

    public int from() {
        return from;
    }

    public @NotNull TextColor color() {
        return color;
    }

    public @NotNull Component displayName() {
        return Component.translatable("factions.living.threat." + name().toLowerCase(Locale.ROOT), color);
    }
}

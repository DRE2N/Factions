package de.erethon.factions.region.deadlands;

import de.erethon.factions.util.Visuals;
import de.erethon.spellbook.aoe.telegraph.Telegraph;
import org.bukkit.Color;
import org.bukkit.Location;
import org.jetbrains.annotations.NotNull;

/**
 * The glow on the ground while a light grows or shrinks, for those with the resource pack. Only to be used while Hecate
 * is there.
 */
final class LightWave {

    /** It follows hills, so it has to reach far up and down. */
    private static final double HEIGHT = 48;
    /** It ends by itself soon after nobody has moved it anymore. */
    private static final int LASTING_TICKS = 140;

    private final Color color;
    private final Telegraph area;

    LightWave(@NotNull Location center, double radius, @NotNull Color color) {
        this.color = color;
        area = Telegraph.circle(center, radius).aura().color(color).height(HEIGHT).lasting(LASTING_TICKS)
                .onlyFor(viewer -> !Visuals.wantsParticles(viewer)).show();
    }

    boolean hasColor(@NotNull Color color) {
        return this.color.equals(color);
    }

    void radius(double radius) {
        area.radius(radius);
    }

    boolean isOver() {
        return area.isOver();
    }

    void close() {
        area.close();
    }
}

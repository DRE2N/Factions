package de.erethon.factions.war.structure;

import de.erethon.spellbook.aoe.telegraph.Telegraph;
import de.erethon.spellbook.aoe.telegraph.TelegraphStyle;
import de.erethon.spellbook.aoe.telegraph.TelegraphVolume;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The light on the ground of a capture circle. The outer circle belongs to whoever holds the region, and the attackers
 * fill it from the middle in their own colour. Only to be used while Hecate is there, see {@link #isAvailable()}.
 */
final class CaptureCircle {

    enum State {
        OPEN,
        /** A crystal keeps attackers from it. */
        LOCKED,
        /** Nobody can take it for a while. */
        PROTECTED
    }

    private static final double SMALLEST = 0.4;
    /** How much of the way to the real size the inner circle goes with every step. */
    private static final double EASE = 0.3;

    private final Location center;
    private final double radius;
    private final double height;
    private Telegraph outer;
    private Telegraph inner;
    private Color owner;
    private Color attacker;
    private State state;
    private double target;
    private double current;

    CaptureCircle(@NotNull Location center, double radius, double height) {
        this.center = center;
        this.radius = radius;
        this.height = height;
    }

    static boolean isAvailable() {
        return Bukkit.getPluginManager().isPluginEnabled("Hecate");
    }

    void update(@NotNull Color owner, @NotNull State state) {
        if (outer != null && !outer.isOver() && owner.equals(this.owner) && state == this.state) {
            return;
        }
        // A circle cannot change its colour, so another one takes its place
        close(outer);
        this.owner = owner;
        this.state = state;
        outer = Telegraph.circle(center, radius).aura().lasting(-1).color(owner).height(height)
                .style(state == State.OPEN ? TelegraphStyle.ARCANE : TelegraphStyle.BULWARK)
                .volume(state == State.PROTECTED ? TelegraphVolume.DOME : TelegraphVolume.NONE).show();
    }

    /** @param share how much of the circle belongs to the attacker, from 0 to 1 */
    void fill(@Nullable Color attacker, double share) {
        if (attacker == null || share <= 0) {
            close(inner);
            inner = null;
            this.attacker = null;
            current = 0;
            return;
        }
        // The area grows evenly, not the radius
        target = Math.max(SMALLEST, radius * Math.sqrt(Math.min(1, share)));
        if (inner == null || inner.isOver() || !attacker.equals(this.attacker)) {
            close(inner);
            this.attacker = attacker;
            current = current == 0 ? SMALLEST : current;
            inner = Telegraph.circle(center, current).aura().lasting(-1).color(attacker).height(height).style(TelegraphStyle.PLAIN).show();
        }
    }

    /** Lets the inner circle grow smoothly between two updates. */
    void animate() {
        if (inner == null) {
            return;
        }
        current += (target - current) * EASE;
        inner.radius(current);
    }

    void close() {
        close(outer);
        close(inner);
        outer = inner = null;
        current = 0;
    }

    private static void close(@Nullable Telegraph telegraph) {
        if (telegraph != null) {
            telegraph.close();
        }
    }
}

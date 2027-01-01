package de.erethon.factions.util;

import de.erethon.spellbook.spells.vfx.BlockBurst;
import de.erethon.spellbook.spells.vfx.GuideLines;
import de.erethon.spellbook.spells.vfx.PlainParticles;
import de.erethon.spellbook.spells.vfx.SkillLook;
import de.erethon.spellbook.spells.vfx.SkillModel;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Particles, and the models that those with the resource pack see in their place. Without Hecate nobody has the pack,
 * so everybody gets the particles and the models are left out.
 */
public final class Visuals {

    private Visuals() {
    }

    public static boolean isAvailable() {
        return Bukkit.getPluginManager().isPluginEnabled("Hecate");
    }

    public static boolean wantsParticles(@NotNull Player viewer) {
        return !isAvailable() || Pack.wantsParticles(viewer);
    }

    /** @param draw sends the particles to one viewer */
    public static void particles(@NotNull Location at, double range, @NotNull Consumer<Player> draw) {
        if (isAvailable()) {
            Pack.particles(at, range, draw);
            return;
        }
        for (Player viewer : at.getWorld().getPlayers()) {
            if (viewer.getLocation().distanceSquared(at) <= range * range) {
                draw.accept(viewer);
            }
        }
    }

    /** Crumbs of a block, for everybody. */
    public static void crumbs(@NotNull Location at, @NotNull Material block, int count, double wide, double high) {
        if (isAvailable()) {
            Pack.crumbs(at, block, count, wide, high);
        } else {
            at.getWorld().spawnParticle(Particle.BLOCK, at, count, wide, high, wide, block.createBlockData());
        }
    }

    /**
     * Pieces that fly off.
     *
     * @param way where they go, or null for every direction
     */
    public static void scatter(@NotNull Location at, @Nullable Vector way, @NotNull String theme, @NotNull String shape, int count, double distance, float size, int ticks) {
        if (isAvailable()) {
            Pack.scatter(at, way, theme, shape, count, distance, size, ticks);
        }
    }

    /** A ring over the ground that opens up to the radius. */
    public static void ring(@NotNull Location at, @NotNull String theme, double radius, int ticks) {
        if (isAvailable()) {
            Pack.ring(at, theme, radius, ticks);
        }
    }

    /** A model that changes its size and goes. */
    public static void pop(@NotNull Location at, @NotNull String theme, @NotNull String shape, float from, float to, int ticks) {
        if (isAvailable()) {
            Pack.pop(at, theme, shape, from, to, ticks);
        }
    }

    /** A ray that thins out. */
    public static void ray(@NotNull LivingEntity source, @NotNull Location from, @NotNull Vector to, @NotNull String theme, int ticks) {
        if (isAvailable()) {
            Pack.ray(source, from, to, theme, ticks);
        }
    }

    /**
     * Lines that only this player sees. Drawn again under the same name, they replace what was there.
     *
     * @param lines two points for each
     * @param ticks how long they stay if they are not drawn again
     */
    public static void lines(@NotNull Player viewer, @NotNull String name, @NotNull List<Vector[]> lines, @NotNull Material block, float width, int ticks) {
        if (isAvailable()) {
            Pack.lines(viewer, name, lines, block, width, ticks);
        }
    }

    /** The edges of a box, see {@link #lines}. */
    public static void box(@NotNull Player viewer, @NotNull String name, @NotNull Vector min, @NotNull Vector max, @NotNull Material block, float width, int ticks) {
        if (isAvailable()) {
            Pack.box(viewer, name, min, max, block, width, ticks);
        }
    }

    /** On its own, so that the classes of Hecate are only needed with Hecate. */
    private static final class Pack {

        private static boolean wantsParticles(Player viewer) {
            return PlainParticles.wantedBy(viewer);
        }

        private static void particles(Location at, double range, Consumer<Player> draw) {
            PlainParticles.show(null, at, range, draw);
        }

        private static void crumbs(Location at, Material block, int count, double wide, double high) {
            BlockBurst.show(null, at, block, count, wide, high);
        }

        private static void scatter(Location at, Vector way, String theme, String shape, int count, double distance, float size, int ticks) {
            SkillModel.scatter(SkillLook.painted(null), at, way, theme, shape, count, distance, 0.5, size, ticks);
        }

        private static void ring(Location at, String theme, double radius, int ticks) {
            SkillModel.ring(SkillLook.painted(null), at, new Vector(0, 1, 0), theme, 0.5f, (float) radius * 2, ticks);
        }

        private static void pop(Location at, String theme, String shape, float from, float to, int ticks) {
            SkillModel.pop(SkillLook.painted(null), at, theme, shape, from, to, ticks);
        }

        private static void ray(LivingEntity source, Location from, Vector to, String theme, int ticks) {
            SkillModel.flash(SkillLook.painted(source), from, to, theme, "beam_glow", 0.2f, ticks);
        }

        private static void lines(Player viewer, String name, List<Vector[]> lines, Material block, float width, int ticks) {
            List<GuideLines.Line> drawn = new ArrayList<>();
            for (Vector[] line : lines) {
                drawn.add(new GuideLines.Line(line[0], line[1], block, width));
            }
            GuideLines.show(viewer, name, drawn, ticks);
        }

        private static void box(Player viewer, String name, Vector min, Vector max, Material block, float width, int ticks) {
            GuideLines.show(viewer, name, GuideLines.box(min, max, block, width), ticks);
        }
    }
}

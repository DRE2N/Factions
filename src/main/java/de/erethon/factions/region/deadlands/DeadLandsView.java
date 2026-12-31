package de.erethon.factions.region.deadlands;

import de.erethon.factions.atmosphere.FrameDisplay;
import de.erethon.factions.region.LazyChunk;
import net.kyori.adventure.key.Key;
import net.minecraft.network.chat.Component;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import static de.erethon.factions.atmosphere.FrameDisplay.MATRIX_SLOT;
import static de.erethon.factions.atmosphere.FrameDisplay.glyphs;
import static de.erethon.factions.atmosphere.FrameDisplay.put;

/**
 * Feeds the fog shader of one player.
 */
public final class DeadLandsView {

    public static final Key EFFECT = Key.key("factions", "dead_lands");

    private static final int GRID = 32;
    private static final int MAX_LIGHTS = 10;
    private static final int HEADER_START = 0xDEAD1A;
    private static final int HEADER_END = 0xDEAD1B;
    private static final int COORDINATE_OFFSET = 8388608;
    private static final int GRID_SLOT = 40;
    private static final int LIGHT_SLOT = 10;
    private static final int RECENTER_CHUNKS = 2;

    private final Player player;
    private @Nullable FrameDisplay gridDisplay;
    private @Nullable FrameDisplay stateDisplay;
    private @Nullable DeadLandsRegion region;
    private int centerX, centerZ;
    private int lookVersion;
    private int chunkCount;
    private boolean fogInWindow;
    private int[] sentState = {};
    private float inside;
    private float light;

    DeadLandsView(@NotNull Player player) {
        this.player = player;
    }

    void update(@Nullable DeadLandsRegion target, boolean inFog, boolean lit, float warmth, long gameTime) {
        boolean wanted = target != null && player.hasResourcePack()
                && (target.getStrength(gameTime) > 0 || target.isFading(gameTime) || target.isSourceDying(gameTime));
        if (!wanted) {
            hide();
            return;
        }
        int chunkX = player.getLocation().getBlockX() >> 4, chunkZ = player.getLocation().getBlockZ() >> 4;
        boolean spawned = gridDisplay != null && player.getWorld().equals(gridDisplay.getWorld());
        boolean regrid = !spawned || region != target || lookVersion != target.getLookVersion() || chunkCount != target.getChunks().size()
                || Math.abs(chunkX - centerX) >= RECENTER_CHUNKS || Math.abs(chunkZ - centerZ) >= RECENTER_CHUNKS;
        Component grid = null;
        if (regrid) {
            region = target;
            centerX = chunkX;
            centerZ = chunkZ;
            lookVersion = target.getLookVersion();
            chunkCount = target.getChunks().size();
            grid = buildGrid(target);
            sentState = new int[0];
        }
        if (!fogInWindow) {
            hide();
            return;
        }
        inside = approach(inside, inFog ? 1 : 0);
        light = approach(light, lit ? 1 : 0);
        int[] state = buildState(target, warmth, gameTime);
        boolean stateChanged = !Arrays.equals(state, sentState);
        if (!spawned) {
            gridDisplay = new FrameDisplay(player);
            stateDisplay = new FrameDisplay(player);
        }
        if (grid != null) {
            gridDisplay.show(grid);
        }
        if (stateChanged) {
            sentState = state;
            stateDisplay.show(glyphs(state));
        }
        gridDisplay.follow();
        stateDisplay.follow();
        player.postEffects().add(EFFECT);
    }

    void hide() {
        if (gridDisplay != null) {
            gridDisplay.remove();
            stateDisplay.remove();
        }
        if (player.postEffects().values().contains(EFFECT)) {
            player.postEffects().remove(EFFECT);
        }
        gridDisplay = null;
        stateDisplay = null;
        region = null;
        inside = 0;
        light = 0;
    }

    private static float approach(float value, float target) {
        return value < target ? Math.min(target, value + 0.2f) : Math.max(target, value - 0.2f);
    }

    /* Payload */

    private Component buildGrid(DeadLandsRegion target) {
        int startX = centerX - GRID / 2, startZ = centerZ - GRID / 2;
        int[] tops = new int[GRID * GRID];
        int lowest = Integer.MAX_VALUE, highest = Integer.MIN_VALUE;
        for (int i = 0; i < tops.length; i++) {
            LazyChunk chunk = new LazyChunk(startX + i % GRID, startZ + i / GRID);
            tops[i] = target.getChunks().contains(chunk) ? target.getFogTop(chunk) : DeadLandsRegion.NO_TERRAIN;
            if (tops[i] != DeadLandsRegion.NO_TERRAIN) {
                lowest = Math.min(lowest, tops[i]);
                highest = Math.max(highest, tops[i]);
            }
        }
        fogInWindow = lowest != Integer.MAX_VALUE;
        if (!fogInWindow) {
            return Component.empty();
        }
        int base = lowest - 1;
        int range = Math.min(255, highest - base);
        int slots = (tops.length + 2) / 3;
        int[] payload = new int[(4 + slots) * 2];
        put(payload, 0, 0, HEADER_START);
        put(payload, 1, 1, (startX << 4) + COORDINATE_OFFSET);
        put(payload, 2, 2, (startZ << 4) + COORDINATE_OFFSET);
        put(payload, 3, 3, (base + 2048) << 12 | range);
        for (int slot = 0; slot < slots; slot++) {
            int value = 0;
            for (int channel = 0; channel < 3; channel++) {
                int index = slot * 3 + channel;
                int top = index < tops.length ? tops[index] : DeadLandsRegion.NO_TERRAIN;
                value = value << 8 | (top == DeadLandsRegion.NO_TERRAIN ? 0 : Math.clamp(top - base, 1, 255));
            }
            put(payload, 4 + slot, GRID_SLOT + slot, value);
        }
        return glyphs(payload);
    }

    private int[] buildState(DeadLandsRegion target, float warmth, long gameTime) {
        World world = player.getWorld();
        int originX = (centerX - GRID / 2) << 4, originZ = (centerZ - GRID / 2) << 4;
        Vector eye = player.getLocation().toVector();
        boolean sourceVisible = target.getSource() != null && inWindow(target.getSource().getBlockX() - originX, target.getSource().getBlockZ() - originZ)
                && (!target.isCleared() || target.isSourceDying(gameTime));
        List<Brazier> near = target.getBraziers().stream()
                .filter(b -> inWindow(b.getX() - originX, b.getZ() - originZ))
                .sorted(Comparator.comparingDouble(b -> b.lightDistance(eye.getX(), eye.getY(), eye.getZ())))
                .limit(sourceVisible ? MAX_LIGHTS - 1 : MAX_LIGHTS)
                .toList();
        int lights = near.size() + (sourceVisible ? 1 : 0);

        int[] payload = new int[(6 + lights * 3) * 2];
        boolean fading = target.isFading(gameTime);
        int strength = target.isCleared() ? 0 : 255;
        put(payload, 0, 5, fading ? (255 - strength) << 16 | strength << 8 | target.fadeSeconds() : strength << 8);
        put(payload, 1, 6, (fading ? clock(target.getFadeStart()) : 0) << 4 | lights);
        // Steps of a few percent keep the display from being sent again for changes nobody can see.
        double sun = Math.cos((player.getPlayerTime() % 24000 - 6000) / 24000.0 * Math.PI * 2);
        int daylight = (int) (Math.clamp(sun * 2 + 0.5, 0, 1) * 32) * 255 / 32;
        int warm = Math.round(Math.clamp(warmth, 0, 1) * 85) * 3;
        put(payload, 2, 7, warm << 16 | Math.round(inside * 255) << 8 | daylight);
        put(payload, 3, 8, Math.round(light * 255) << 16);
        put(payload, 4, 9, HEADER_END);
        int index = 0;
        if (sourceVisible) {
            Vector source = target.getSource();
            boolean dying = target.isCleared();
            putLight(payload, index++, source.getBlockX() - originX, source.getBlockY(), source.getBlockZ() - originZ,
                    DeadLandsRegion.SOURCE_RADIUS, dying ? 5 : 4, dying ? target.getFadeStart() : 0);
        }
        for (Brazier brazier : near) {
            boolean steady = brazier.getState() == Brazier.State.UNLIT || brazier.getState() == Brazier.State.LIT;
            putLight(payload, index++, brazier.getX() - originX, brazier.getY(), brazier.getZ() - originZ,
                    brazier.getRadius(), brazier.getState().ordinal(), steady ? 0 : brazier.getChangedAt());
        }
        put(payload, 5 + lights * 3, MATRIX_SLOT, 0xFFFFFF);
        return payload;
    }

    private static void putLight(int[] payload, int light, int x, int y, int z, int radius, int state, long start) {
        int index = 5 + light * 3, slot = LIGHT_SLOT + light * 3;
        put(payload, index, slot, x << 12 | z);
        put(payload, index + 1, slot + 1, (y + 64) << 12 | Math.min(255, radius) << 4 | state);
        put(payload, index + 2, slot + 2, clock(start));
    }

    private static boolean inWindow(int x, int z) {
        return x >= 0 && z >= 0 && x < GRID * 16 && z < GRID * 16;
    }

    /** The shader clock only counts one day. */
    private static int clock(long gameTime) {
        return (int) Math.floorMod(gameTime, 24000L);
    }
}

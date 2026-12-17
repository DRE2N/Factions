package de.erethon.factions.atmosphere;

import de.erethon.factions.region.deadlands.DeadLandsView;
import net.kyori.adventure.key.Key;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static de.erethon.factions.atmosphere.FrameDisplay.MATRIX_SLOT;
import static de.erethon.factions.atmosphere.FrameDisplay.glyphs;
import static de.erethon.factions.atmosphere.FrameDisplay.put;

/**
 * Feeds the atmosphere shader of one player with the moods around them.
 */
final class AtmosphereView {

    static final Key EFFECT = Key.key("factions", "atmosphere");

    static final int GRID = 14;
    static final int HEADER_SLOT = 382;
    static final int GRID_SLOT = 400;
    private static final int HEADER_START = 0xA7305E;
    private static final int HEADER_END = 0xA7305F;
    private static final int COORDINATE_OFFSET = 8388608;
    private static final int DAY = 24000;
    /** Smaller differences between the clocks come from the server reading them at different moments. */
    private static final int CLOCK_TOLERANCE = 20;
    private static final int REGRID_UPDATES = 8;

    private final Player player;
    private @Nullable FrameDisplay display;
    private int[] sent = {};
    private MoodMap.Cell[] cells = {};
    private int centerX, centerZ;
    private int updates;
    private int clock;
    private float outdoors;
    private double strength = Familiarity.ARRIVAL;

    AtmosphereView(@NotNull Player player) {
        this.player = player;
    }

    void update(@NotNull MoodMap map, double targetStrength) {
        World world = player.getWorld();
        int cellX = player.getLocation().getBlockX() >> MoodMap.CELL_SHIFT, cellZ = player.getLocation().getBlockZ() >> MoodMap.CELL_SHIFT;
        boolean spawned = display != null && display.getWorld().equals(world);
        if (!spawned || cellX != centerX || cellZ != centerZ || updates++ % REGRID_UPDATES == 0) {
            centerX = cellX;
            centerZ = cellZ;
            cells = new MoodMap.Cell[GRID * GRID];
            for (int i = 0; i < cells.length; i++) {
                cells[i] = map.getCell(world, cellX - GRID / 2 + i % GRID, cellZ - GRID / 2 + i / GRID);
            }
        }
        if (!player.hasResourcePack() || Arrays.stream(cells).noneMatch(cell -> cell != null && cell.mood() != 0)) {
            hide();
            return;
        }

        // Caves and closed rooms have no weather. Steps of a few percent keep the display from being sent all the time.
        float sky = Math.clamp((player.getEyeLocation().getBlock().getLightFromSky() - 3) / 8f, 0, 1);
        outdoors = !spawned ? sky : outdoors < sky ? Math.min(sky, outdoors + 0.1f) : Math.max(sky, outdoors - 0.1f);
        // Slow enough that nobody sees it change.
        strength = !spawned ? targetStrength : Math.clamp(targetStrength, strength - 0.01, strength + 0.01);
        int offset = (int) Math.floorMod(player.getPlayerTime() - world.getGameTime(), (long) DAY);
        int drift = Math.floorMod(offset - clock + DAY / 2, DAY) - DAY / 2;
        if (!spawned || Math.abs(drift) > CLOCK_TOLERANCE) {
            clock = offset;
        }
        int[] payload = payload(cells, cellX - GRID / 2, cellZ - GRID / 2, clock, Math.round(outdoors * 20) * 255 / 20, (int) Math.round(strength * 50) * 255 / 50);
        if (!spawned) {
            display = new FrameDisplay(player);
        }
        if (!spawned || !Arrays.equals(payload, sent)) {
            sent = payload;
            display.show(glyphs(payload));
        }
        display.follow();
        addEffect();
    }

    void hide() {
        if (display != null) {
            display.remove();
            display = null;
        }
        if (player.postEffects().values().contains(EFFECT)) {
            player.postEffects().remove(EFFECT);
        }
    }

    /** The Dead Lands clean up the rows of data both effects use, so they have to run later. */
    private void addEffect() {
        List<Key> active = player.postEffects().values();
        int own = active.indexOf(EFFECT), deadLands = active.indexOf(DeadLandsView.EFFECT);
        if (own >= 0 && (deadLands < 0 || own < deadLands)) {
            return;
        }
        List<Key> ordered = new ArrayList<>(active);
        ordered.remove(EFFECT);
        deadLands = ordered.indexOf(DeadLandsView.EFFECT);
        ordered.add(deadLands < 0 ? ordered.size() : deadLands, EFFECT);
        player.postEffects().set(ordered);
    }

    /**
     * Two cells share a value of 24 bits. Each has 8 bits of height above the lowest cell, 0 for unknown terrain, and
     * 4 bits of mood.
     */
    static int[] payload(MoodMap.Cell[] cells, int originX, int originZ, int clock, int outdoors, int strength) {
        int lowest = Integer.MAX_VALUE, highest = Integer.MIN_VALUE;
        for (MoodMap.Cell cell : cells) {
            if (cell != null) {
                lowest = Math.min(lowest, cell.ground());
                highest = Math.max(highest, cell.ground());
            }
        }
        int step = Math.max(1, (highest - lowest + 253) / 254);
        int slots = (cells.length + 1) / 2;
        int[] payload = new int[(8 + slots) * 2];
        put(payload, 0, HEADER_SLOT, HEADER_START);
        put(payload, 1, HEADER_SLOT + 1, (originX << MoodMap.CELL_SHIFT) + COORDINATE_OFFSET);
        put(payload, 2, HEADER_SLOT + 2, (originZ << MoodMap.CELL_SHIFT) + COORDINATE_OFFSET);
        put(payload, 3, HEADER_SLOT + 3, lowest + 2048 << 12 | step);
        put(payload, 4, HEADER_SLOT + 4, clock);
        put(payload, 5, HEADER_SLOT + 5, strength << 8 | outdoors);
        put(payload, 6, HEADER_SLOT + 6, HEADER_END);
        for (int slot = 0; slot < slots; slot++) {
            int value = 0;
            for (int half = 0; half < 2; half++) {
                MoodMap.Cell cell = slot * 2 + half < cells.length ? cells[slot * 2 + half] : null;
                value = value << 12 | (cell == null ? 0 : 1 + (cell.ground() - lowest) / step << 4 | cell.mood());
            }
            put(payload, 7 + slot, GRID_SLOT + slot, value);
        }
        put(payload, 7 + slots, MATRIX_SLOT, 0xFFFFFF);
        return payload;
    }
}

package de.erethon.factions.blocklog;

import de.erethon.factions.Factions;
import de.erethon.factions.blocklog.model.BlockChange;
import de.erethon.factions.blocklog.model.RenaturationPhase;
import de.erethon.factions.blocklog.model.RenaturationProgress;
import de.erethon.factions.blocklog.util.BlockDataSerializer;
import de.erethon.factions.region.Region;
import de.erethon.factions.util.FLogger;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Handles gradual renaturation (decay + restoration) of abandoned regions.
 * <p>
 * The Y-level sweep progresses on a periodic timer independent of chunk loads.
 * When a chunk is loaded, any blocks above the current sweep Y are restored immediately
 * (catching up to the current state). Block modifications always happen on the main thread
 * via tick-based scheduling.
 *
 * @author Malfrador
 */
public class RenaturationService implements Listener {

    /** How often the Y-level sweep ticks, in server ticks. */
    private static final int SWEEP_INTERVAL_TICKS = 20 * 30; // Every 30 seconds at 1x speed
    /** How many Y levels to drop per sweep tick at 1x speed. */
    private static final int BASE_Y_PER_SWEEP = 1;
    /** Maximum Y levels to drop in a single sweep tick, even at high speed. */
    private static final int MAX_Y_PER_SWEEP = 10;
    /** Max blocks to restore per server tick when catching up a chunk. */
    private static final int BLOCKS_PER_TICK = 20;
    /** Ticks between batches when restoring a chunk. */
    private static final int BATCH_TICK_INTERVAL = 2;

    private static final double VINE_CHANCE = 0.15;
    private static final double MOSS_CHANCE = 0.20;

    private final Factions plugin;
    private final BlockLogManager blockLogManager;
    private final Random random;

    // Tick-thread owned. A fresh request identifies each chunk load, even at the same coordinates.
    private final Map<ChunkCoord, CatchUp> processingChunks = new HashMap<>();
    private final Map<ChunkCoord, CatchUp> pendingLookups = new LinkedHashMap<>();
    private boolean lookupScheduled;
    private static final int CHUNKS_PER_LOOKUP = 64;

    /** Whether any region is being restored. Without one, neither the sweep nor a loaded chunk has to ask the database. */
    private volatile boolean active = true;
    private int starts;

    /** Speed multipliers per region (for testing/debugging). */
    private final ConcurrentHashMap<Integer, Double> speedMultipliers = new ConcurrentHashMap<>();

    /** The current sweep task, if running. */
    private BukkitTask sweepTask;
    /** The current effective sweep interval. */
    private int currentSweepInterval = SWEEP_INTERVAL_TICKS;

    public RenaturationService(@NotNull Factions plugin,
                               @NotNull BlockLogManager blockLogManager,
                               @NotNull BaselineManager baselineManager) {
        this.plugin = plugin;
        this.blockLogManager = blockLogManager;
        this.random = new Random();
    }

    /**
     * Starts the periodic Y-level sweep timer.
     * Should be called once after initialization.
     */
    public void startSweepTask() {
        restartSweepTask(SWEEP_INTERVAL_TICKS);
        FLogger.INFO.detail("Renaturation sweep task started (interval: " + SWEEP_INTERVAL_TICKS + " ticks)");
    }

    /**
     * Restarts the sweep task at the given interval.
     */
    private void restartSweepTask(int intervalTicks) {
        if (sweepTask != null) {
            sweepTask.cancel();
        }
        currentSweepInterval = intervalTicks;
        sweepTask = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::sweepTick,
                1, intervalTicks); // initial delay 1 tick so it runs soon
    }

    /**
     * Stops the sweep task.
     */
    public void stopSweepTask() {
        processingChunks.clear();
        pendingLookups.clear();
        if (sweepTask != null) {
            sweepTask.cancel();
            sweepTask = null;
        }
    }

    // ---- Speed multiplier ----

    public void setSpeedMultiplier(int regionId, double multiplier) {
        if (multiplier == 1.0) {
            speedMultipliers.remove(regionId);
        } else {
            speedMultipliers.put(regionId, multiplier);
        }

        // Recalculate the sweep interval based on the fastest active multiplier.
        // Higher multiplier = shorter interval between sweep ticks.
        double maxMultiplier = speedMultipliers.values().stream()
                .mapToDouble(Double::doubleValue)
                .max()
                .orElse(1.0);
        int newInterval = Math.max(1, (int) (SWEEP_INTERVAL_TICKS / maxMultiplier));
        if (newInterval != currentSweepInterval) {
            restartSweepTask(newInterval);
            FLogger.INFO.detail("Renaturation sweep interval adjusted to " + newInterval + " ticks (max multiplier: " + maxMultiplier + "x)");
        }
    }

    public double getSpeedMultiplier(int regionId) {
        return speedMultipliers.getOrDefault(regionId, 1.0);
    }

    // ---- Start / Pause ----

    public void startRenaturation(@NotNull Region region) {
        // Check if already actively running (not complete)
        if (blockLogManager.getRenaturationProgressDAO().hasActiveRenaturation(region.getId())) {
            FLogger.REGION.log("Region " + region.getId() + " already has active renaturation");
            return;
        }

        // Delete any existing (completed) entry before inserting a fresh one
        blockLogManager.getRenaturationProgressDAO().delete(region.getId());

        int maxY = region.getWorld().getMaxHeight() - 1;
        int minY = region.getWorld().getMinHeight();

        RenaturationProgress progress = new RenaturationProgress(
                region.getId(),
                (short) maxY,
                (short) maxY,
                (short) minY,
                RenaturationPhase.DECAY,
                null
        );

        blockLogManager.getRenaturationProgressDAO().create(progress);
        synchronized (this) {
            starts++;
            active = true;
        }
        invalidateCatchUps(region.getId());
        FLogger.REGION.log("Started renaturation for region " + region.getId()
                + " (Y " + maxY + " → " + minY + ")");
    }

    public void pauseRenaturation(@NotNull Region region) {
        if (!active || !blockLogManager.isReady()) {
            return; // Nothing runs anywhere, so there is nothing to ask the database for
        }
        blockLogManager.getRenaturationProgressDAO().delete(region.getId());
        invalidateCatchUps(region.getId());
        FLogger.REGION.log("Paused renaturation for region " + region.getId());
    }

    // ---- Y-level sweep (runs async on timer) ----

    /**
     * Called periodically. For each active renaturation, lowers the Y level
     * based on the speed multiplier. Block changes in loaded chunks for the
     * newly-swept Y band are scheduled on the main thread.
     */
    private void sweepTick() {
        if (!active || !blockLogManager.isReady()) return;

        int startsBefore;
        synchronized (this) {
            startsBefore = starts;
        }
        List<RenaturationProgress> activeProcesses;
        try {
            activeProcesses = blockLogManager.getRenaturationProgressDAO().getAllActive();
        } catch (Exception e) {
            FLogger.ERROR.log("Failed to fetch active renaturation processes: " + e.getMessage());
            return;
        }
        if (activeProcesses.isEmpty()) {
            synchronized (this) {
                active = starts != startsBefore; // One may have been started since the query
            }
        }

        for (RenaturationProgress progress : activeProcesses) {
            try {
                sweepRegion(progress);
            } catch (Exception e) {
                FLogger.ERROR.log("Failed to sweep region " + progress.getRegionId() + ": " + e.getMessage());
            }
        }
    }

    private void sweepRegion(@NotNull RenaturationProgress progress) {
        int regionId = progress.getRegionId();

        Region region = plugin.getRegionManager().getRegionById(regionId);
        // Land with an owner belongs to its town again, whatever started the renaturation
        if (region != null && region.isOwned()) {
            blockLogManager.getRenaturationProgressDAO().delete(regionId);
            Bukkit.getScheduler().runTask(plugin, () -> invalidateCatchUps(regionId));
            FLogger.REGION.log("Stopped renaturation for region " + regionId + ", it has an owner");
            return;
        }

        if (progress.getCurrentYLevel() <= progress.getMinYTarget()) {
            blockLogManager.getRenaturationProgressDAO().updatePhase(regionId, RenaturationPhase.COMPLETE);
            speedMultipliers.remove(regionId);
            FLogger.REGION.log("Renaturation complete for region " + regionId);
            return;
        }

        // Apply speed multiplier to Y drop: higher multiplier = more Y levels per sweep
        double multiplier = getSpeedMultiplier(regionId);
        int yDrop = Math.min((int) Math.ceil(BASE_Y_PER_SWEEP * multiplier), MAX_Y_PER_SWEEP);
        int oldY = progress.getCurrentYLevel();
        int newY = Math.max(progress.getMinYTarget(), oldY - yDrop);

        // Update DB first
        blockLogManager.getRenaturationProgressDAO().updateYLevel(regionId, (short) newY);

        // Fetch block changes in the Y band we just swept
        List<BlockChange> changes;
        try {
            changes = blockLogManager.getBlockLogDAO()
                    .getPlayerChangesInYBand(regionId, newY, oldY);
        } catch (Exception e) {
            FLogger.ERROR.log("Failed to query block changes for region " + regionId
                    + " Y band [" + newY + ", " + oldY + "]: " + e.getMessage());
            return;
        }

        if (changes.isEmpty()) {
            return;
        }

        FLogger.REGION.detail("Sweeping region " + regionId + ": Y " + oldY + " → " + newY
                + " (" + changes.size() + " block changes, speed " + multiplier + "x)");

        // Deduplicate by position: keep only the FIRST (oldest) change per coordinate
        // so we restore to the original terrain state, not an intermediate player state.
        List<BlockChange> deduplicated = deduplicateByPosition(changes);

        if (region == null) {
            FLogger.ERROR.log("Region " + regionId + " not found in RegionManager during sweep");
            return;
        }

        World world = region.getWorld();
        if (world == null) {
            FLogger.ERROR.log("World not found for region " + regionId + " during sweep");
            return;
        }

        // Sort top-down for correct restoration order
        deduplicated.sort(Comparator.comparingInt(BlockChange::y).reversed());

        // Filter to blocks in currently loaded chunks only — unloaded chunks
        // will catch up via onChunkLoad when they are eventually loaded.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (region.isOwned()) {
                return; // Claimed since the query
            }
            List<BlockChange> loadedChanges = deduplicated.stream()
                    .filter(c -> world.isChunkLoaded(c.x() >> 4, c.z() >> 4))
                    .toList();

            if (!loadedChanges.isEmpty()) {
                FLogger.REGION.detail("Restoring " + loadedChanges.size() + " blocks in loaded chunks for region " + regionId);
                scheduleBatchedRestoration(loadedChanges, world, region);
            }
        });
    }

    /**
     * Deduplicates block changes by position, keeping only the first (oldest) entry per coordinate.
     * This ensures we restore to the original terrain state rather than an intermediate player state.
     */
    private List<BlockChange> deduplicateByPosition(@NotNull List<BlockChange> changes) {
        // Sort by timestamp ascending first to ensure the oldest change per position wins
        List<BlockChange> sorted = new ArrayList<>(changes);
        sorted.sort(Comparator.comparing(BlockChange::timestamp));

        Map<Long, BlockChange> byPosition = new LinkedHashMap<>();
        for (BlockChange change : sorted) {
            long posKey = packPosition(change.x(), change.y(), change.z());
            byPosition.putIfAbsent(posKey, change);
        }
        return new ArrayList<>(byPosition.values());
    }

    private static long packPosition(int x, int y, int z) {
        return ((long) x & 0x3FFFFFFL) << 38 | ((long) y & 0xFFFL) << 26 | ((long) z & 0x3FFFFFFL);
    }

    // ---- Chunk load catch-up ----

    /**
     * When a chunk loads in a region with active renaturation, restore all
     * blocks above the current Y level that haven't been processed yet.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChunkLoad(ChunkLoadEvent event) {
        if (!active || !blockLogManager.isReady()) return;
        Chunk chunk = event.getChunk();

        Region region = plugin.getRegionManager().getRegionByChunk(chunk);
        if (region == null) return;

        ChunkCoord coord = new ChunkCoord(chunk.getWorld().getUID(), chunk.getX(), chunk.getZ());
        CatchUp request = new CatchUp(coord, chunk.getWorld().getName(), region.getId());
        if (processingChunks.putIfAbsent(coord, request) == null) {
            pendingLookups.put(coord, request);
            scheduleLookup();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkUnload(ChunkUnloadEvent event) {
        Chunk chunk = event.getChunk();
        ChunkCoord coord = new ChunkCoord(chunk.getWorld().getUID(), chunk.getX(), chunk.getZ());
        processingChunks.remove(coord);
        pendingLookups.remove(coord);
    }

    private void invalidateCatchUps(int regionId) {
        processingChunks.values().removeIf(request -> request.regionId == regionId);
        pendingLookups.values().removeIf(request -> request.regionId == regionId);
    }

    private void scheduleLookup() {
        if (lookupScheduled || pendingLookups.isEmpty()) return;
        lookupScheduled = true;
        Bukkit.getScheduler().runTask(plugin, () -> {
            List<CatchUp> batch = new ArrayList<>(CHUNKS_PER_LOOKUP);
            Iterator<CatchUp> pending = pendingLookups.values().iterator();
            while (pending.hasNext() && batch.size() < CHUNKS_PER_LOOKUP) {
                batch.add(pending.next());
                pending.remove();
            }
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> readCatchUps(batch));
        });
    }

    private void readCatchUps(List<CatchUp> batch) {
        Map<Integer, Optional<RenaturationProgress>> progressByRegion = new HashMap<>();
        Map<ChunkCoord, List<BlockChange>> results = new HashMap<>();
        Map<Integer, byte[]> palette = new HashMap<>();
        for (CatchUp request : batch) {
            try {
                var progress = progressByRegion.computeIfAbsent(request.regionId,
                        id -> blockLogManager.getRenaturationProgressDAO().get(id));
                if (progress.isEmpty() || progress.get().getPhase() == RenaturationPhase.COMPLETE) continue;

                int x = request.coord.x << 4;
                int z = request.coord.z << 4;
                var changes = blockLogManager.getBlockLogDAO().getPlayerChangesInChunkAboveY(
                        request.regionId, request.worldName, x, x + 15, z, z + 15, progress.get().getCurrentYLevel());
                if (!changes.isEmpty()) {
                    var ordered = deduplicateByPosition(changes);
                    ordered.sort(Comparator.comparingInt(BlockChange::y).reversed());
                    for (BlockChange change : ordered) {
                        palette.computeIfAbsent(change.oldBlockId(), blockLogManager.getPalette()::getData);
                    }
                    results.put(request.coord, ordered);
                }
            } catch (RuntimeException e) {
                FLogger.ERROR.log("Failed chunk catch-up for " + request.coord + ": " + e.getMessage());
            }
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            lookupScheduled = false;
            scheduleLookup();
            for (CatchUp request : batch) {
                if (processingChunks.get(request.coord) != request) continue;
                var changes = results.get(request.coord);
                if (changes == null) processingChunks.remove(request.coord);
                else applyCatchUp(request, changes, palette, 0);
            }
        });
    }

    private void applyCatchUp(CatchUp request, List<BlockChange> changes, Map<Integer, byte[]> palette, int start) {
        ChunkCoord coord = request.coord;
        if (processingChunks.get(coord) != request) return;
        World world = Bukkit.getWorld(coord.world);
        if (world == null || !world.isChunkLoaded(coord.x, coord.z)) {
            processingChunks.remove(coord);
            return;
        }
        Region region = plugin.getRegionManager().getRegionByChunk(world.getChunkAt(coord.x, coord.z));
        if (region == null || region.getId() != request.regionId || region.isOwned()) {
            processingChunks.remove(coord);
            return;
        }
        int end = Math.min(start + BLOCKS_PER_TICK, changes.size());
        try {
            for (int i = start; i < end; i++) {
                BlockChange change = changes.get(i);
                restoreBlock(change, world, palette.get(change.oldBlockId()));
            }
        } catch (RuntimeException e) {
            processingChunks.remove(coord);
            throw e;
        }
        if (end == changes.size()) processingChunks.remove(coord);
        else Bukkit.getScheduler().runTaskLater(plugin, () -> applyCatchUp(request, changes, palette, end), BATCH_TICK_INTERVAL);
    }

    // ---- Batched block restoration ----

    /**
     * Schedules block restorations in batches on the main thread.
     * Must be called from or scheduled onto the main thread.
     */
    private void scheduleBatchedRestoration(@NotNull List<BlockChange> changes,
                                            @NotNull World world, @NotNull Region region) {
        List<List<BlockChange>> batches = new ArrayList<>();
        for (int i = 0; i < changes.size(); i += BLOCKS_PER_TICK) {
            batches.add(changes.subList(i, Math.min(i + BLOCKS_PER_TICK, changes.size())));
        }

        for (int i = 0; i < batches.size(); i++) {
            List<BlockChange> batch = batches.get(i);
            long delay = (long) i * BATCH_TICK_INTERVAL;

            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (region.isOwned()) {
                    return; // The batches of one sweep stretch over time, a claim may come in between
                }
                for (BlockChange change : batch) {
                    restoreBlock(change, world);
                }
            }, delay);
        }
    }

    /**
     * Restores a single block: applies decay effects, then reverts to original state.
     */
    private void restoreBlock(@NotNull BlockChange change, @NotNull World world) {
        restoreBlock(change, world, blockLogManager.getPalette().getData(change.oldBlockId()));
    }

    private void restoreBlock(BlockChange change, World world, byte[] oldData) {
        Location loc = new Location(world, change.x(), change.y(), change.z());
        Block block = loc.getBlock();

        String materialBefore = block.getType().name();
        String paletteMaterial = blockLogManager.getPalette().getMaterial(change.oldBlockId());

        // If block is still player-placed, apply decay cosmetics then revert
        if (!block.getType().isAir()) {
            // Small chance of decay cosmetics before removal
            if (random.nextDouble() < MOSS_CHANCE) {
                Material mossyVariant = getMossyVariant(block.getType());
                if (mossyVariant != null) {
                    block.setType(mossyVariant, false);
                }
            }
            if (block.getType() == Material.STONE_BRICKS && random.nextDouble() < 0.3) {
                block.setType(Material.CRACKED_STONE_BRICKS, false);
            }
        }

        // Restore to original block state
        if (oldData != null && oldData.length > 0) {
            BlockDataSerializer.applyBlockData(loc, oldData);
            FLogger.REGION.detail("Restored block at " + change.x() + "," + change.y() + "," + change.z()
                    + " from " + materialBefore + " to " + paletteMaterial + " (palette ID " + change.oldBlockId() + ")");
        } else {
            block.setType(Material.AIR, false);
            FLogger.REGION.detail("Restored block at " + change.x() + "," + change.y() + "," + change.z()
                    + " from " + materialBefore + " to AIR (palette ID " + change.oldBlockId() + ")");
        }

        // Add vines to adjacent blocks for flavor (they'll disappear as we sweep lower)
        if (random.nextDouble() < VINE_CHANCE) {
            addVinesToAdjacentBlocks(block);
        }
    }

    // ---- Cosmetic helpers ----

    private void addVinesToAdjacentBlocks(@NotNull Block block) {
        BlockFace[] faces = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};
        for (BlockFace face : faces) {
            Block adjacent = block.getRelative(face);
            if (adjacent.getType().isAir() && random.nextDouble() < 0.5) {
                Block support = adjacent.getRelative(face.getOppositeFace());
                if (!support.getType().isSolid()) continue;

                adjacent.setType(Material.VINE, false);
                if (adjacent.getBlockData() instanceof org.bukkit.block.data.MultipleFacing vineData) {
                    // Vine faces the block it's attached to
                    vineData.setFace(face.getOppositeFace(), true);
                    adjacent.setBlockData(vineData, false);
                }
            }
        }
    }

    private boolean canHaveVines(@NotNull Block block) {
        Material type = block.getType();
        return type.isSolid() && !type.isAir() && type != Material.GLASS && type != Material.GLASS_PANE;
    }

    private Material getMossyVariant(@NotNull Material material) {
        return switch (material) {
            case COBBLESTONE -> Material.MOSSY_COBBLESTONE;
            case STONE_BRICKS -> Material.MOSSY_STONE_BRICKS;
            case COBBLESTONE_WALL -> Material.MOSSY_COBBLESTONE_WALL;
            case STONE_BRICK_WALL -> Material.MOSSY_STONE_BRICK_WALL;
            case COBBLESTONE_STAIRS -> Material.MOSSY_COBBLESTONE_STAIRS;
            case STONE_BRICK_STAIRS -> Material.MOSSY_STONE_BRICK_STAIRS;
            case COBBLESTONE_SLAB -> Material.MOSSY_COBBLESTONE_SLAB;
            case STONE_BRICK_SLAB -> Material.MOSSY_STONE_BRICK_SLAB;
            default -> null;
        };
    }

    private record ChunkCoord(UUID world, int x, int z) {}
    private record CatchUp(ChunkCoord coord, String worldName, int regionId) {}
}


package de.erethon.factions.region.living;

import de.erethon.factions.region.LazyChunk;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.living.SiteFinder.Ground;
import org.bukkit.Bukkit;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** The surface of a region, read from its chunks. */
final class RegionTerrain implements SiteFinder.Terrain {

    /** Chunks read at the same time, so that a scan does not fill the memory. */
    private static final int BATCH = 16;
    private static final Set<String> ROADS = Set.of("erethon:road", "erethon:path");
    private static final Set<Material> FARMS = Set.of(Material.FARMLAND, Material.WHEAT, Material.CARROTS, Material.POTATOES, Material.BEETROOTS, Material.PUMPKIN, Material.MELON);
    private static final Set<Material> NATURAL = Set.of(Material.GRASS_BLOCK, Material.DIRT, Material.COARSE_DIRT, Material.ROOTED_DIRT, Material.PODZOL, Material.MYCELIUM,
            Material.MOSS_BLOCK, Material.PALE_MOSS_BLOCK, Material.MUD, Material.SAND, Material.RED_SAND, Material.GRAVEL, Material.STONE, Material.ANDESITE, Material.DIORITE,
            Material.GRANITE, Material.TUFF, Material.CALCITE, Material.DEEPSLATE, Material.SANDSTONE, Material.RED_SANDSTONE, Material.CLAY, Material.SNOW_BLOCK, Material.SNOW,
            Material.TERRACOTTA, Material.BASALT, Material.BLACKSTONE, Material.COBBLESTONE, Material.MOSSY_COBBLESTONE, Material.SOUL_SOIL, Material.SOUL_SAND);

    private record Column(short[] heights, Ground[] grounds) {
    }

    private final Map<Long, Column> columns = new HashMap<>();

    /** Reads a region bit by bit. The result arrives on the main thread. */
    static @NotNull CompletableFuture<RegionTerrain> read(@NotNull Plugin plugin, @NotNull Region region) {
        RegionTerrain terrain = new RegionTerrain();
        CompletableFuture<RegionTerrain> done = new CompletableFuture<>();
        terrain.readNext(plugin, region.getWorld(), new ArrayList<>(region.getChunks()), 0, done);
        return done;
    }

    private void readNext(Plugin plugin, World world, List<LazyChunk> chunks, int from, CompletableFuture<RegionTerrain> done) {
        if (from >= chunks.size()) {
            done.complete(this);
            return;
        }
        List<LazyChunk> batch = chunks.subList(from, Math.min(chunks.size(), from + BATCH));
        List<CompletableFuture<ChunkSnapshot>> reading = batch.stream()
                .map(chunk -> world.getChunkAtAsync(chunk.getX(), chunk.getZ(), false).thenApply(loaded -> loaded == null ? null : loaded.getChunkSnapshot(true, true, false))).toList();
        CompletableFuture.allOf(reading.toArray(CompletableFuture[]::new))
                .thenApplyAsync(nothing -> {
                    Map<Long, Column> read = new HashMap<>();
                    for (CompletableFuture<ChunkSnapshot> chunk : reading) {
                        ChunkSnapshot snapshot = chunk.join();
                        if (snapshot != null) read.put(key(snapshot.getX(), snapshot.getZ()), column(snapshot, world.getMinHeight()));
                    }
                    return read;
                })
                .whenComplete((read, error) -> {
                    if (!plugin.isEnabled()) return;
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (error != null) {
                            done.completeExceptionally(error);
                            return;
                        }
                        columns.putAll(read);
                        readNext(plugin, world, chunks, from + BATCH, done);
                    });
                });
    }

    private static long key(int chunkX, int chunkZ) {
        return (long) chunkX << 32 | chunkZ & 0xFFFFFFFFL;
    }

    private static Column column(ChunkSnapshot chunk, int bottom) {
        short[] heights = new short[256];
        Ground[] grounds = new Ground[256];
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int y = chunk.getHighestBlockYAt(x, z);
                Material block = chunk.getBlockType(x, y, z);
                // Grass, flowers and the like stand on the ground.
                while (y > bottom && classify(block, null) == null) block = chunk.getBlockType(x, --y, z);
                heights[z * 16 + x] = (short) y;
                Ground ground = classify(block, chunk.getBiome(x, Math.max(bottom, y), z));
                grounds[z * 16 + x] = ground == null ? Ground.BUILT : ground;
            }
        }
        return new Column(heights, grounds);
    }

    /** @return null for something that is not the ground itself */
    static Ground classify(@NotNull Material block, Biome biome) {
        if (block == Material.WATER || block == Material.ICE || block == Material.PACKED_ICE || block == Material.KELP || block == Material.SEAGRASS || block == Material.TALL_SEAGRASS
                || block == Material.KELP_PLANT || block == Material.LILY_PAD) return Ground.WATER;
        if (FARMS.contains(block)) return Ground.FARM;
        if (Tag.LEAVES.isTagged(block) || Tag.LOGS.isTagged(block)) return Ground.TREE;
        if (block == Material.DIRT_PATH) return Ground.ROAD;
        if (NATURAL.contains(block)) return biome != null && ROADS.contains(biome.getKey().toString()) ? Ground.ROAD : Ground.NATURAL;
        if (block.isAir() || !block.isSolid()) return block == Material.LAVA || block == Material.FIRE ? Ground.BUILT : null;
        return biome != null && ROADS.contains(biome.getKey().toString()) ? Ground.ROAD : Ground.BUILT;
    }

    int minX() {
        return columns.keySet().stream().mapToInt(key -> (int) (key >> 32)).min().orElse(0) * 16;
    }

    int maxX() {
        return columns.keySet().stream().mapToInt(key -> (int) (key >> 32)).max().orElse(0) * 16 + 15;
    }

    int minZ() {
        return columns.keySet().stream().mapToInt(Long::intValue).min().orElse(0) * 16;
    }

    int maxZ() {
        return columns.keySet().stream().mapToInt(Long::intValue).max().orElse(0) * 16 + 15;
    }

    boolean isEmpty() {
        return columns.isEmpty();
    }

    @Override
    public int height(int x, int z) {
        Column column = columns.get(key(x >> 4, z >> 4));
        return column == null ? 0 : column.heights()[(z & 15) * 16 + (x & 15)];
    }

    @Override
    public @NotNull Ground ground(int x, int z) {
        Column column = columns.get(key(x >> 4, z >> 4));
        return column == null ? Ground.NONE : column.grounds()[(z & 15) * 16 + (x & 15)];
    }

    /** The loaded part of a world, read as it is right now. */
    record Live(@NotNull World world) implements SiteFinder.Terrain {

        private int top(int x, int z) {
            int y = world.getHighestBlockYAt(x, z);
            while (y > world.getMinHeight() && classify(world.getBlockAt(x, y, z).getType(), null) == null) y--;
            return y;
        }

        @Override
        public int height(int x, int z) {
            return world.isChunkLoaded(x >> 4, z >> 4) ? top(x, z) : 0;
        }

        @Override
        public @NotNull Ground ground(int x, int z) {
            if (!world.isChunkLoaded(x >> 4, z >> 4)) return Ground.NONE;
            int y = top(x, z);
            Ground ground = classify(world.getBlockAt(x, y, z).getType(), world.getBiome(x, y, z));
            return ground == null ? Ground.BUILT : ground;
        }
    }
}

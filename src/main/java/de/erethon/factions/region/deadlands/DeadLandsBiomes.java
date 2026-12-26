package de.erethon.factions.region.deadlands;

import de.erethon.factions.region.LazyChunk;
import de.erethon.factions.util.FLogger;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket;
import net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket.ChunkBiomeData;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Paints the Dead Lands in other biomes on the client only. The world keeps its own biomes, so nothing needs to be
 * restored when a brazier burns down or the region changes.
 */
final class DeadLandsBiomes {

    /** Repainted chunks make the client rebuild its terrain, so they are spread over several passes. */
    private static final int CHUNKS_PER_PASS = 12;
    /** Clients are disconnected by packets of more than 2 MB, which the chunks in view of a player can exceed together. */
    static final int MAX_PACKET_BYTES = 1 << 20;

    private record Palette(Holder<Biome> dead, Holder<Biome> deep, Holder<Biome> cleansed) {}

    private record Painted(int signature, ChunkBiomeData data) {}

    private final Map<UUID, Palette> palettes = new HashMap<>();
    private final Map<DeadLandsRegion, Map<LazyChunk, Painted>> cache = new HashMap<>();
    private final Map<Player, Map<Long, Integer>> shown = new HashMap<>();

    /** Called right after a chunk was sent, before the client draws it. */
    void onChunkSent(@NotNull Player player, @Nullable DeadLandsRegion region, @NotNull LazyChunk chunk, long gameTime) {
        Map<Long, Integer> sent = shown.computeIfAbsent(player, p -> new HashMap<>());
        long key = key(chunk.getX(), chunk.getZ());
        sent.remove(key);
        if (region == null) {
            return;
        }
        int signature = region.signature(chunk, gameTime);
        if (signature == DeadLandsRegion.UNCHANGED) {
            return;
        }
        ChunkBiomeData data = paint(region, chunk, signature, gameTime);
        if (data != null) {
            send(player, List.of(data));
            sent.put(key, signature);
        }
    }

    void update(@NotNull Player player, @NotNull DeadLandsRegion region, long gameTime) {
        Map<Long, Integer> sent = shown.computeIfAbsent(player, p -> new HashMap<>());
        int px = player.getLocation().getBlockX() >> 4, pz = player.getLocation().getBlockZ() >> 4;
        List<LazyChunk> outdated = new ArrayList<>();
        for (LazyChunk chunk : region.getChunks()) {
            long key = key(chunk.getX(), chunk.getZ());
            if (sent.getOrDefault(key, DeadLandsRegion.UNCHANGED) != region.signature(chunk, gameTime) && player.isChunkSent(key)) {
                outdated.add(chunk);
            }
        }
        if (outdated.isEmpty()) {
            return;
        }
        outdated.sort(Comparator.comparingInt(c -> (c.getX() - px) * (c.getX() - px) + (c.getZ() - pz) * (c.getZ() - pz)));
        List<ChunkBiomeData> packets = new ArrayList<>();
        for (LazyChunk chunk : outdated.subList(0, Math.min(CHUNKS_PER_PASS, outdated.size()))) {
            int signature = region.signature(chunk, gameTime);
            ChunkBiomeData data = paint(region, chunk, signature, gameTime);
            if (data != null) {
                packets.add(data);
                sent.put(key(chunk.getX(), chunk.getZ()), signature);
            }
        }
        if (!packets.isEmpty()) {
            send(player, packets);
        }
    }

    void forget(@NotNull Player player) {
        shown.remove(player);
    }

    /** Forgets a region and shows everyone the real biomes again. Other regions are painted again in the next passes. */
    void restore(@NotNull DeadLandsRegion region) {
        cache.remove(region);
        ServerLevel level = ((CraftWorld) region.getWorld()).getHandle();
        shown.forEach((player, sent) -> {
            if (!player.isOnline() || !player.getWorld().equals(region.getWorld())) {
                return;
            }
            List<ChunkBiomeData> packets = new ArrayList<>();
            for (long key : sent.keySet()) {
                LevelChunk chunk = level.getChunkSource().getChunkNow((int) key, (int) (key >> 32));
                if (chunk != null && player.isChunkSent(key)) {
                    packets.add(new ChunkBiomeData(chunk));
                }
            }
            sent.clear();
            if (!packets.isEmpty()) {
                send(player, packets);
            }
        });
    }

    private @Nullable ChunkBiomeData paint(DeadLandsRegion region, LazyChunk chunk, int signature, long gameTime) {
        Map<LazyChunk, Painted> painted = cache.computeIfAbsent(region, r -> new HashMap<>());
        Painted known = painted.get(chunk);
        if (known != null && known.signature == signature) {
            return known.data;
        }
        ServerLevel level = ((CraftWorld) region.getWorld()).getHandle();
        LevelChunk levelChunk = level.getChunkSource().getChunkNow(chunk.getX(), chunk.getZ());
        Palette palette = palettes.computeIfAbsent(region.getWorldId(), id -> findBiomes(level));
        if (levelChunk == null || palette.dead == null) {
            return null;
        }
        ChunkBiomeData data = signature == DeadLandsRegion.UNCHANGED
                ? new ChunkBiomeData(levelChunk)
                : paint(region, levelChunk, palette, signature == DeadLandsRegion.IN_BLOOM, gameTime);
        painted.put(chunk, new Painted(signature, data));
        return data;
    }

    private ChunkBiomeData paint(DeadLandsRegion region, LevelChunk chunk, Palette palette, boolean bloom, long gameTime) {
        int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
        int ceiling = DeadLandsRegion.deadCeiling(region.getFogTop(new LazyChunk(minX >> 4, minZ >> 4)));
        record Light(Brazier brazier, int radius) {}
        List<Light> lights = new ArrayList<>();
        for (Brazier brazier : region.getBraziers()) {
            int radius = DeadLandsRegion.biomeRadius(brazier, gameTime);
            if (radius > 0 && Math.hypot(brazier.getX() - minX - 8, brazier.getZ() - minZ - 8) < radius + 12) {
                lights.add(new Light(brazier, radius));
            }
        }
        LevelChunkSection[] sections = chunk.getSections();
        List<PalettedContainer<Holder<Biome>>> containers = new ArrayList<>(sections.length);
        int size = 0;
        for (int i = 0; i < sections.length; i++) {
            int minY = chunk.getSectionYFromSectionIndex(i) << 4;
            PalettedContainer<Holder<Biome>> biomes = sections[i].getBiomes().copy();
            if (minY < ceiling) {
                for (int cell = 0; cell < 64; cell++) {
                    int cx = cell & 3, cy = cell >> 4, cz = cell >> 2 & 3;
                    double x = minX + cx * 4 + 2, y = minY + cy * 4 + 2, z = minZ + cz * 4 + 2;
                    Holder<Biome> biome = bloom ? palette.cleansed : region.isDeep(x, y, z) ? palette.deep : palette.dead;
                    for (Light light : lights) {
                        if (light.brazier.lightDistance(x, y, z) < light.radius) {
                            biome = palette.cleansed;
                            break;
                        }
                    }
                    fillCell(biomes, cx, cy, cz, biome);
                }
            }
            containers.add(biomes);
            size += biomes.getSerializedSize();
        }
        byte[] bytes = new byte[size];
        ByteBuf buffer = Unpooled.wrappedBuffer(bytes);
        buffer.writerIndex(0);
        FriendlyByteBuf out = new FriendlyByteBuf(buffer);
        for (int i = 0; i < containers.size(); i++) {
            containers.get(i).write(out, null, i);
        }
        return new ChunkBiomeData(chunk.getPos(), bytes);
    }

    /** Sections store a biome for every block; the Dead Lands are painted in cells of 4x4x4 blocks. */
    static <T> void fillCell(PalettedContainer<T> biomes, int cellX, int cellY, int cellZ, T biome) {
        for (int block = 0; block < 64; block++) {
            biomes.set(cellX * 4 + (block & 3), cellY * 4 + (block >> 4), cellZ * 4 + (block >> 2 & 3), biome);
        }
    }

    private static Palette findBiomes(ServerLevel level) {
        Palette palette = new Palette(biome(level, "dead_lands"), biome(level, "dead_lands_deep"), biome(level, "dead_lands_cleansed"));
        if (palette.dead == null || palette.deep == null || palette.cleansed == null) {
            FLogger.ERROR.log("The Dead Lands biomes (erethon:dead_lands, dead_lands_deep, dead_lands_cleansed) are missing from the datapack. The region keeps its normal biomes.");
            return new Palette(null, null, null);
        }
        return palette;
    }

    private static @Nullable Holder<Biome> biome(ServerLevel level, String name) {
        return level.registryAccess().lookupOrThrow(Registries.BIOME)
                .get(ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("erethon", name))).orElse(null);
    }

    private static void send(Player player, List<ChunkBiomeData> chunks) {
        for (List<ChunkBiomeData> packet : split(chunks)) {
            ((CraftPlayer) player).getHandle().connection.send(new ClientboundChunksBiomesPacket(packet));
        }
    }

    static List<List<ChunkBiomeData>> split(List<ChunkBiomeData> chunks) {
        List<List<ChunkBiomeData>> packets = new ArrayList<>();
        int start = 0, size = 0;
        for (int i = 0; i < chunks.size(); i++) {
            int length = chunks.get(i).buffer().length;
            if (i > start && size + length > MAX_PACKET_BYTES) {
                packets.add(List.copyOf(chunks.subList(start, i)));
                start = i;
                size = 0;
            }
            size += length;
        }
        if (start < chunks.size()) {
            packets.add(List.copyOf(chunks.subList(start, chunks.size())));
        }
        return packets;
    }

    /** Same layout as {@link org.bukkit.Chunk#getChunkKey()}. */
    private static long key(int x, int z) {
        return (long) x & 0xffffffffL | ((long) z & 0xffffffffL) << 32;
    }
}

package de.erethon.factions.atmosphere;

import de.erethon.factions.region.deadlands.DeadLandsService;
import de.erethon.factions.util.FLogger;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.TypedKey;
import io.papermc.paper.registry.tag.TagKey;
import net.kyori.adventure.key.Key;
import org.bukkit.HeightMap;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The mood and ground height of the world in cells of 2x2 chunks. Only looks at chunks that are loaded anyway.
 */
final class MoodMap {

    static final int CELL_SHIFT = 5;

    private static final int MAX_CELLS = 40_000;
    private static final int[] SAMPLES = {3, 12};

    record Cell(int ground, int mood) {
    }

    private final DeadLandsService deadLands;
    private final Map<Key, Mood> moods = new HashMap<>();
    /** The chunks a cell was made from, as bits. A cell at the edge of the loaded terrain changes when they do. */
    private record Known(int loaded, Cell cell) {
    }

    private static final int ALL_LOADED = 0b1111;

    private final Map<World, Map<Long, Known>> cells = new HashMap<>();

    MoodMap(@NotNull DeadLandsService deadLands) {
        this.deadLands = deadLands;
        Registry<Biome> registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.BIOME);
        for (Mood mood : Mood.values()) {
            TagKey<Biome> tag = TagKey.create(RegistryKey.BIOME, mood.getBiomeTag());
            if (!registry.hasTag(tag)) {
                FLogger.WARN.log("The biome tag " + mood.getBiomeTag().asString() + " is missing from the datapack. No biome gets this atmosphere.");
                continue;
            }
            for (TypedKey<Biome> biome : registry.getTag(tag).values()) {
                moods.put(biome.key(), mood);
            }
        }
    }

    boolean isEmpty() {
        return moods.isEmpty();
    }

    @Nullable Mood getMood(@NotNull World world, int x, int y, int z) {
        return deadLands.covers(world, x >> 4, z >> 4) ? null : moods.get(world.getBiome(x, y, z).getKey());
    }

    /** null while the server does not know the terrain. */
    @Nullable Cell getCell(@NotNull World world, int cellX, int cellZ) {
        Map<Long, Known> known = cells.computeIfAbsent(world, w -> new HashMap<>());
        long key = (long) cellX << 32 | cellZ & 0xFFFFFFFFL;
        Known last = known.get(key);
        if (last != null && last.loaded == ALL_LOADED) {
            return last.cell;
        }
        int loaded = 0;
        for (int i = 0; i < 4; i++) {
            if (world.isChunkLoaded((cellX << 1) + (i & 1), (cellZ << 1) + (i >> 1))) {
                loaded |= 1 << i;
            }
        }
        if (loaded == 0) {
            return null;
        }
        if (last != null && last.loaded == loaded) {
            return last.cell;
        }
        List<Integer> heights = new ArrayList<>(16);
        int[] votes = new int[Mood.values().length + 1];
        for (int i = 0; i < 4; i++) {
            if ((loaded & 1 << i) == 0) {
                continue;
            }
            int chunkX = (cellX << 1) + (i & 1), chunkZ = (cellZ << 1) + (i >> 1);
            for (int x : SAMPLES) {
                for (int z : SAMPLES) {
                    heights.add(world.getHighestBlockYAt((chunkX << 4) + x, (chunkZ << 4) + z, HeightMap.MOTION_BLOCKING_NO_LEAVES));
                }
            }
            int x = (chunkX << 4) + 8, z = (chunkZ << 4) + 8;
            Mood mood = getMood(world, x, world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES), z);
            votes[mood == null ? 0 : mood.getId()]++;
        }
        // Mist gathers in the low parts of a cell.
        heights.sort(null);
        int ground = heights.get(heights.size() / 4);
        int most = Arrays.stream(votes).max().orElse(0);
        int mood = votes.length - 1;
        while (votes[mood] != most) {
            mood--;
        }
        Cell cell = new Cell(ground, mood);
        if (known.size() >= MAX_CELLS) {
            known.clear();
        }
        known.put(key, new Known(loaded, cell));
        return cell;
    }

    /** Dead Lands can appear and vanish while the server runs. */
    void forget() {
        cells.clear();
    }
}

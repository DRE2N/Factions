package de.erethon.factions.region;

import de.erethon.factions.Factions;
import net.minecraft.world.level.ChunkPos;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.CraftWorld;

import java.util.HashSet;
import java.util.Set;

/** Publishes buildable faction claims to Papyrus outside the world tick loops. */
public final class TerrainSimulationPublisher {
    private final Factions plugin;
    private boolean pending;

    public TerrainSimulationPublisher(Factions plugin) {
        this.plugin = plugin;
    }

    public void invalidate() {
        if (!pending) {
            pending = true;
            Bukkit.getScheduler().runTask(plugin, () -> {
                pending = false;
                publish();
            });
        }
    }

    public int publish() {
        int total = 0;
        for (var world : Bukkit.getWorlds()) {
            var cache = plugin.getRegionManager().getCache(world.getUID());
            Set<Long> editableChunks = new HashSet<>();
            if (cache != null) {
                for (Region region : cache) {
                    if (region instanceof ClaimableRegion claim && claim.isOwned() && region.getType().isAllowsBuilding()) {
                        for (LazyChunk chunk : region.getChunks()) {
                            editableChunks.add(ChunkPos.pack(chunk.getX(), chunk.getZ()));
                        }
                    }
                }
            }
            ((CraftWorld) world).getHandle().setTerrainSimulationChunks(editableChunks);
            total += editableChunks.size();
        }
        return total;
    }

    public void close() {
        for (var world : Bukkit.getWorlds()) {
            ((CraftWorld) world).getHandle().setTerrainSimulationChunks(null);
        }
    }
}

package de.erethon.factions.region;

import de.erethon.factions.Factions;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.entity.FEntityCache;
import de.erethon.factions.region.deadlands.DeadLandsRegion;
import de.erethon.factions.util.FLogger;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * @author Fyreum
 */
public class RegionCache extends FEntityCache<Region> {

    private final RegionManager regionManager;
    private final UUID worldId;
    private final Map<LazyChunk, Region> chunkToRegion = new ConcurrentHashMap<>();

    public RegionCache(@NotNull RegionManager regionManager, @NotNull UUID worldId, @NotNull File folder) {
        super(folder);
        this.regionManager = regionManager;
        this.worldId = worldId;
    }

    @Override
    protected @Nullable Region create(@NotNull File file) {
        try {
            // Read the type first to determine which subclass to create
            YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
            String typeName = config.getString("type", RegionType.BARREN.name());
            RegionType type = RegionType.getByName(typeName, RegionType.BARREN);
            RegionMode mode = RegionMode.getByName(config.getString("mode", type.getDefaultMode().name()), type.getDefaultMode());
            return createRegionForState(type, mode, config.getBoolean("claimable", true), file);
        } catch (NumberFormatException e) {
            FLogger.ERROR.log("Couldn't load region file '" + file.getName() + "': Invalid ID");
            regionManager.addUnloadedRegionId(file);
            return null;
        }
    }

    protected @NotNull Region createRegion(int id, @NotNull LazyChunk chunk) {
        return createRegion(id, chunk, FMessage.GENERAL_REGION_DEFAULT_NAME_PREFIX.getMessage() + id);
    }

    protected @NotNull Region createRegion(int id, @NotNull LazyChunk chunk, @NotNull String name) {
        return createRegion(id, chunk, name, RegionType.BARREN);
    }

    protected @NotNull Region createRegion(int id, @NotNull LazyChunk chunk, @NotNull String name, @NotNull RegionType type) {
        FLogger.REGION.log("Creating region " + id + " (" + name + ") at " + chunk.getX() + "," + chunk.getZ() + "...");
        File file = new File(folder, id + ".yml");
        Region region = switch (type) {
            case CAPITAL -> new CapitalRegion(this, file, id, name, null);
            case WAR_ZONE -> new WarRegion(this, file, id, name, null);
            case DEAD_LANDS -> new DeadLandsRegion(this, file, id, name, null);
            default -> new ClaimableRegion(this, file, id, name, null);
        };
        region.setType(type);
        region.addChunk(chunk);
        cache.put(id, region);
        region.saveData();
        return region;
    }

    public @NotNull Region reloadRegionClass(@NotNull Region region) {
        region.saveData();
        if (region instanceof DeadLandsRegion && region.getType() == RegionType.DEAD_LANDS) {
            return region; // The class stays the same, and a new object would restart the fog and repaint all biomes.
        }
        if (region instanceof ClaimableRegion claimable && claimable.getOwner() != null) {
            claimable.getOwner().removeRegion(region);
        }
        removeRegion(region);
        Factions.get().getDatabaseManager().awaitFiles(); // It is read again from there
        Region reloaded = createRegionForState(region.getType(), region.getMode(), region.isClaimable(), region.getFile());
        cache.put(reloaded.getId(), reloaded);
        reloaded.load();
        return reloaded;
    }

    private @NotNull Region createRegionForState(@NotNull RegionType type, @NotNull RegionMode mode, boolean claimable, @NotNull File file) {
        if (type == RegionType.CAPITAL) {
            return new CapitalRegion(this, file);
        }
        if (type == RegionType.WAR_ZONE) {
            return new WarRegion(this, file);
        }
        if (type == RegionType.DEAD_LANDS) {
            return new DeadLandsRegion(this, file);
        }
        if (claimable) {
            return new ClaimableRegion(this, file);
        }
        if (mode == RegionMode.PVE || mode == RegionMode.PVPVE) {
            return new PvERegion(this, file);
        }
        return new Region(this, file);
    }

    protected void cacheChunkForRegion(@NotNull LazyChunk lazyChunk, @NotNull Region region) {
        FLogger.REGION.detail("Caching chunk '" + lazyChunk + "' for region " + region.getId());
        chunkToRegion.put(lazyChunk, region);
        Factions.get().invalidateTerrainSimulation();
    }

    protected void removeChunkForRegion(@NotNull LazyChunk lazyChunk) {
        FLogger.REGION.detail("Removing chunk '" + lazyChunk + "' from the cache");
        chunkToRegion.remove(lazyChunk);
        Factions.get().invalidateTerrainSimulation();
    }

    protected void removeRegion(@NotNull Region region) {
        cache.remove(region.getId());
        for (LazyChunk chunk : region.getChunks()) {
            chunkToRegion.remove(chunk);
        }
        Factions.get().invalidateTerrainSimulation();
    }

    /* Getters */

    public @NotNull RegionManager getRegionManager() {
        return regionManager;
    }

    public @NotNull UUID getWorldId() {
        return worldId;
    }

    public @Nullable Region getByChunk(@NotNull Chunk chunk) {
        return getByChunk(new LazyChunk(chunk));
    }

    public @Nullable Region getByChunk(@NotNull LazyChunk lazyChunk) {
        return chunkToRegion.get(lazyChunk);
    }

    public @Nullable Region getByLocation(@NotNull Location location) {
        return getByChunk(new LazyChunk(location.getBlockX() >> 4, location.getBlockZ() >> 4));
    }
}

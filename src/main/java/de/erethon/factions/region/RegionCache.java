package de.erethon.factions.region;

import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.entity.FEntityCache;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.region.deadlands.DeadLandsRegion;
import de.erethon.factions.util.FLogger;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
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
        super(folder, false);
        this.regionManager = regionManager;
        this.worldId = worldId;
        initializeAll(); // Regions that cannot be read are reported to the manager
    }

    @Override
    protected @Nullable Region create(@NotNull File file) {
        try {
            // Read the type first to determine which subclass to create
            YamlConfiguration config = new YamlConfiguration();
            config.load(file);
            if (config.getKeys(false).isEmpty()) {
                throw new InvalidConfigurationException("the file is empty");
            }
            String typeName = config.getString("type", RegionType.BARREN.name());
            RegionType type = RegionType.getByName(typeName, RegionType.BARREN);
            RegionMode mode = RegionMode.getByName(config.getString("mode", type.getDefaultMode().name()), type.getDefaultMode());
            return createRegionForState(type, mode, config.getBoolean("claimable", true), file);
        } catch (NumberFormatException e) {
            FLogger.ERROR.log("Couldn't load region file '" + file.getName() + "': Invalid ID");
            regionManager.addUnloadedRegionId(file);
            return null;
        } catch (IOException | InvalidConfigurationException e) {
            FLogger.ERROR.log("Region file '" + file.getName() + "' can't be read, so the region is missing until it is repaired. The file is kept: " + e.getMessage());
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

    /**
     * Replaces the region if its type, mode and claimability need another class. Its owner loses it then. Otherwise
     * the object stays, as a new one would also restart the fog of dead lands and repaint all their biomes.
     */
    public @NotNull Region reloadRegionClass(@NotNull Region region) {
        region.saveData();
        if (regionClass(region.getType(), region.getMode(), region.isClaimable()) == region.getClass()) {
            return region;
        }
        if (region instanceof ClaimableRegion claimable && claimable.getOwner() != null) {
            Faction owner = claimable.getOwner();
            claimable.setOwner(null);
            owner.removeRegion(region);
            region.saveData();
        }
        removeRegion(region);
        Factions.get().getDatabaseManager().awaitFiles(); // It is read again from there
        Region reloaded = createRegionForState(region.getType(), region.getMode(), region.isClaimable(), region.getFile());
        cache.put(reloaded.getId(), reloaded);
        reloaded.load();
        Alliance alliance = region.getAlliance();
        reloaded.restoreAlliance(alliance);
        if (alliance != null && alliance.getTemporaryRegions().remove(region)) {
            alliance.getTemporaryRegions().add(reloaded);
        }
        for (Region other : cache.values()) {
            if (other.getAdjacentRegions().remove(region)) {
                other.getAdjacentRegions().add(reloaded);
            }
        }
        return reloaded;
    }

    private static @NotNull Class<? extends Region> regionClass(@NotNull RegionType type, @NotNull RegionMode mode, boolean claimable) {
        return switch (type) {
            case CAPITAL -> CapitalRegion.class;
            case WAR_ZONE -> WarRegion.class;
            case DEAD_LANDS -> DeadLandsRegion.class;
            default -> claimable ? ClaimableRegion.class : mode == RegionMode.PVE || mode == RegionMode.PVPVE ? PvERegion.class : Region.class;
        };
    }

    private @NotNull Region createRegionForState(@NotNull RegionType type, @NotNull RegionMode mode, boolean claimable, @NotNull File file) {
        Class<? extends Region> regionClass = regionClass(type, mode, claimable);
        if (regionClass == CapitalRegion.class) {
            return new CapitalRegion(this, file);
        }
        if (regionClass == WarRegion.class) {
            return new WarRegion(this, file);
        }
        if (regionClass == DeadLandsRegion.class) {
            return new DeadLandsRegion(this, file);
        }
        if (regionClass == ClaimableRegion.class) {
            return new ClaimableRegion(this, file);
        }
        if (regionClass == PvERegion.class) {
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

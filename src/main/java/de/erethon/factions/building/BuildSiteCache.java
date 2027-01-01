package de.erethon.factions.building;

import de.erethon.factions.Factions;
import de.erethon.factions.data.db.FDatabaseManager;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.region.Region;
import de.erethon.factions.util.FLogger;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * @author Malfrador
 */
public class BuildSiteCache implements Listener {

    private record ChunkPosition(UUID world, long chunk) {

        private ChunkPosition(Chunk chunk) {
            this(chunk.getWorld().getUID(), chunk.getChunkKey());
        }
    }

    private final File cacheFolder;

    private final HashMap<String, BuildSite> sites = new HashMap<>();
    private @Nullable Map<UUID, String> preloaded;
    private final Map<ChunkPosition, Set<BuildSite>> chunkCache = new HashMap<>();
    private final ContainerIndex<BuildSite> containers = new ContainerIndex<>();
    /** Removed sites whose holograms are in chunks that are not loaded yet. */
    private final Map<ChunkPosition, Set<BuildSite>> removed = new HashMap<>();

    public BuildSiteCache(File cacheFolder) {
        this.cacheFolder = cacheFolder;
        if (!cacheFolder.exists()) {
            cacheFolder.mkdirs();
        }
        Bukkit.getPluginManager().registerEvents(this, Factions.get());
    }

    /** Reads the states of all sites at once, for as long as the action takes. */
    public void preload(@NotNull Runnable action) {
        preloaded = Factions.get().getDatabaseManager().loadBuildSiteStates();
        try {
            action.run();
        } finally {
            preloaded = null;
        }
    }

    public BuildSite loadFromUUID(String uuid) {
        if (sites.containsKey(uuid)) {
            return sites.get(uuid);
        }
        UUID parsedUuid;
        try {
            parsedUuid = UUID.fromString(uuid);
        } catch (IllegalArgumentException e) {
            return null;
        }
        String state = preloaded == null ? Factions.get().getDatabaseManager().loadBuildSiteState(parsedUuid).orElse(null) : preloaded.get(parsedUuid);
        if (state == null) {
            return null;
        }
        BuildSite loaded;
        try {
            loaded = new BuildSite(parsedUuid, state);
            loaded.load();
        } catch (InvalidConfigurationException e) {
            FLogger.ERROR.log("Build site " + uuid + " was not loaded: " + e.getMessage());
            return null;
        } catch (Exception e) {
            FLogger.ERROR.log("Failed to load build site from database: " + uuid);
            e.printStackTrace();
            return null;
        }
        sites.put(uuid, loaded);
        addToChunkCache(loaded);
        return loaded;
    }

    public void addBuildSite(BuildSite site) {
        sites.put(site.getUUIDString(), site);
        addToChunkCache(site);
    }

    public void addToChunkCache(BuildSite site) {
        chunkCache.computeIfAbsent(position(site), key -> new HashSet<>()).add(site);
    }

    private static ChunkPosition position(BuildSite site) {
        Location location = site.getInteractive(); // Its chunk may not be loaded, and does not have to be
        return new ChunkPosition(location.getWorld().getUID(), Chunk.getChunkKey(location));
    }

    /** Forgets the site and removes its holograms, for which their chunk is loaded if it has to be. Only for {@link BuildSite#remove}. */
    void remove(@NotNull BuildSite site) {
        sites.remove(site.getUUIDString());
        containers.set(site);
        ChunkPosition position = position(site);
        Set<BuildSite> inChunk = chunkCache.get(position);
        if (inChunk != null && inChunk.remove(site) && inChunk.isEmpty()) {
            chunkCache.remove(position);
        }
        World world = site.getWorld();
        int x = site.getInteractive().getBlockX() >> 4, z = site.getInteractive().getBlockZ() >> 4;
        if (world.isChunkLoaded(x, z) && world.getChunkAt(x, z).isEntitiesLoaded()) {
            site.removeHolograms();
            return;
        }
        removed.computeIfAbsent(position, key -> new HashSet<>()).add(site);
        world.getChunkAtAsync(x, z).thenAccept(chunk -> {
            if (removed.containsKey(position)) {
                chunk.addPluginChunkTicket(Factions.get()); // Entities come later than their chunk
            }
        });
    }

    /**
     * Removes the sites that no town has on record or whose land belongs to somebody else. Only when all regions and
     * factions are there, as everything else would look orphaned too.
     */
    public void removeOrphaned() {
        Factions plugin = Factions.get();
        if (!plugin.getRegionManager().isComplete() || !plugin.getFactionCache().isComplete() || !plugin.getAllianceCache().isComplete()) {
            FLogger.WARN.log("Not looking for orphaned building sites, as not all regions, factions and alliances were loaded.");
            return;
        }
        Map<UUID, Faction> towns = new HashMap<>();
        for (Faction faction : plugin.getFactionCache()) {
            faction.getFactionBuildings().forEach(site -> towns.put(site.getUuid(), faction));
            for (String id : faction.getUnloadedBuildSites()) {
                try {
                    towns.put(UUID.fromString(id), faction);
                } catch (IllegalArgumentException ignored) {
                    // Reported when the faction was loaded
                }
            }
        }
        int count = 0;
        Map<UUID, String> states = plugin.getDatabaseManager().loadBuildSiteStates();
        for (Map.Entry<UUID, String> row : states.entrySet()) {
            UUID uuid = row.getKey();
            YamlConfiguration state = FDatabaseManager.fromString(row.getValue());
            if (!state.contains("region")) {
                FLogger.ERROR.log("The state of building site " + uuid + " cannot be read. It is kept.");
                continue;
            }
            Faction town = towns.get(uuid);
            Region region = plugin.getRegionManager().getRegionById(state.getInt("region"));
            if (town != null && region != null && region.getOwner() == town) {
                continue;
            }
            count++;
            BuildSite site = sites.get(uuid.toString());
            if (site != null) {
                site.remove(town);
                continue;
            }
            plugin.getDatabaseManager().deleteBuildSite(uuid);
            if (town != null && town.getUnloadedBuildSites().remove(uuid.toString())) {
                town.saveData();
            }
            FLogger.BUILDING.log("Removed building site " + uuid + " (" + state.getString("building") + ") in region " + state.getInt("region"));
        }
        Set<String> known = states.keySet().stream().map(UUID::toString).collect(Collectors.toSet());
        for (Faction faction : plugin.getFactionCache()) {
            if (faction.getUnloadedBuildSites().removeIf(id -> !known.contains(id))) {
                faction.saveData();
            }
        }
        if (count > 0) {
            FLogger.INFO.log("Removed " + count + " building sites without a town or land");
        }
    }

    public @NotNull Set<BuildSite> get(@NotNull World world, long chunkKey) {
        return chunkCache.getOrDefault(new ChunkPosition(world.getUID(), chunkKey), Collections.emptySet());
    }

    public boolean isInCache(UUID uuid) {
        return sites.containsKey(uuid.toString());
    }

    /** Remembers which chests belong to a site. Clicks and closing are handled here, sites are no listeners themselves. */
    void setContainers(@NotNull BuildSite site, @Nullable Location input, @Nullable Location output) {
        containers.set(site, position(input), position(output));
    }

    private static @Nullable ContainerIndex.Position position(@Nullable Location location) {
        return location == null || location.getWorld() == null ? null
                : new ContainerIndex.Position(location.getWorld().getUID(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    private @Nullable BuildSite getByContainer(@NotNull Block block) {
        return containers.get(new ContainerIndex.Position(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ()));
    }

    @EventHandler
    private void onPlayerInteract(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        BuildSite site = block == null ? null : getByContainer(block);
        if (site != null) {
            site.onContainerClick(block);
        }
    }

    @EventHandler
    private void onInventoryClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder(false) instanceof Chest chest)) {
            return;
        }
        BuildSite site = getByContainer(chest.getBlock());
        if (site != null) {
            site.onContainerClose(chest.getBlock());
        }
    }

    @EventHandler
    private void onHologramInteract(PlayerInteractEntityEvent event) {
        BuildSite site = getByHologramInteraction(event.getRightClicked());
        if (site == null) {
            return;
        }
        event.setCancelled(true);
        site.handleHologramRightClick(event.getPlayer());
    }

    @EventHandler
    private void onHologramDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player)) {
            return;
        }
        BuildSite site = getByHologramInteraction(event.getEntity());
        if (site == null) {
            return;
        }
        event.setCancelled(true);
        site.handleHologramLeftClick(player);
    }

    private @Nullable BuildSite getByHologramInteraction(Entity entity) {
        if (!(entity instanceof Interaction)) {
            return null; // Asked for every hit and every click on an entity
        }
        UUID entityId = entity.getUniqueId();
        for (BuildSite site : sites.values()) {
            if (site.isHologramInteractionId(entityId)) {
                return site;
            }
        }
        return null;
    }

    @EventHandler
    private void onChunkLoad(ChunkLoadEvent event) {
        Set<BuildSite> sites = chunkCache.get(new ChunkPosition(event.getChunk()));
        if (sites != null) {
            for (BuildSite site : sites) {
                site.onChunkLoad();
            }
        }
    }

    @EventHandler
    private void onEntitiesLoad(EntitiesLoadEvent event) {
        Set<BuildSite> gone = removed.remove(new ChunkPosition(event.getChunk()));
        if (gone != null) {
            gone.forEach(BuildSite::removeHolograms);
            event.getChunk().removePluginChunkTicket(Factions.get());
        }
        Set<BuildSite> sites = chunkCache.get(new ChunkPosition(event.getChunk()));
        if (sites != null) {
            for (BuildSite site : sites) {
                site.updateHolo();
            }
        }
    }

    @EventHandler
    private void onChunkUnload(ChunkUnloadEvent event) {
        Set<BuildSite> sites = chunkCache.get(new ChunkPosition(event.getChunk()));
        if (sites != null) {
            for (BuildSite site : sites) {
                site.onChunkUnload();
            }
        }
    }
}

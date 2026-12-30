package de.erethon.factions.building;

import de.erethon.factions.Factions;
import de.erethon.factions.util.FLogger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * @author Malfrador
 */
public class BuildSiteCache implements Listener {

    private final File cacheFolder;

    private final HashMap<String, BuildSite> sites = new HashMap<>();
    private final HashMap<Long, Set<BuildSite>> chunkCache = new HashMap<>();
    private final ContainerIndex<BuildSite> containers = new ContainerIndex<>();

    public BuildSiteCache(File cacheFolder) {
        this.cacheFolder = cacheFolder;
        if (!cacheFolder.exists()) {
            cacheFolder.mkdirs();
        }
        Bukkit.getPluginManager().registerEvents(this, Factions.get());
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
        String state = Factions.get().getDatabaseManager().loadBuildSiteState(parsedUuid).orElse(null);
        if (state == null) {
            return null;
        }
        BuildSite loaded;
        try {
            loaded = new BuildSite(parsedUuid, state);
            loaded.load();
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
        long chunkKey = site.getInteractive().getChunk().getChunkKey();
        Set<BuildSite> chunkSites = chunkCache.computeIfAbsent(chunkKey, k -> new HashSet<>());
        chunkSites.add(site);
    }

    public void addToChunkCache(BuildSite site) {
        long chunkKey = site.getInteractive().getChunk().getChunkKey();
        Set<BuildSite> chunkSites = chunkCache.computeIfAbsent(chunkKey, k -> new HashSet<>());
        chunkSites.add(site);
    }

    public Set<BuildSite> get(long chunkKey) {
        return chunkCache.getOrDefault(chunkKey, new HashSet<>());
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
        BuildSite site = getByHologramInteraction(event.getRightClicked().getUniqueId());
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
        BuildSite site = getByHologramInteraction(event.getEntity().getUniqueId());
        if (site == null) {
            return;
        }
        event.setCancelled(true);
        site.handleHologramLeftClick(player);
    }

    private BuildSite getByHologramInteraction(UUID entityId) {
        for (BuildSite site : sites.values()) {
            if (site.isHologramInteractionId(entityId)) {
                return site;
            }
        }
        return null;
    }

    @EventHandler
    private void onChunkLoad(ChunkLoadEvent event) {
        long chunkKey = event.getChunk().getChunkKey();
        Set<BuildSite> sites = chunkCache.get(chunkKey);
        if (sites != null) {
            for (BuildSite site : sites) {
                site.onChunkLoad();
            }
        }
    }

    @EventHandler
    private void onEntitiesLoad(EntitiesLoadEvent event) {
        long chunkKey = event.getChunk().getChunkKey();
        Set<BuildSite> sites = chunkCache.get(chunkKey);
        if (sites != null) {
            for (BuildSite site : sites) {
                site.updateHolo();
            }
        }
    }

    @EventHandler
    private void onChunkUnload(ChunkUnloadEvent event) {
        long chunkKey = event.getChunk().getChunkKey();
        Set<BuildSite> sites = chunkCache.get(chunkKey);
        if (sites != null) {
            for (BuildSite site : sites) {
                site.onChunkUnload();
            }
        }
    }
}

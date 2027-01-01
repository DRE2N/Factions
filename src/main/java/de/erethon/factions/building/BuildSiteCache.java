package de.erethon.factions.building;

import de.erethon.factions.Factions;
import de.erethon.factions.util.FLogger;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.configuration.InvalidConfigurationException;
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
        Location location = site.getInteractive(); // Its chunk may not be loaded, and does not have to be
        chunkCache.computeIfAbsent(new ChunkPosition(location.getWorld().getUID(), Chunk.getChunkKey(location)), key -> new HashSet<>()).add(site);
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

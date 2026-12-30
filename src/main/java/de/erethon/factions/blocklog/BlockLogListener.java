package de.erethon.factions.blocklog;

import de.erethon.factions.Factions;
import de.erethon.factions.blocklog.util.BlockDataSerializer;
import de.erethon.factions.region.Region;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class BlockLogListener implements Listener {

    private final Factions plugin;
    private final BlockLogManager blockLogManager;

    private final Map<Location, byte[]> pendingOldStates = new ConcurrentHashMap<>();
    private final Map<Event, Map<Block, byte[]>> explosions = new IdentityHashMap<>();

    public BlockLogListener(Factions plugin, BlockLogManager blockLogManager) {
        this.plugin = plugin;
        this.blockLogManager = blockLogManager;
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onBlockPlaceCapture(BlockPlaceEvent event) {
        if (!blockLogManager.isReady()) return;
        Block block = event.getBlock();
        Region region = plugin.getRegionManager().getRegionByLocation(block.getLocation());
        if (region == null) {
            return;
        }
        pendingOldStates.put(block.getLocation(),
                BlockDataSerializer.serializeBlockState(event.getBlockReplacedState()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!blockLogManager.isReady()) return;
        Block block = event.getBlock();
        Location loc = block.getLocation();
        byte[] oldBlockData = pendingOldStates.remove(loc);
        if (oldBlockData == null) {
            return; // Not in a region, or capture didn't run
        }

        Region region = plugin.getRegionManager().getRegionByLocation(loc);
        if (region == null) {
            return;
        }

        Player player = event.getPlayer();
        // At MONITOR, the block is now the placed block — serialize the new state
        byte[] newBlockData = BlockDataSerializer.serializeBlock(block);

        blockLogManager.logPlace(
                region.getId(),
                block.getX(), block.getY(), block.getZ(),
                block.getWorld().getName(),
                oldBlockData, newBlockData,
                player.getUniqueId(), player.getName()
        );
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onBlockBreakCapture(BlockBreakEvent event) {
        if (!blockLogManager.isReady()) return;
        Block block = event.getBlock();
        Region region = plugin.getRegionManager().getRegionByLocation(block.getLocation());
        if (region == null) {
            return;
        }
        // Serialize the block as it currently is (before it's broken)
        pendingOldStates.put(block.getLocation(), BlockDataSerializer.serializeBlock(block));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (!blockLogManager.isReady()) return;
        Block block = event.getBlock();
        Location loc = block.getLocation();
        byte[] oldBlockData = pendingOldStates.remove(loc);
        if (oldBlockData == null) {
            return; // Not in a region, or capture didn't run
        }

        Region region = plugin.getRegionManager().getRegionByLocation(loc);
        if (region == null) {
            return;
        }

        Player player = event.getPlayer();
        // New state is air (empty) — palette ID 0
        byte[] newBlockData = new byte[0];

        blockLogManager.logBreak(
                region.getId(),
                block.getX(), block.getY(), block.getZ(),
                block.getWorld().getName(),
                oldBlockData, newBlockData,
                player.getUniqueId(), player.getName()
        );
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onBlockExplodeCapture(BlockExplodeEvent event) {
        capture(event, event.blockList());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlockExplode(BlockExplodeEvent event) {
        logExplosion(event, event.isCancelled(), event.blockList(), "Explosion");
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onEntityExplodeCapture(EntityExplodeEvent event) {
        capture(event, event.blockList());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityExplode(EntityExplodeEvent event) {
        logExplosion(event, event.isCancelled(), event.blockList(), event.getEntity().getType().name());
    }

    private void capture(Event explosion, List<Block> blocks) {
        if (!blockLogManager.isReady()) return;
        Map<Block, byte[]> states = new HashMap<>();
        for (Block block : blocks) {
            if (plugin.getRegionManager().getRegionByLocation(block.getLocation()) != null) {
                states.put(block, BlockDataSerializer.serializeBlock(block));
            }
        }
        explosions.put(explosion, states);
    }

    /** Blocks that were protected after the capture are not in the list anymore, their states go away with the event. */
    private void logExplosion(Event explosion, boolean cancelled, List<Block> blocks, String causeName) {
        Map<Block, byte[]> states = explosions.remove(explosion);
        if (states == null || cancelled) {
            return;
        }
        for (Block block : blocks) {
            byte[] oldBlockData = states.remove(block);
            Region region = oldBlockData == null ? null : plugin.getRegionManager().getRegionByLocation(block.getLocation());
            if (region != null) {
                blockLogManager.logExplosion(region.getId(), block.getX(), block.getY(), block.getZ(), block.getWorld().getName(), oldBlockData, causeName);
            }
        }
    }

    // ========================
    // Cancellation cleanup
    // ========================

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    public void onBlockPlaceCancelled(BlockPlaceEvent event) {
        if (event.isCancelled()) {
            pendingOldStates.remove(event.getBlock().getLocation());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    public void onBlockBreakCancelled(BlockBreakEvent event) {
        if (event.isCancelled()) {
            pendingOldStates.remove(event.getBlock().getLocation());
        }
    }
}

package de.erethon.factions.region.protection;

import de.erethon.factions.Factions;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.player.FPlayer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.entity.minecart.HopperMinecart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Players cannot craft or place hoppers and hopper minecarts, so nobody builds automatic farms. Those that are part of
 * a build stay, but move nothing.
 */
public class NoHoppers implements Listener {

    private final Factions plugin;

    public NoHoppers(@NotNull Factions plugin) {
        this.plugin = plugin;
        Bukkit.removeRecipe(NamespacedKey.minecraft("hopper"));
        Bukkit.removeRecipe(NamespacedKey.minecraft("hopper_minecart"));
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (event.getBlockPlaced().getType() == Material.HOPPER && !mayPlace(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(EntityPlaceEvent event) {
        if (event.getEntity() instanceof HopperMinecart && !mayPlace(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) {
        if (event.getItem().getType() == Material.HOPPER_MINECART && event.getBlock().getType() == Material.DISPENSER) {
            event.setCancelled(true);
        }
    }

    private boolean mayPlace(@Nullable Player player) {
        FPlayer fPlayer = player == null ? null : plugin.getFPlayerCache().getByPlayer(player);
        if (fPlayer == null) {
            return false;
        }
        if (fPlayer.isBypassRaw()) {
            return true;
        }
        fPlayer.sendActionBarMessage(FMessage.PROTECTION_NO_HOPPERS.message());
        return false;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onMove(InventoryMoveItemEvent event) {
        if (event.getInitiator().getType() == InventoryType.HOPPER) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPickup(InventoryPickupItemEvent event) {
        event.setCancelled(true); // Only hoppers and their minecarts do this
    }
}

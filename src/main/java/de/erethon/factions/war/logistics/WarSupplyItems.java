package de.erethon.factions.war.logistics;

import de.erethon.factions.war.hud.WarIcon;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.war.WarUpgradeConfig;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.HItemStack;
import net.kyori.adventure.text.Component;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

/** Crafted supplies go into the war chest when a player uses them on land of the alliance. */
public class WarSupplyItems implements Listener {

    private final Factions plugin;

    public WarSupplyItems(@NotNull Factions plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent event) {
        ItemStack item = event.getItem();
        if (!event.getAction().isRightClick() || event.getHand() != EquipmentSlot.HAND || item == null || event.useItemInHand() == Event.Result.DENY) {
            return;
        }
        HItemStack stack = Hephaestus.getStack(item);
        int supplies = stack == null || stack.getItem() == null ? 0 : stack.getItem().getWarSupplies();
        if (supplies <= 0) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        Alliance alliance = fPlayer == null ? null : fPlayer.getAlliance();
        if (alliance == null || fPlayer.getCurrentRegion() == null || fPlayer.getCurrentRegion().getAlliance() != alliance) {
            plugin.getWarHud().notice(player, WarIcon.CART, FMessage.WAR_CHEST_OWN_LAND.message());
            return;
        }
        int dailyCap = plugin.getLogisticsConfig().getWarChestDailyPlayerCap();
        int allowed = fPlayer.takeWarSupplyAllowance(supplies, dailyCap);
        // The item is only used up when all of it counts
        int added = allowed < supplies || alliance.getWarChest().getRoom(null) < supplies ? 0 : alliance.getWarChest().add(null, supplies);
        fPlayer.refundWarSupplyAllowance(allowed - added);
        if (added == 0) {
            plugin.getWarHud().notice(player, WarIcon.CART, allowed < supplies ? FMessage.WAR_CHEST_DAILY_CAP.message(String.valueOf(dailyCap)) : FMessage.WAR_CHEST_FULL.message());
            return;
        }
        item.subtract();
        alliance.saveData();
        player.playSound(player.getLocation(), Sound.BLOCK_BARREL_CLOSE, 0.7f, 1);
        plugin.getWarHud().notice(player, WarIcon.CART, FMessage.WAR_CHEST_SUPPLIED.message(Component.text(added), Component.text(WarUpgradeConfig.SUPPLIES), Component.text(alliance.getName())));
    }
}

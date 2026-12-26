package de.erethon.factions.building;

import de.erethon.factions.Factions;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.ClaimableRegion;
import de.erethon.factions.region.Region;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class BuildSitePlacer implements Listener {

    /** How far away a block can be aimed at, for the preview and for placing. */
    private static final int RANGE = 16;
    private static final Map<UUID, BuildSitePlacer> ACTIVE = new HashMap<>();

    private final Building building;
    private final FPlayer player;
    private final Faction faction;

    /**
     * Starts place mode. The player may stand anywhere: the preview shows if the building fits where they aim,
     * and a click only places it if every requirement is met there.
     */
    public BuildSitePlacer(Building building, FPlayer player, Faction faction) {
        this.building = building;
        this.player = player;
        this.faction = faction;
        if (building == null || faction == null || player.getPlayer() == null) {
            return;
        }
        BuildSitePlacer previous = ACTIVE.put(player.getUniqueId(), this);
        if (previous != null) HandlerList.unregisterAll(previous); // Or one click would place and pay for both
        Bukkit.getPluginManager().registerEvents(this, Factions.get());
        player.getPlayer().showTitle(Title.title(Component.empty(), Component.translatable("factions.building.place.title")));
        player.getPlayer().sendActionBar(Component.translatable("factions.building.place.actionbar.hint"));
    }

    private void stop() {
        HandlerList.unregisterAll(this);
        ACTIVE.remove(player.getUniqueId(), this);
    }

    @EventHandler
    private void onMove(PlayerMoveEvent event) {
        if (!event.getPlayer().equals(player.getPlayer())) {
            return;
        }
        Block targetBlock = event.getPlayer().getTargetBlockExact(RANGE);
        if (targetBlock == null) return;
        Set<RequirementFail> fails = building.checkRequirements(player.getPlayer(), faction, targetBlock.getLocation());
        boolean isAllowed = fails.isEmpty();
        building.displayFrame(player.getPlayer(), targetBlock.getLocation(), isAllowed);
        event.getPlayer().sendActionBar(isAllowed
                ? Component.translatable("factions.building.place.actionbar.allowed")
                : Component.translatable("factions.building.place.actionbar.blocked",
                        // The first one is the root of the others: outside the own region, nearly everything fails.
                        Component.translatable("factions.rhea.blocked_" + Collections.min(fails).name().toLowerCase(Locale.ROOT))));
    }

    @EventHandler
    private void onInteract(PlayerInteractEvent event) {
        if (!event.getPlayer().equals(player.getPlayer())) {
            return;
        }
        if (event.getHand() == EquipmentSlot.OFF_HAND) {
            return;
        }
        // The preview reaches further than the player's arm, so a click there arrives as a click into the air
        Block target = event.getClickedBlock() != null ? event.getClickedBlock() : event.getPlayer().getTargetBlockExact(RANGE);
        if (target == null) {
            return;
        }
        event.setCancelled(true);
        if (event.getAction().isLeftClick()) { // Confirmed placement
            if (!building.checkRequirements(player.getPlayer(), faction, target.getLocation()).isEmpty()) {
                player.sendMessage(Component.translatable("factions.building.place.requirements"));
                for (RequirementFail fail : building.checkRequirements(player.getPlayer(), faction, target.getLocation())) {
                    player.sendMessage(Component.translatable(fail.getTranslationKey()));
                }
                return;
            }
            Region rg = player.getCurrentRegion(); // Just in case the player moved
            Faction faction = player.getFaction(); // Maybe someone leaves while trying to place a building
            if (rg == null || faction == null || faction != this.faction || (!(rg instanceof ClaimableRegion claimableRegion))) {
                player.sendMessage(Component.translatable("factions.building.place.cancelled"));
                return;
            }
            building.build(event.getPlayer(), faction, claimableRegion, target.getLocation());
            stop();
        }
        if (event.getAction().isRightClick()) { // Cancelled placement
            player.sendMessage(Component.translatable("factions.building.place.cancelled"));
            stop();
        }
    }

    @EventHandler(ignoreCancelled = true)
    private void onDeath(PlayerDeathEvent event) {
        if (event.getEntity().equals(player.getPlayer())) {
            player.sendMessage(Component.translatable("factions.building.place.cancelled"));
            stop();
        }
    }

    @EventHandler
    private void onTeleport(PlayerTeleportEvent event) {
        if (event.getPlayer().equals(player.getPlayer())) {
            player.sendMessage(Component.translatable("factions.building.place.cancelled"));
            stop();
        }
    }

    @EventHandler
    private void onQuit(PlayerQuitEvent event) {
        if (event.getPlayer().equals(player.getPlayer())) {
            stop();
        }
    }
}

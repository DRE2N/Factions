package de.erethon.factions.region.protection;

import de.erethon.hecate.hint.Hint;
import de.erethon.hecate.hint.Hints;
import de.erethon.factions.Factions;
import de.erethon.factions.building.BuildSite;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.entity.Relation;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.ClaimableRegion;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionType;
import de.erethon.factions.region.RegionStructure;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.war.structure.WarCastleStructure;
import net.kyori.adventure.util.TriState;
import org.bukkit.Chunk;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;

import java.util.List;

/**
 * @author Fyreum
 */
public class BlockProtectionListener implements Listener {

    final Factions plugin = Factions.get();

    @EventHandler(ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (cancelIfBuildingContainer(event, event.getPlayer(), event.getBlock())) {
            return;
        }
        forbidIfInProtectedTerritory(event, event.getPlayer(), event.getBlock(), FMessage.PROTECTION_CANNOT_DESTROY_FACTION);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockBreak(BlockPlaceEvent event) {
        forbidIfInProtectedTerritory(event, event.getPlayer(), event.getBlock(), FMessage.PROTECTION_CANNOT_BUILD_FACTION);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockIgnite(BlockIgniteEvent event) {
        forbidIfInProtectedTerritory(event, event.getPlayer(), event.getBlock(), FMessage.PROTECTION_CANNOT_BUILD_FACTION);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockBreak(PlayerBucketFillEvent event) {
        forbidIfInProtectedTerritory(event, event.getPlayer(), event.getBlock(), FMessage.PROTECTION_CANNOT_DESTROY_FACTION);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockBreak(PlayerBucketEmptyEvent event) {
        forbidIfInProtectedTerritory(event, event.getPlayer(), event.getBlock(), FMessage.PROTECTION_CANNOT_BUILD_FACTION);
    }

    /** Nothing may blow up what towns have built. War regions have rules of their own. */
    private boolean isSafeFromExplosions(Block block) {
        Region region = plugin.getRegionManager().getRegionByChunk(block.getChunk());
        return region instanceof ClaimableRegion && region.isOwned() || getContainerSite(block) != null;
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(this::isSafeFromExplosions);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(this::isSafeFromExplosions);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        if (event.getBlocks().stream().anyMatch(block -> getContainerSite(block) != null)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        if (event.getBlocks().stream().anyMatch(block -> getContainerSite(block) != null)) {
            event.setCancelled(true);
        }
    }

    private void forbidIfInProtectedTerritory(Cancellable event, Player player, Block block, FMessage message) {
        if (player == null) { // Some events don't always have a player, such as the BlockIgniteEvent.
            return;
        }
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        if (fPlayer.isBypassRaw()) {
            doBuildingChecks(player, block, event);
            return;
        }
        if (plugin.getWinnersQuarter() != null && plugin.getWinnersQuarter().contains(block)) {
            if (plugin.getWinnersQuarter().mayBuild(fPlayer)) {
                doBuildingChecks(player, block, event);
            } else {
                event.setCancelled(true);
                fPlayer.sendActionBarMessage(net.kyori.adventure.text.Component.translatable("factions.quarter.protected",
                        "Only the emperor's alliance may build in this quarter."));
            }
            return;
        }
        Region region = plugin.getRegionManager().getRegionByChunk(block.getChunk());
        if (region == null) {
            return;
        }
        callEventForAllBuildingsInRegion(region, fPlayer, event);
        List<RegionStructure> structures = region instanceof WarRegion wr ? wr.getStructuresAt(block.getLocation()) : List.of();
        TriState state = TriState.NOT_SET;
        // A single structure that forbids it is enough, such as a gate in a castle
        for (RegionStructure structure : structures) {
            if (state == TriState.FALSE) {
                break;
            }
            TriState answer = event instanceof BlockPlaceEvent ? structure.canPlace(fPlayer, block) : structure.canBuild(fPlayer, block);
            if (answer != TriState.NOT_SET) {
                state = answer;
            }
        }
        if (state == TriState.TRUE) {
            doBuildingChecks(player, block, event);
            return;
        }
        if (structures.stream().anyMatch(structure -> structure instanceof WarCastleStructure castle && castle.mayBuild(fPlayer))) {
            // Builders already know why
            event.setCancelled(true);
            return;
        }
        if (region instanceof WarRegion) {
            cancel(event, fPlayer, region, message);
            return;
        }
        if (state == TriState.FALSE || !region.getType().isAllowsBuilding() ||
                (region.getType() == RegionType.WAR_ZONE && plugin.getCurrentWarPhase().isAllowPvP())) { // Can only build during peace.
            cancel(event, fPlayer, region, message);
            return;
        }
        Relation relation = fPlayer.getRelation(region);
        if (!relation.canBuild()) {
            cancel(event, fPlayer, region, message);
        } else {
            doBuildingChecks(player, block, event);
        }
    }

    private void cancel(Cancellable event, FPlayer fPlayer, Region region, FMessage message) {
        event.setCancelled(true);
        fPlayer.sendActionBarMessage(message.message(region.getDisplayOwner()));
        Hints.show(fPlayer.getPlayer(), Hint.PROTECTED_LAND);
    }

    private boolean cancelIfBuildingContainer(Cancellable event, Player player, Block block) {
        BuildSite site = getContainerSite(block);
        if (site == null) {
            return false;
        }
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        if (fPlayer.isBypassRaw()) {
            return false;
        }
        event.setCancelled(true);
        fPlayer.sendActionBarMessage(FMessage.BUILDING_CONTAINER_PROTECTED.message());
        return true;
    }

    private BuildSite getContainerSite(Block block) {
        for (BuildSite site : plugin.getBuildSiteCache().get(block.getChunk().getChunkKey())) {
            if (site.isContainerBlock(block)) {
                return site;
            }
        }
        return null;
    }

    private void doBuildingChecks(Player player, Block block, Cancellable event) {
        Chunk chunk = block.getChunk();
        if (plugin.getBuildSiteCache().get(chunk.getChunkKey()) == null) {
            return;
        }
        plugin.getBuildSiteCache().get(chunk.getChunkKey()).forEach(building -> {
            if (building.isInBuildSite(block.getLocation())) {
                if (event instanceof BlockPlaceEvent) {
                    building.blockPlaced(player, event);
                } else if (event instanceof BlockBreakEvent) {
                    building.blockBroken(player, event);
                }
            }
        });
    }

    private void callEventForAllBuildingsInRegion(Region region, FPlayer player, Cancellable cancellable) {
        if (!(region instanceof ClaimableRegion claimable)) {
            return;
        }
        // Idk about the performance of this, guess we're going to have to see. Not really another way if an effect wants to add/remove drops or something though.
        for (BuildSite site : claimable.getBuildSites()) {
            if (site.isInBuildSite(player.getPlayer().getLocation())) {
                if (cancellable instanceof BlockPlaceEvent place) {
                    site.onBlockPlaceInRegion(player, place.getBlock(), cancellable);
                } else if (cancellable instanceof BlockBreakEvent breakEvent) {
                    site.onBlockBreakInRegion(player, breakEvent.getBlock(), cancellable);
                }
            }
        }
    }
}

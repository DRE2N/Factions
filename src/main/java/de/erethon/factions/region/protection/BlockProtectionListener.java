package de.erethon.factions.region.protection;

import de.erethon.hecate.hint.Hint;
import de.erethon.hecate.hint.Hints;
import de.erethon.factions.Factions;
import de.erethon.factions.building.BuildSite;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.entity.Relation;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.ClaimableRegion;
import de.erethon.factions.region.LazyChunk;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionCache;
import de.erethon.factions.region.RegionType;
import de.erethon.factions.region.RegionStructure;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.war.structure.WarCastleStructure;
import net.kyori.adventure.util.TriState;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Directional;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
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
        if (event.getPlayer() == null) {
            BlockIgniteEvent.IgniteCause cause = event.getCause();
            if ((cause == BlockIgniteEvent.IgniteCause.SPREAD || cause == BlockIgniteEvent.IgniteCause.LAVA) && !isOpenLand(regionAt(event.getBlock()))) {
                event.setCancelled(true);
            }
            return;
        }
        forbidIfInProtectedTerritory(event, event.getPlayer(), event.getBlock(), FMessage.PROTECTION_CANNOT_BUILD_FACTION);
    }

    /** Fire neither spreads nor eats blocks in towns and on land nobody may build on. */
    @EventHandler(ignoreCancelled = true)
    public void onFireSpread(BlockSpreadEvent event) {
        if (event.getNewState().getType() == Material.FIRE && !isOpenLand(regionAt(event.getBlock()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockBurn(BlockBurnEvent event) {
        if (!isOpenLand(regionAt(event.getBlock()))) {
            event.setCancelled(true);
        }
    }

    /** Lava and water stop at the border of a town they do not come from, and of land nobody may build on. */
    @EventHandler(ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        if (crossesBorder(event.getBlock(), event.getToBlock())) {
            event.setCancelled(true);
        }
    }

    /** Droppers only throw items, dispensers place, burn, cut and pour. */
    @EventHandler(ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) {
        Block block = event.getBlock();
        if (block.getType() == Material.DISPENSER && block.getBlockData() instanceof Directional directional
                && crossesBorder(block, block.getRelative(directional.getFacing()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockBreak(PlayerBucketFillEvent event) {
        forbidIfInProtectedTerritory(event, event.getPlayer(), event.getBlock(), FMessage.PROTECTION_CANNOT_DESTROY_FACTION);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockBreak(PlayerBucketEmptyEvent event) {
        forbidIfInProtectedTerritory(event, event.getPlayer(), event.getBlock(), FMessage.PROTECTION_CANNOT_BUILD_FACTION);
    }

    /** Nothing may blow up what towns have built, or land nobody may build on. War regions have rules of their own. */
    private boolean isSafeFromExplosions(Block block) {
        Region region = plugin.getRegionManager().getRegionByChunk(block.getChunk());
        return region instanceof ClaimableRegion && region.isOwned()
                || region != null && !(region instanceof WarRegion) && !region.getType().isAllowsBuilding()
                || getContainerSite(block) != null;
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
            return;
        }
        // The head itself reaches one block further, even when it moves nothing
        if (crossesBorder(event.getBlock(), event.getBlock().getRelative(event.getDirection()))
                || movesAcrossBorder(event.getBlock(), event.getBlocks(), event.getDirection())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        if (event.getBlocks().stream().anyMatch(block -> getContainerSite(block) != null)) {
            event.setCancelled(true);
            return;
        }
        if (movesAcrossBorder(event.getBlock(), event.getBlocks(), event.getDirection())) {
            event.setCancelled(true);
        }
    }

    /* Borders: what starts on one side must not change the other without a player who answers for it */

    private Region regionAt(Block block) {
        return regionAt(block.getWorld(), block.getX() >> 4, block.getZ() >> 4);
    }

    private Region regionAt(World world, int chunkX, int chunkZ) {
        RegionCache cache = plugin.getRegionManager().getCache(world);
        return cache != null ? cache.getByChunk(new LazyChunk(chunkX, chunkZ)) : null;
    }

    /** Open land: no town and free to build on, so nothing here is guarded against its surroundings. */
    private static boolean isOpenLand(Region region) {
        return region == null || !region.isOwned() && region.getType().isAllowsBuilding();
    }

    /** Whether land is closed to what starts in the other region: a town of another faction, or land nobody may build on. */
    private static boolean isClosedTo(Region target, Region source) {
        return target != source && !isOpenLand(target)
                && (!target.getType().isAllowsBuilding() || source == null || source.getOwner() != target.getOwner());
    }

    private boolean crossesBorder(Block from, Block to) {
        int chunkX = to.getX() >> 4, chunkZ = to.getZ() >> 4;
        if (chunkX == from.getX() >> 4 && chunkZ == from.getZ() >> 4) {
            return false; // Regions are made of whole chunks
        }
        Region target = regionAt(to.getWorld(), chunkX, chunkZ);
        return !isOpenLand(target) && isClosedTo(target, regionAt(from));
    }

    /** Checks where the moved blocks are and where they end up. Both must be the piston's side of a border. */
    private boolean movesAcrossBorder(Block piston, List<Block> blocks, BlockFace direction) {
        long home = Chunk.getChunkKey(piston.getX() >> 4, piston.getZ() >> 4);
        long checked = home; // The last other chunk that turned out fine, a piston rarely reaches more than one
        Region source = null;
        boolean sourceKnown = false;
        for (Block block : blocks) {
            for (int step = 0; step <= 1; step++) {
                int chunkX = (block.getX() + step * direction.getModX()) >> 4;
                int chunkZ = (block.getZ() + step * direction.getModZ()) >> 4;
                long key = Chunk.getChunkKey(chunkX, chunkZ);
                if (key == home || key == checked) {
                    continue;
                }
                Region target = regionAt(piston.getWorld(), chunkX, chunkZ);
                if (!isOpenLand(target)) {
                    if (!sourceKnown) {
                        source = regionAt(piston);
                        sourceKnown = true;
                    }
                    if (isClosedTo(target, source)) {
                        return true;
                    }
                }
                checked = key;
            }
        }
        return false;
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
        if (!Relation.canBuildOn(fPlayer, region)) {
            cancel(event, fPlayer, region, message);
        } else {
            doBuildingChecks(player, block, event);
        }
    }

    private void cancel(Cancellable event, FPlayer fPlayer, Region region, FMessage message) {
        event.setCancelled(true);
        fPlayer.sendActionBarMessage(message.message(region.displayOwner()));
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
        for (BuildSite site : plugin.getBuildSiteCache().get(block.getWorld(), Chunk.getChunkKey(block.getX() >> 4, block.getZ() >> 4))) {
            if (site.isContainerBlock(block)) {
                return site;
            }
        }
        return null;
    }

    private void doBuildingChecks(Player player, Block block, Cancellable event) {
        plugin.getBuildSiteCache().get(block.getWorld(), Chunk.getChunkKey(block.getX() >> 4, block.getZ() >> 4)).forEach(building -> {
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

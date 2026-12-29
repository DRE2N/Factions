package de.erethon.factions.war.structure;

import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionCache;
import de.erethon.factions.region.RegionType;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.war.WarPhase;
import io.papermc.paper.event.player.PlayerFailMoveEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.RayTraceResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Runs all war structures and turns what players do into damage to them. */
public final class WarObjectives implements Listener {

    static final NamespacedKey CRYSTAL_KEY = new NamespacedKey(Factions.get(), "war_crystal");

    private static final int SAVE_SECONDS = 30;
    private static final double REACH = 5;
    private static final int FUSE_TICKS = 80;
    private static final double BLAST_RADIUS = 3;

    private final Factions plugin;
    private final Map<UUID, Long> lastExplosives = new HashMap<>();
    private int seconds;

    public WarObjectives(@NotNull Factions plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20, 20);
    }

    private void tick() {
        Map<Region, List<FPlayer>> fighters = new HashMap<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
            if (fPlayer != null && fPlayer.getWarAlliance() != null && fPlayer.getCurrentRegion() instanceof WarRegion region && !player.isDead()
                    && (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE)) {
                fighters.computeIfAbsent(region, key -> new ArrayList<>()).add(fPlayer);
            }
        }
        boolean save = ++seconds % SAVE_SECONDS == 0;
        forEach((region, structure) -> {
            structure.tick(fighters.getOrDefault(region, List.of()), isOpen(region));
            if (save) {
                structure.saveIfChanged();
            }
        });
    }

    private interface Visitor {
        void visit(WarRegion region, WarStructure structure);
    }

    private void forEach(Visitor visitor) {
        for (RegionCache cache : plugin.getRegionManager()) {
            for (Region region : cache) {
                if (!(region instanceof WarRegion warRegion)) {
                    continue;
                }
                for (WarStructure structure : List.copyOf(warRegion.getStructures(WarStructure.class).values())) {
                    try {
                        visitor.visit(warRegion, structure);
                    } catch (RuntimeException e) {
                        // One broken objective must not stop the war
                        plugin.getLogger().log(java.util.logging.Level.SEVERE, "Problem with " + structure.getName() + " in region " + warRegion.getId(), e);
                    }
                }
            }
        }
    }

    public void shutdown() {
        forEach((region, structure) -> {
            structure.hide();
            structure.saveIfChanged();
        });
    }

    /** @return whether the region can be attacked right now */
    public boolean isOpen(@NotNull WarRegion region) {
        WarPhase phase = plugin.getCurrentWarPhase();
        return phase.isAllowCapture() && (region.getType() != RegionType.CAPITAL || phase.isOpenCapital());
    }

    private boolean canAttack(FPlayer fPlayer, WarRegion region) {
        Alliance alliance = fPlayer.getWarAlliance();
        return alliance != null && alliance != region.getAlliance() && isOpen(region) && !region.getRegionalWarTracker().isProtected();
    }

    private @Nullable WarRegion regionAt(Location location) {
        return plugin.getRegionManager().getRegionByLocation(location) instanceof WarRegion region ? region : null;
    }

    private static @Nullable GateWarStructure gateAt(@Nullable WarRegion region, Block block) {
        if (region == null) {
            return null;
        }
        return region.getStructures(GateWarStructure.class).values().stream().filter(gate -> gate.contains(block)).findFirst().orElse(null);
    }

    /* Attacks */

    @EventHandler
    private void onSwing(PlayerAnimationEvent event) {
        if (event.getAnimationType() != PlayerAnimationType.ARM_SWING) {
            return;
        }
        Player player = event.getPlayer();
        WarRegion region = regionAt(player.getLocation());
        if (region == null || !plugin.getCurrentWarPhase().isAllowCapture()) {
            return;
        }
        Location eyes = player.getEyeLocation();
        RayTraceResult block = player.getWorld().rayTraceBlocks(eyes, eyes.getDirection(), REACH, FluidCollisionMode.NEVER, true);
        for (CrystalWarStructure crystal : region.getStructures(CrystalWarStructure.class).values()) {
            RayTraceResult result = crystal.isDepleted() ? null : crystal.getBoundingBox().rayTrace(eyes.toVector(), eyes.getDirection(), REACH);
            if (result != null && (block == null || result.getHitPosition().distanceSquared(eyes.toVector()) < block.getHitPosition().distanceSquared(eyes.toVector()))) {
                hit(player, region, crystal);
                return;
            }
        }
        GateWarStructure gate = block == null || block.getHitBlock() == null ? null : gateAt(region, block.getHitBlock());
        if (gate != null) {
            hit(player, region, gate);
        }
    }

    @EventHandler(ignoreCancelled = true)
    private void onProjectile(ProjectileHitEvent event) {
        if (!(event.getEntity().getShooter() instanceof Player player)) {
            return;
        }
        WarRegion region = regionAt(event.getEntity().getLocation());
        if (region == null) {
            return;
        }
        if (event.getHitBlock() != null) {
            GateWarStructure gate = gateAt(region, event.getHitBlock());
            if (gate != null) {
                hit(player, region, gate);
            }
        } else if (event.getHitEntity() != null) {
            CrystalWarStructure crystal = crystalOf(region, event.getHitEntity());
            if (crystal != null) {
                hit(player, region, crystal);
            }
        }
    }

    private void hit(Player player, WarRegion region, SiegeTarget target) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        if (canAttack(fPlayer, region)) {
            target.damage(target.getHitClock().hit(player.getUniqueId(), System.currentTimeMillis()), fPlayer);
        }
    }

    private @Nullable CrystalWarStructure crystalOf(WarRegion region, Entity entity) {
        String name = entity.getPersistentDataContainer().get(CRYSTAL_KEY, PersistentDataType.STRING);
        return name == null ? null : region.getStructure(name, CrystalWarStructure.class);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    private void onDamage(EntityDamageEvent event) {
        if (event.getEntity().getPersistentDataContainer().has(CRYSTAL_KEY)) {
            event.setCancelled(true);
            return;
        }
        // Owners stand in the blocks of their gate as far as the server knows
        if (event.getCause() == EntityDamageEvent.DamageCause.SUFFOCATION && event.getEntity() instanceof Player player
                && gateAt(regionAt(player.getLocation()), player.getEyeLocation().getBlock()) != null) {
            event.setCancelled(true);
        }
    }

    /* Explosives */

    /** Nobody can place blocks in a war region, so a charge is lit right where it is put down. */
    @EventHandler
    private void onExplosive(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND || event.getItem() == null
                || event.getItem().getType() != Material.TNT || event.getClickedBlock() == null) {
            return;
        }
        Player player = event.getPlayer();
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        Block block = event.getClickedBlock().getRelative(event.getBlockFace());
        WarRegion region = regionAt(block.getLocation());
        if (region == null || fPlayer.isBypassRaw()) {
            return;
        }
        event.setCancelled(true);
        boolean inReach = region.getStructures(WarCastleStructure.class).values().stream().anyMatch(castle -> castle.isInReach(block))
                || region.getStructures(GateWarStructure.class).values().stream().anyMatch(gate -> gate.getBox().expand(REACH).contains(block.getLocation().toVector()));
        if (!inReach || !block.isPassable() || !canAttack(fPlayer, region)) {
            fPlayer.sendActionBarMessage(Component.translatable("factions.war.explosive.notHere"));
            return;
        }
        long wait = lastExplosives.getOrDefault(player.getUniqueId(), 0L) + plugin.getObjectiveConfig().explosiveCooldownMillis() - System.currentTimeMillis();
        if (wait > 0) {
            fPlayer.sendActionBarMessage(Component.translatable("factions.war.explosive.wait", Component.text(Math.ceilDiv(wait, 1000L))));
            return;
        }
        lastExplosives.put(player.getUniqueId(), System.currentTimeMillis());
        event.getItem().subtract();
        block.getWorld().spawn(block.getLocation().add(0.5, 0, 0.5), TNTPrimed.class, tnt -> {
            tnt.setFuseTicks(FUSE_TICKS);
            tnt.setSource(player);
        });
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    private void onExplode(EntityExplodeEvent event) {
        boolean attack = event.getEntity() instanceof TNTPrimed tnt && tnt.getSource() instanceof Player player
                && regionAt(event.getLocation()) instanceof WarRegion region && canAttack(plugin.getFPlayerCache().getByPlayer(player), region);
        if (explode(event.getLocation(), event.blockList(), attack)) {
            event.setYield(0);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    private void onExplode(BlockExplodeEvent event) {
        if (explode(event.getBlock().getLocation(), event.blockList(), false)) {
            event.setYield(0);
        }
    }

    /** Only castle walls break in war regions, and only to charges of attackers. Gates take damage instead. */
    private boolean explode(Location center, List<Block> blocks, boolean attack) {
        WarRegion attacked = attack ? regionAt(center) : null;
        if (attacked != null) {
            // Some gates are too strong for the explosion to reach their blocks
            attacked.getStructures(GateWarStructure.class).values().stream().filter(gate -> gate.getBox().expand(BLAST_RADIUS).contains(center.toVector()))
                    .forEach(gate -> gate.damage(plugin.getObjectiveConfig().explosiveGateDamage()));
        }
        boolean[] inWarRegion = new boolean[1];
        blocks.removeIf(block -> {
            WarRegion region = regionAt(block.getLocation());
            if (region == null) {
                return false;
            }
            inWarRegion[0] = true;
            if (region != attacked || gateAt(region, block) != null) {
                return true;
            }
            return region.getStructures(WarCastleStructure.class).values().stream()
                    .filter(castle -> castle.containsPosition(block.getX(), block.getY(), block.getZ()))
                    .findFirst().map(castle -> !castle.breakBlock(block)).orElse(true);
        });
        return inWarRegion[0];
    }

    @EventHandler(ignoreCancelled = true)
    private void onBurn(BlockBurnEvent event) {
        if (regionAt(event.getBlock().getLocation()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    private void onBuild(BlockPlaceEvent event) {
        WarRegion region = regionAt(event.getBlock().getLocation());
        if (region != null) {
            region.getStructuresAt(event.getBlock().getLocation(), WarCastleStructure.class).forEach(castle -> castle.onBuild(event.getBlock()));
        }
    }

    /* Gates */

    /** The server sees a closed gate where its owners see an open one. */
    @EventHandler
    private void onPass(PlayerFailMoveEvent event) {
        if (event.getFailReason() != PlayerFailMoveEvent.FailReason.CLIPPED_INTO_BLOCK && event.getFailReason() != PlayerFailMoveEvent.FailReason.MOVED_WRONGLY) {
            return;
        }
        WarRegion region = regionAt(event.getTo());
        if (region == null) {
            return;
        }
        for (GateWarStructure gate : region.getStructures(GateWarStructure.class).values()) {
            if (gate.letsThrough(event.getPlayer(), event.getFrom(), event.getTo())) {
                event.setAllowed(true);
                event.setLogWarning(false);
                return;
            }
        }
    }

    /* Charges */

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    private void onDeath(PlayerDeathEvent event) {
        loseCharge(event.getPlayer());
    }

    @EventHandler
    private void onQuit(PlayerQuitEvent event) {
        loseCharge(event.getPlayer());
        lastExplosives.remove(event.getPlayer().getUniqueId());
        forEach((region, structure) -> {
            if (structure instanceof GateWarStructure gate) {
                gate.forget(event.getPlayer());
            }
        });
    }

    @EventHandler
    private void onLeave(de.erethon.factions.event.FPlayerCrossRegionEvent event) {
        if (event.getOldRegion() instanceof WarRegion region) {
            region.getRegionalWarTracker().removeCrystalCarrier(event.getFPlayer().getPlayer());
        }
    }

    private void loseCharge(Player player) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        if (fPlayer != null && fPlayer.getCurrentRegion() instanceof WarRegion region) {
            region.getRegionalWarTracker().removeCrystalCarrier(player);
        }
    }
}

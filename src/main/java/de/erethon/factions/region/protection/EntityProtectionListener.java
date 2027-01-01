package de.erethon.factions.region.protection;

import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.building.BuildSite;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.entity.Relation;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionMode;
import de.erethon.factions.region.RegionStructure;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.util.FLogger;
import de.erethon.factions.war.entities.ObjectiveGuard;
import de.erethon.factions.war.entities.caravans.CaravanGuard;
import de.erethon.papyrus.entities.MobSpawnCategoryOverrideProvider;
import net.kyori.adventure.util.TriState;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.monster.Enemy;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTameEvent;
import org.bukkit.event.entity.LingeringPotionSplashEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerShearEntityEvent;
import org.bukkit.event.player.PlayerUnleashEntityEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;

import java.util.List;

/**
 * @author Fyreum
 */
public class EntityProtectionListener implements Listener {

    final Factions plugin = Factions.get();

    @EventHandler(ignoreCancelled = true)
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (plugin.getFConfig().isExcludedWorld(event.getDamager().getWorld())) {
            return;
        }
        Player attacker = getDamageSource(event.getDamager());
        if (attacker == null) {
            return;
        }
        Entity damaged = event.getEntity();
        FPlayer loggedOut = damaged instanceof Player ? null : plugin.getLoggedOutPlayers().getPlayerOf(damaged);
        if (loggedOut == null && !(damaged instanceof Player)) {
            forbidIfInProtectedTerritory(event, attacker, damaged, FMessage.PROTECTION_CANNOT_ATTACK_FACTION, FMessage.PROTECTION_CANNOT_DESTROY_FACTION);
            return;
        }
        FPlayer fAttacker = plugin.getFPlayerCache().getByPlayer(attacker);
        FPlayer fDefender = loggedOut != null ? loggedOut : plugin.getFPlayerCache().getByPlayer((Player) damaged);
        Region defenderRegion = plugin.getRegionManager().getRegionByLocation(damaged.getLocation());
        // The same answer decides what skills may do to a player besides damage.
        PlayerCombatRule.Verdict verdict = loggedOut != null ? PlayerCombatRule.judge(fAttacker, fDefender, defenderRegion)
                : PlayerCombatRule.judge(fAttacker, fDefender);
        if (verdict != PlayerCombatRule.Verdict.ALLOWED) {
            event.setCancelled(true);
            fAttacker.sendActionBarMessage((verdict == PlayerCombatRule.Verdict.WRONG_PHASE ? FMessage.PROTECTION_CANNOT_ATTACK_IN_CURRENT_PHASE
                    : FMessage.PROTECTION_CANNOT_ATTACK_PLAYER).message(fDefender.getDisplayMembership()));
            return;
        }
        // An arena is fair, whoever owns the land
        if (fAttacker.getRelation(fDefender) != Relation.ENEMY || damaged instanceof Player player && PlayerCombatRule.areArenaOpponents(attacker, player)) {
            return;
        }
        Alliance dAlliance = fDefender.getAlliance();
        if (defenderRegion == null || defenderRegion.getAlliance() != dAlliance) {
            return;
        }
        double damageReduction = defenderRegion.getDamageReduction();
        if (damageReduction <= 0) {
            return;
        }
        event.setDamage(Math.max(event.getDamage() * (1 - damageReduction), 0));
        FLogger.DEBUG.log("Reduced damage for '" + fAttacker.getLastName() + "' by " + damageReduction + " at: " + defenderRegion);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityTame(EntityTameEvent event) {
        if (event.getOwner() instanceof Player player) {
            forbidIfInProtectedTerritory(event, player, event.getEntity(), FMessage.PROTECTION_CANNOT_TAME_FACTION);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityDeath(EntityDeathEvent event) {
        // Don't need to do any protection here because that is already handled in the EntityDamageByEntityEvent
        Region region = plugin.getRegionManager().getRegionByChunk(event.getEntity().getChunk());
        if (region == null) {
            return;
        }
        Player killer = event.getEntity().getKiller();
        if (killer == null) {
            return;
        }
        FPlayer fKiller = plugin.getFPlayerCache().getByPlayer(killer);
        for (BuildSite site : plugin.getBuildSiteCache().get(event.getEntity().getWorld(), event.getEntity().getChunk().getChunkKey())) {
            site.onEntityDeath(fKiller, event);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHangingBreakByEntity(HangingBreakByEntityEvent event) {
        forbidIfInProtectedTerritory(event, getDamageSource(event.getRemover()), event.getEntity(), FMessage.PROTECTION_CANNOT_ATTACK_FACTION, FMessage.PROTECTION_CANNOT_DESTROY_FACTION);
    }

    @EventHandler(ignoreCancelled = true)
    public void onHangingPlace(HangingPlaceEvent event) {
        forbidIfInProtectedTerritory(event, event.getPlayer(), event.getEntity(), FMessage.PROTECTION_CANNOT_BUILD_FACTION);
    }

    @EventHandler(ignoreCancelled = true)
    public void onArmorStandManipulate(PlayerArmorStandManipulateEvent event) {
        forbidIfInProtectedTerritory(event, event.getPlayer(), event.getRightClicked(), FMessage.PROTECTION_CANNOT_EQUIP_FACTION);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerShearEntity(PlayerShearEntityEvent event) {
        forbidIfInProtectedTerritory(event, event.getPlayer(), event.getEntity(), FMessage.PROTECTION_CANNOT_SHEAR_FACTION);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerLeashEntity(PlayerLeashEntityEvent event) {
        forbidIfInProtectedTerritory(event, event.getPlayer(), event.getEntity(), FMessage.PROTECTION_CANNOT_LEASH_FACTION);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerUnLeashEntity(PlayerUnleashEntityEvent event) {
        forbidIfInProtectedTerritory(event, event.getPlayer(), event.getEntity(), FMessage.PROTECTION_CANNOT_UNLEASH_FACTION);
    }

    @EventHandler(ignoreCancelled = true)
    public void onVehicleDamage(VehicleDamageEvent event) {
        forbidIfInProtectedTerritory(event, getDamageSource(event.getAttacker()), event.getVehicle(), FMessage.PROTECTION_CANNOT_ATTACK_FACTION);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPotionSplash(PotionSplashEvent event) {
        if (event.getAffectedEntities().isEmpty()) {
            return;
        }
        if (!(event.getPotion().getShooter() instanceof Player player)) {
            return;
        }
        forbidIfInProtectedTerritory(event, player, event.getAffectedEntities().iterator().next(), FMessage.PROTECTION_CANNOT_SPLASH_POTION_FACTION);
    }

    @EventHandler(ignoreCancelled = true)
    public void onLingeringPotionSplash(LingeringPotionSplashEvent event) {
        if (event.getAreaEffectCloud().getSource() instanceof Player player) {
            forbidIfInProtectedTerritory(event, player, event.getAreaEffectCloud(), FMessage.PROTECTION_CANNOT_SPLASH_POTION_FACTION);
        }
    }

    private void forbidIfInProtectedTerritory(Cancellable event, Player attacker, Entity target, FMessage forbidMessage) {
        forbidIfInProtectedTerritory(event, attacker, target, forbidMessage, null);
    }

    private void forbidIfInProtectedTerritory(Cancellable event, Player attacker, Entity target, FMessage forbidMessage, FMessage livingForbidMessage) {
        if (attacker == null) {
            return;
        }
        FPlayer fAttacker = plugin.getFPlayerCache().getByPlayer(attacker);
        if (fAttacker.isBypassRaw()) {
            return;
        }
        Region region = plugin.getRegionManager().getRegionByChunk(target.getChunk());
        if (region == null) {
            return;
        }
        List<RegionStructure> structures = region instanceof WarRegion wr ? wr.getStructuresAt(target.getLocation()) : List.of();
        TriState structureState = TriState.NOT_SET;
        // The First structure that returns a state other than NOT_SET will be used.
        for (RegionStructure structure : structures) {
            structureState = structure.canAttack(fAttacker, target);
            if (structureState != TriState.NOT_SET) {
                break;
            }
        }
        if (structureState == TriState.TRUE) {
            return;
        }
        boolean living = target instanceof LivingEntity && target.getType() != EntityType.ARMOR_STAND;
        if (structureState == TriState.FALSE) {
            event.setCancelled(true);
            fAttacker.sendActionBarMessage((living && livingForbidMessage != null ? livingForbidMessage : forbidMessage).message(region.displayOwner()));
            return;
        }
        RegionMode mode = region.getMode();
        Relation relation = fAttacker.getRelation(region);

        if (living) {
            if (mode == RegionMode.SAFE_ZONE) {
                // fall through to cancel
            } else if (mode == RegionMode.PVP || mode == RegionMode.PVPVE) {
                return; // allow all PvE
            } else if (mode == RegionMode.PVE) {
                if (relation.canAttack()) {
                    return; // allow PvE if relation allows
                }
                // The relation protects what belongs to a town. Monsters belong to nobody, also on the land of one's own alliance.
                if (isMonster(target)) {
                    return;
                }
            }
        } else {
            if (region.getType().isAllowsBuilding() && Relation.canBuildOn(fAttacker, region)) {
                return;
            }
        }
        event.setCancelled(true);
        fAttacker.sendActionBarMessage((living && livingForbidMessage != null ? livingForbidMessage : forbidMessage).message(region.displayOwner()));
    }

    private static boolean isMonster(Entity target) {
        net.minecraft.world.entity.Entity handle = ((CraftEntity) target).getHandle();
        // Guards of objectives and caravans are for the enemy to fight
        if (handle instanceof ObjectiveGuard || handle instanceof CaravanGuard) {
            return false;
        }
        if (handle instanceof MobSpawnCategoryOverrideProvider custom) {
            return custom.getEffectiveMobCategory() == MobCategory.MONSTER;
        }
        return handle instanceof Enemy;
    }

    private Player getDamageSource(Entity damager) {
        if (damager instanceof Player player) {
            return player;
        } else if (damager instanceof Projectile projectile) {
            if (projectile.getShooter() instanceof Player player) {
                return player;
            }
        }
        return null;
    }

}
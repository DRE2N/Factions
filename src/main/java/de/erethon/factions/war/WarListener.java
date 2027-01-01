package de.erethon.factions.war;

import de.erethon.factions.war.hud.WarIcon;
import de.erethon.hecate.hint.Hint;
import de.erethon.hecate.hint.Hints;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.event.FPlayerCrossRegionEvent;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.WarRegion;
import net.kyori.adventure.text.Component;
import net.minecraft.world.damagesource.CombatEntry;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.bukkit.Location;
import org.bukkit.GameMode;
import org.bukkit.craftbukkit.entity.CraftLivingEntity;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * @author Fyreum
 */
public class WarListener implements Listener {

    final Factions plugin = Factions.get();
    private final Map<UUID, PendingWarRespawn> pendingWarRespawns = new HashMap<>();
    private final KillHistory killHistory = new KillHistory();

    @EventHandler
    public void onPhaseChange(de.erethon.factions.event.WarPhaseChangeEvent event) {
        if (plugin.getWarCampaign() != null) {
            plugin.getWarCampaign().onPhaseChange(event.getOldPhase().isAllowCapture(), event.getNewPhase().isAllowCapture());
        }
        if (event.getNewPhase().isAllowPvP()) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
                if (fPlayer != null) {
                    showWarHint(fPlayer, fPlayer.getCurrentRegion());
                }
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCrossRegion(FPlayerCrossRegionEvent event) {
        FPlayer fPlayer = event.getFPlayer();
        if (plugin.getCurrentWarPhase().isAllowPvP()) {
            showWarHint(fPlayer, event.getNewRegion());
        }
    }

    private void showWarHint(FPlayer fPlayer, Region region) {
        if (region != null && region.getType().isWarGround()) {
            Hints.show(fPlayer.getPlayer(), Hint.WAR);
        }
    }

    private boolean isSpectator(FPlayer fPlayer) {
        return fPlayer.getAlliance() == null || fPlayer.getPlayer().getGameMode() == GameMode.SPECTATOR;
    }

    @EventHandler(ignoreCancelled = true)
    public void onKill(PlayerDeathEvent event) {
        FPlayer fKilled = plugin.getFPlayerCache().getByPlayer(event.getPlayer());
        Region deathRegion = fKilled.getCurrentRegion();
        boolean late = plugin.getLoggedOutPlayers().isDyingLate(event.getPlayer());
        // Whatever killed them, nobody loses items to the war. That also goes for who was killed while logged out, even if the fight is over by now.
        if (late || War.isFoughtOver(deathRegion)) {
            prepareWarRespawn(event, fKilled);
        }
        if (!late) {
            creditKill(event.getPlayer(), fKilled, deathRegion);
        }
    }

    /**
     * Counts a kill for the killer, their helpers and the war.
     *
     * @param killed the player, or the body that stayed behind when they logged out
     */
    public void creditKill(org.bukkit.entity.LivingEntity killed, FPlayer fKilled, Region deathRegion) {
        LivingEntity sKilled = ((CraftLivingEntity) killed).getHandle();
        boolean warGround = deathRegion != null && deathRegion.getType().isWarGround();
        LivingEntity sKiller = sKilled.getKillCredit();
        if (sKiller == null || !(sKiller.getBukkitEntity() instanceof Player killer) || killer == killed) {
            return;
        }
        FPlayer fKiller = plugin.getFPlayerCache().getByPlayer(killer);
        // A mercenary fights for the alliance that hired them.
        Alliance killerSide = fKiller.getWarAlliance();
        if (warGround && (killerSide == null || killerSide == fKilled.getWarAlliance())) {
            return;
        }
        WarStats kdStats = fKilled.getWarStats();
        kdStats.deaths++;
        kdStats.killStreak = 0;
        WarStats krStats = fKiller.getWarStats();
        krStats.kills++;
        if (++krStats.killStreak > krStats.highestKillStreak) {
            krStats.highestKillStreak = krStats.killStreak;
        }
        countAssists(sKilled, killer);
        if (!warGround) {
            return;
        }
        plugin.getWarCampaign().award(fKiller, de.erethon.factions.war.campaign.TrackEvent.KILL);
        plugin.getWarCampaign().recordBattleKill(deathRegion.getName());
        boolean defense = deathRegion instanceof WarRegion ownRegion && killerSide == ownRegion.getAlliance();
        if (plugin.getCurrentWarPhase().isInfluencingScoring()) {
            ScoringConfig scoring = plugin.getScoringConfig();
            int earlier = killHistory.record(killer.getUniqueId(), fKilled.getUniqueId(), System.currentTimeMillis(), scoring.getRepeatVictimMinutes() * 60_000L);
            int killScore = defense ? scoring.getDefenseKillScore(earlier) : scoring.getKillScore(earlier);
            if (killScore > 0) {
                plugin.getWar().getScore().add(killerSide, killScore, defense ? WarScoreType.DEFENSE : WarScoreType.PLAYER_KILL);
            }
        }
        if (deathRegion instanceof WarRegion warRegion) {
            warRegion.getRegionalWarTracker().addKill(killerSide);
            if (defense) {
                warRegion.getRegionalWarTracker().addContribution(fKiller.getFaction(), "defense_kills", 1);
            }
        }
    }

    private void countAssists(LivingEntity killed, Player killer) {
        Set<Player> assistants = new HashSet<>();
        for (CombatEntry entry : killed.getCombatTracker().entries) {
            Entity attacker = entry.source().getEntity();
            if (attacker != null && attacker.getBukkitEntity() instanceof Player player && player != killer && player != killed.getBukkitEntity()) {
                assistants.add(player);
            }
        }
        for (Player assistant : assistants) {
            plugin.getFPlayerCache().getByPlayer(assistant).getWarStats().assists++;
        }
    }

    private void prepareWarRespawn(PlayerDeathEvent event, FPlayer fKilled) {
        event.setKeepInventory(true);
        event.setKeepLevel(true);
        event.getDrops().clear();
        event.setDroppedExp(0);
        Alliance alliance = fKilled.getWarAlliance();
        if (alliance == null) {
            return;
        }

        WarRegion waypointRegion = plugin.getWar().getNearestWaypoint(event.getPlayer().getLocation(), alliance);
        if (waypointRegion != null) {
            Location waypoint = waypointRegion.getRegionalWarTracker().getWaypointSpawn();
            if (waypoint != null) {
                pendingWarRespawns.put(event.getPlayer().getUniqueId(), new PendingWarRespawn(waypoint,
                        FMessage.WAR_RESPAWN_WAYPOINT.message(waypointRegion.getName()), waypointRegion));
                return;
            }
        }
        Faction faction = fKilled.getFaction();
        if (faction != null && faction.getOwnedFHome() != null) {
            pendingWarRespawns.put(event.getPlayer().getUniqueId(), new PendingWarRespawn(faction.getOwnedFHome(),
                    FMessage.WAR_RESPAWN_FACTION_HOME.message(), null));
        }
    }

    // After QuestsXL, which sends everyone to their own respawn point
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent event) {
        PendingWarRespawn pending = pendingWarRespawns.remove(event.getPlayer().getUniqueId());
        if (pending == null) {
            return;
        }
        event.setRespawnLocation(pending.location());
        plugin.getWarHud().notice(event.getPlayer(), WarIcon.SHIELD, pending.message());
        if (pending.waypointRegion() != null) {
            FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(event.getPlayer());
            pending.waypointRegion().getRegionalWarTracker().addContribution(fPlayer.getFaction(), "waypoint_uses_enabled", 1);
        }
    }

    private record PendingWarRespawn(Location location, Component message, WarRegion waypointRegion) {
    }
}

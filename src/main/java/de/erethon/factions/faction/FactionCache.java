package de.erethon.factions.faction;

import de.erethon.aergia.util.BroadcastUtil;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.building.BuildSite;
import de.erethon.factions.data.FConfig;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.data.db.dao.FStateDao;
import de.erethon.factions.economy.FEconomy;
import de.erethon.factions.entity.FEntityCache;
import de.erethon.factions.event.FPlayerFactionLeaveEvent;
import de.erethon.factions.event.FactionCreateEvent;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.ClaimableRegion;
import de.erethon.factions.region.Region;
import de.erethon.factions.util.FException;
import de.erethon.factions.util.FLogger;
import de.erethon.hecate.Hecate;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * @author Fyreum
 */
public class FactionCache extends FEntityCache<Faction> {

    final Factions plugin = Factions.get();

    private BukkitTask kickTask;
    /** Factions that are in the database but could not be loaded. Nothing that belongs to them may be given away. */
    private final Set<Integer> unreadable = ConcurrentHashMap.newKeySet();

    public FactionCache(@NotNull File folder) {
        super(folder, false);
    }

    @Override
    protected @Nullable Faction create(@NotNull File file) {
        try {
            return new Faction(file);
        } catch (NumberFormatException e) {
            FLogger.ERROR.log("Couldn't load faction file '" + file.getName() + "': Invalid ID");
            return null;
        }
    }

    public synchronized @NotNull Faction create(@NotNull FPlayer fPlayer, @NotNull ClaimableRegion coreRegion, @NotNull String name) throws FException {
        FException.throwIf(plugin.getFConfig().isNameForbidden(name), "Couldn't create faction: forbidden name", FMessage.ERROR_NAME_IS_FORBIDDEN, name);
        FException.throwIf(getByName(name) != null, "Couldn't create faction: name already in use", FMessage.ERROR_NAME_IN_USE, name);
        Faction faction = new Faction(fPlayer, coreRegion, generateId(), name, null);
        cache.put(faction.getId(), faction);
        faction.ensureEconomyAccount();
        fPlayer.setFaction(faction);
        fPlayer.setLastFactionJoinDate(System.currentTimeMillis());
        new FactionCreateEvent(faction, fPlayer).callEvent();
        BroadcastUtil.broadcast(FMessage.FACTION_INFO_CREATED.message(fPlayer.getLastName(), faction.getName()));
        return faction;
    }

    protected void removeFaction(@NotNull Faction faction) {
        cache.remove(faction.getId());
        plugin.getDatabaseManager().deleteFaction(faction.getId());
        for (Faction other : cache.values()) {
            other.forget(faction);
        }
    }

    /**
     * Returns an unused faction id.
     *
     * @return an unused faction id
     */
    public synchronized int generateId() {
        int id = plugin.getDatabaseManager().nextFactionId();
        while (getById(id) != null) {
            id++;
        }
        return id;
    }

    public void runKickTask() {
        if (kickTask != null) {
            kickTask.cancel();
        }
        kickTask = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::kickInactivePlayers, 200L, plugin.getFConfig().getInactiveKickTimer());
    }

    /**
     * Kick inactive players out of their faction and disband factions without other members left.
     */
    public void kickInactivePlayers() {
        for (Faction faction : cache.values()) {
            for (UUID uuid : List.copyOf(faction.getMembers().getUniqueIds())) {
                plugin.getFPlayerCache().getLastSeen(uuid); // So that the main thread does not have to read it later
            }
        }
        Hecate hecate = Hecate.getInstance();
        if (hecate == null) {
            FLogger.INFO.log("Hecate is not present, skipping inactive player kick");
            return;
        }
        FConfig fConfig = plugin.getFConfig();
        long now = System.currentTimeMillis();
        for (Faction faction : List.copyOf(cache.values())) {
            for (UUID uuid : List.copyOf(faction.getMembers().getUniqueIds())) {
                int days = faction.isAdmin(uuid) ? fConfig.getInactiveAdminKickDays() : fConfig.getInactiveKickDays();
                try {
                    if (isInactive(hecate.getDatabaseManager().getLastSeen(uuid), days, now)) {
                        Bukkit.getScheduler().runTask(plugin, () -> kickInactivePlayer(faction, uuid));
                    }
                } catch (RuntimeException e) {
                    FLogger.ERROR.log("Couldn't check when '" + uuid + "' was last online: " + e.getMessage());
                }
            }
        }
    }

    /** Nobody counts as inactive if it is unknown when they were online. */
    static boolean isInactive(long lastSeen, int days, long now) {
        return lastSeen > 0 && days > 0 && now - lastSeen >= TimeUnit.DAYS.toMillis(days);
    }

    private void kickInactivePlayer(@NotNull Faction faction, @NotNull UUID uuid) {
        if (getById(faction.getId()) != faction || !faction.getMembers().contains(uuid) || Bukkit.getPlayer(uuid) != null) {
            return; // Something changed since the check
        }
        FPlayer fPlayer = plugin.getFPlayerCache().getByUniqueId(uuid);
        if (fPlayer == null) {
            FLogger.ERROR.log("Couldn't kick inactive player '" + uuid + "': FPlayer is null");
            return;
        }
        if (fPlayer.isBypass()) {
            FLogger.FACTION.detail("Ignoring inactive player '" + fPlayer.getLastName() + "': Bypass permission");
            return;
        }
        faction.playerLeave(fPlayer, FPlayerFactionLeaveEvent.Reason.INACTIVE);
    }

    @Override
    public void loadAll() {
        cache.clear();
        unreadable.clear();
        for (FStateDao.EntityState row : plugin.getDatabaseManager().loadFactions()) {
            try {
                Faction faction = new Faction(row);
                cache.put(faction.getId(), faction);
            } catch (Exception e) {
                reportUnreadable(row.id(), row.name(), e);
            }
        }
        plugin.getBuildSiteCache().preload(() -> List.copyOf(cache.values()).forEach(faction -> {
            try {
                faction.load();
            } catch (Exception e) {
                cache.remove(faction.getId());
                reportUnreadable(faction.getId(), faction.getName(), e);
            }
        }));
        ensureEconomyAccounts();
        FLogger.INFO.log("Loaded " + cache.size() + " factions");
    }

    private void reportUnreadable(int id, String name, Exception e) {
        unreadable.add(id);
        plugin.getLogger().log(Level.SEVERE, "Faction " + id + " (" + name + ") could not be loaded. Its data in f_factions is kept, and it is back after a restart once that is repaired.", e);
    }

    public void ensureEconomyAccounts() {
        if (!plugin.hasEconomyProvider()) {
            return;
        }
        for (Faction faction : cache.values()) {
            faction.ensureEconomyAccount();
        }
        for (Alliance alliance : plugin.getAllianceCache()) {
            alliance.getFAccount().ensureAccount(FEconomy.TAX_CURRENCY);
        }
    }

    /* Getters */

    /** Whether every faction of the database was loaded. */
    public boolean isComplete() {
        return unreadable.isEmpty();
    }

    public boolean isUnreadable(int id) {
        return unreadable.contains(id);
    }

    public @Nullable BukkitTask getKickTask() {
        return kickTask;
    }
}

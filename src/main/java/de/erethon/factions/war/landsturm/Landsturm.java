package de.erethon.factions.war.landsturm;

import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.util.FLogger;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionStructure;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.war.RegionalWarTracker;
import de.erethon.factions.war.entities.ObjectiveGuard;
import io.papermc.paper.math.Position;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Raises militia guards at the objectives of a war region while its defenders are clearly outnumbered,
 * and dismisses them once the numbers even out or the fighting stops. Also ends mercenary contracts
 * when the war night is over. Militia standing at shutdown are written to a data file and raised again,
 * with the health they had, once the server is back and the fight is still going.
 */
public final class Landsturm {

    /** Saved militia older than this are dropped instead of restored. */
    private static final long RESTORE_WINDOW_MILLIS = 30 * 60 * 1000L;

    private record SavedGuard(int regionId, int allianceId, String post, double x, double y, double z, double healthFraction) {
    }

    private final Factions plugin;
    private final File dataFile;
    private final Map<Integer, List<ObjectiveGuard>> militia = new HashMap<>();
    private final List<SavedGuard> pendingRestore = new ArrayList<>();
    private LandsturmConfig config = LandsturmConfig.defaults();
    private BukkitTask task;

    public Landsturm(@NotNull Factions plugin, @NotNull File dataFile) {
        this.plugin = plugin;
        this.dataFile = dataFile;
        loadSaved();
    }

    public void apply(@NotNull LandsturmConfig config) {
        this.config = config;
        if (task != null) {
            task.cancel();
        }
        long period = config.checkSeconds() * 20L;
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, period, period);
        if (!config.enabled()) {
            dismissAll();
        }
    }

    public @NotNull LandsturmConfig getConfig() {
        return config;
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        saveMilitia();
        dismissAll();
    }

    private void tick() {
        boolean fighting = plugin.getCurrentWarPhase().isAllowPvP();
        Mercenaries mercenaries = plugin.getMercenaries();
        if (!fighting && mercenaries != null) {
            mercenaries.endAll();
        }
        if (!config.enabled() || !fighting) {
            pendingRestore.clear();
            dismissAll();
            return;
        }
        restoreSaved();
        Map<Region, Map<Alliance, Integer>> presence = countPresence();
        List<Integer> handled = new ArrayList<>();
        for (RegionalWarTracker tracker : plugin.getWar().getRegionsAtWar()) {
            if (!(tracker.getRegion() instanceof WarRegion region) || region.getAlliance() == null) {
                continue;
            }
            handled.add(region.getId());
            update(region, presence.getOrDefault(region, Map.of()));
        }
        militia.keySet().removeIf(id -> {
            if (handled.contains(id)) {
                return false;
            }
            militia.get(id).forEach(this::remove);
            return true;
        });
    }

    private Map<Region, Map<Alliance, Integer>> countPresence() {
        Map<Region, Map<Alliance, Integer>> presence = new HashMap<>();
        Mercenaries mercenaries = plugin.getMercenaries();
        for (Player player : Bukkit.getOnlinePlayers()) {
            FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
            if (fPlayer == null || fPlayer.getCurrentRegion() == null) {
                continue;
            }
            Alliance alliance = mercenaries != null ? mercenaries.getWarAlliance(fPlayer) : fPlayer.getAlliance();
            if (alliance == null) {
                continue;
            }
            presence.computeIfAbsent(fPlayer.getCurrentRegion(), r -> new HashMap<>()).merge(alliance, 1, Integer::sum);
        }
        return presence;
    }

    private void update(WarRegion region, Map<Alliance, Integer> presence) {
        Alliance owner = region.getAlliance();
        int defenders = presence.getOrDefault(owner, 0);
        int attackers = 0;
        for (Map.Entry<Alliance, Integer> entry : presence.entrySet()) {
            if (entry.getKey() != owner) {
                attackers = Math.max(attackers, entry.getValue());
            }
        }
        int wanted = 0;
        if (attackers >= config.minAttackers() && attackers > defenders * config.ratio()) {
            int missing = attackers - defenders;
            wanted = Math.min(config.maxMilitiaPerRegion(), (missing + config.playersPerMilitia() - 1) / config.playersPerMilitia());
        }
        List<ObjectiveGuard> guards = militia.computeIfAbsent(region.getId(), id -> new ArrayList<>());
        guards.removeIf(guard -> !guard.isAlive());
        if (wanted == 0) {
            // Only stand down once the defenders are no longer outnumbered, so militia do not flicker.
            if (attackers <= defenders * config.ratio()) {
                guards.forEach(this::remove);
                guards.clear();
            }
            return;
        }
        List<RegionStructure> posts = new ArrayList<>(region.getStructures().values());
        if (posts.isEmpty()) {
            return;
        }
        while (guards.size() < wanted) {
            RegionStructure post = posts.get(guards.size() % posts.size());
            Position center = post.getCenterPosition();
            ObjectiveGuard guard = new ObjectiveGuard(region.getWorld(), center.x(), center.y(), center.z(), region, owner, post);
            if (!guard.isAlive() || guard.getGuardedRegion() == null) {
                FLogger.WAR.log("Landsturm could not raise militia in " + region.getName());
                return;
            }
            guard.makeMilitia(config.militiaHealthMultiplier());
            guards.add(guard);
        }
        Iterator<ObjectiveGuard> surplus = guards.iterator();
        int excess = guards.size() - wanted;
        while (excess > 0 && surplus.hasNext()) {
            remove(surplus.next());
            surplus.remove();
            excess--;
        }
    }

    private void remove(ObjectiveGuard guard) {
        if (guard.isAlive()) {
            guard.discard();
        }
    }

    public int getMilitiaCount(@NotNull WarRegion region) {
        List<ObjectiveGuard> guards = militia.get(region.getId());
        return guards == null ? 0 : (int) guards.stream().filter(ObjectiveGuard::isAlive).count();
    }

    /* Persistence across restarts */

    private void saveMilitia() {
        YamlConfiguration data = new YamlConfiguration();
        data.set("savedAt", System.currentTimeMillis());
        int index = 0;
        for (Map.Entry<Integer, List<ObjectiveGuard>> entry : militia.entrySet()) {
            Region region = plugin.getRegionManager().getRegionById(entry.getKey());
            if (!(region instanceof WarRegion warRegion) || warRegion.getAlliance() == null) {
                continue;
            }
            for (ObjectiveGuard guard : entry.getValue()) {
                if (!guard.isAlive()) {
                    continue;
                }
                ConfigurationSection section = data.createSection("guards." + index++);
                section.set("region", warRegion.getId());
                section.set("alliance", warRegion.getAlliance().getId());
                section.set("post", postName(warRegion, guard));
                section.set("x", guard.getX());
                section.set("y", guard.getY());
                section.set("z", guard.getZ());
                section.set("health", guard.getMaxHealth() <= 0 ? 1.0 : guard.getHealth() / guard.getMaxHealth());
            }
        }
        try {
            data.save(dataFile);
        } catch (IOException e) {
            FLogger.WAR.log("Could not save Landsturm militia: " + e.getMessage());
        }
    }

    private String postName(WarRegion region, ObjectiveGuard guard) {
        double best = Double.MAX_VALUE;
        String name = null;
        for (Map.Entry<String, RegionStructure> post : region.getStructures().entrySet()) {
            Position center = post.getValue().getCenterPosition();
            double distance = guard.distanceToSqr(center.x(), center.y(), center.z());
            if (distance < best) {
                best = distance;
                name = post.getKey();
            }
        }
        return name;
    }

    private void loadSaved() {
        if (!dataFile.exists()) {
            return;
        }
        YamlConfiguration data = YamlConfiguration.loadConfiguration(dataFile);
        ConfigurationSection guards = data.getConfigurationSection("guards");
        if (guards != null && System.currentTimeMillis() - data.getLong("savedAt") <= RESTORE_WINDOW_MILLIS) {
            for (String key : guards.getKeys(false)) {
                ConfigurationSection section = guards.getConfigurationSection(key);
                if (section == null) {
                    continue;
                }
                pendingRestore.add(new SavedGuard(section.getInt("region"), section.getInt("alliance"), section.getString("post"),
                        section.getDouble("x"), section.getDouble("y"), section.getDouble("z"), section.getDouble("health", 1.0)));
            }
        }
        if (!dataFile.delete()) {
            FLogger.WAR.log("Could not remove " + dataFile.getName() + " after loading it.");
        }
    }

    /** Raises the militia saved at the last shutdown, if their region is still at war and still held by the same alliance. */
    private void restoreSaved() {
        if (pendingRestore.isEmpty()) {
            return;
        }
        List<Integer> atWar = new ArrayList<>();
        for (RegionalWarTracker tracker : plugin.getWar().getRegionsAtWar()) {
            atWar.add(tracker.getRegion().getId());
        }
        int restored = 0;
        for (SavedGuard saved : pendingRestore) {
            Region region = plugin.getRegionManager().getRegionById(saved.regionId());
            if (!(region instanceof WarRegion warRegion) || !atWar.contains(saved.regionId())) {
                continue;
            }
            Alliance owner = warRegion.getAlliance();
            if (owner == null || owner.getId() != saved.allianceId()) {
                continue;
            }
            List<ObjectiveGuard> guards = militia.computeIfAbsent(warRegion.getId(), id -> new ArrayList<>());
            if (guards.size() >= config.maxMilitiaPerRegion()) {
                continue;
            }
            RegionStructure post = saved.post() == null ? null : warRegion.getStructures().get(saved.post());
            if (post == null) {
                if (warRegion.getStructures().isEmpty()) {
                    continue;
                }
                post = warRegion.getStructures().values().iterator().next();
            }
            ObjectiveGuard guard = new ObjectiveGuard(warRegion.getWorld(), saved.x(), saved.y(), saved.z(), warRegion, owner, post);
            if (!guard.isAlive() || guard.getGuardedRegion() == null) {
                continue;
            }
            guard.makeMilitia(config.militiaHealthMultiplier());
            guard.setHealth((float) Math.max(1.0, guard.getMaxHealth() * Math.min(1.0, saved.healthFraction())));
            guards.add(guard);
            restored++;
        }
        pendingRestore.clear();
        if (restored > 0) {
            FLogger.WAR.log("Landsturm restored " + restored + " militia after the restart.");
        }
    }

    private void dismissAll() {
        militia.values().forEach(guards -> guards.forEach(this::remove));
        militia.clear();
    }
}

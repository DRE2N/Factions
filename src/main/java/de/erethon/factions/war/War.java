package de.erethon.factions.war;

import de.erethon.bedrock.misc.FileUtil;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionCache;
import de.erethon.factions.region.RegionType;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.war.entities.caravans.CaravanRouting;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

public class War {

    private static final Factions plugin = Factions.get();

    // I hate it otherwise
    public static Alliance ALLIANCE_RED;
    public static Alliance ALLIANCE_GREEN;
    public static Alliance ALLIANCE_BLUE;

    private WarPhaseManager phaseManager;
    private WarScore score;
    private CaravanRouting caravanRouting;
    private de.erethon.factions.war.logistics.SupplyDispatcher supplyDispatcher;
    private YamlConfiguration storage;
    private final Set<RegionalWarTracker> regionsAtWar = new HashSet<>();
    private final Region capitalRegion;

    public War() {
        File scheduleFile = FileUtil.initFile(plugin, new File(Factions.WAR, "schedule.yml"), "defaults/schedule.yml");
        storage = new YamlConfiguration();
        try { // With how broken this is, I'm not even going to try to fix it
            phaseManager = new WarPhaseManager(scheduleFile);
        } catch (Exception e) {
            plugin.getLogger().warning("Failed to load war schedule. Please fix me.");
            e.printStackTrace();
        }
        capitalRegion = findCapital();
        if (capitalRegion == null) {
            plugin.getLogger().severe("No capital found: the war needs a region of type CAPITAL. Until there is one, no war score is kept, no war phase starts and no caravans run.");
            return;
        }
        caravanRouting = new CaravanRouting();
        supplyDispatcher = new de.erethon.factions.war.logistics.SupplyDispatcher(caravanRouting);
        load();
        for (RegionCache cache : plugin.getRegionManager()) {
            for (Region region : cache) {
                if (region instanceof WarRegion warRegion && region.getType().isWarGround()) {
                    registerRegion(warRegion.getRegionalWarTracker());
                }
            }
        }
    }

    /** Whether the alliances fight over a region right now. Who dies there keeps their items, who logs out there can still be killed. */
    public static boolean isFoughtOver(@Nullable Region region) {
        return region != null && region.getType().isWarGround() && plugin.getCurrentWarPhase().isAllowPvP();
    }

    /** Enters the current war phase. Needs the plugin to know this war already. */
    public void start() {
        if (score == null) {
            return;
        }
        phaseManager.start();
        score.rebuildPotentialPoints();
        save();
    }

    public de.erethon.factions.war.logistics.SupplyDispatcher getSupplyDispatcher() {
        return supplyDispatcher;
    }

    public WarPhaseManager getPhaseManager() {
        return phaseManager;
    }

    public WarScore getScore() {
        return score;
    }

    public CaravanRouting getCaravanRouting() {
        return caravanRouting;
    }

    public WarPhase getCurrentPhase() {
        return phaseManager.getCurrentWarPhase();
    }

    public void registerRegion(RegionalWarTracker tracker) {
        regionsAtWar.add(tracker);
    }

    public @org.jetbrains.annotations.NotNull java.util.Set<RegionalWarTracker> getRegionsAtWar() {
        return java.util.Collections.unmodifiableSet(regionsAtWar);
    }

    public void unregisterRegion(RegionalWarTracker tracker) {
        regionsAtWar.remove(tracker);
    }

    public @Nullable WarRegion getNearestWaypoint(@Nullable Location location, @Nullable Alliance alliance) {
        if (location == null || location.getWorld() == null || alliance == null) {
            return null;
        }
        WarRegion nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (RegionalWarTracker tracker : regionsAtWar) {
            Region region = tracker.getRegion();
            if (!(region instanceof WarRegion warRegion)) {
                continue;
            }
            Location waypoint = tracker.getWaypointSpawn();
            if (waypoint == null || waypoint.getWorld() == null || waypoint.getWorld() != location.getWorld()) {
                continue;
            }
            if (!tracker.isWaypointAvailable(alliance)) {
                continue;
            }
            double distance = waypoint.distanceSquared(location);
            if (distance < nearestDistance) {
                nearestDistance = distance;
                nearest = warRegion;
            }
        }
        return nearest;
    }

    public @Nullable Location getNearestWaypointLocation(@Nullable Location location, @Nullable Alliance alliance) {
        WarRegion region = getNearestWaypoint(location, alliance);
        return region == null ? null : region.getRegionalWarTracker().getWaypointSpawn();
    }

    public void save() {
        // Worlds without a capital never load the war state. Leave stored data untouched.
        if (score == null) {
            return;
        }
        ConfigurationSection phase = storage.getConfigurationSection("phase");
        phaseManager.saveRuntimeState(phase == null ? storage.createSection("phase") : phase);
        storage.set("score", score.save());
        plugin.getDatabaseManager().saveWarState(storage.saveToString());
    }

    public void load() {
        plugin.getDatabaseManager().loadWarState().ifPresent(state -> {
            try {
                storage.loadFromString(state);
            } catch (Exception e) {
                plugin.getLogger().warning("Failed to load war data from database.");
                e.printStackTrace();
            }
        });
        phaseManager.load();
        phaseManager.loadRuntimeState(storage.getConfigurationSection("phase"));
        if (storage.contains("score")) {
            score = new WarScore(storage.getConfigurationSection("score"));
        } else {
            score = new WarScore(null);
        }
    }

    /** The capital is known by what it is, so another map may call it what it likes. */
    private static @Nullable Region findCapital() {
        for (RegionCache cache : plugin.getRegionManager()) {
            for (Region region : cache) {
                if (region.getType() == RegionType.CAPITAL) {
                    return region;
                }
            }
        }
        return plugin.getRegionManager().getRegionByName("Theanor"); // Maps from before the capital had a type of its own
    }

    public static void initializeAlliances() {
        ALLIANCE_RED = plugin.getAllianceCache().getById(0);
        ALLIANCE_GREEN = plugin.getAllianceCache().getById(1);
        ALLIANCE_BLUE = plugin.getAllianceCache().getById(2);
    }
}

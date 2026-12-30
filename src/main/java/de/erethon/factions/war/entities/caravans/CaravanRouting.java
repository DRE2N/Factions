package de.erethon.factions.war.entities.caravans;

import de.erethon.factions.war.hud.WarIcon;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.war.RegionalWarTracker;
import de.erethon.factions.util.FBroadcastUtil;
import de.erethon.factions.util.FLogger;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionStructure;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.region.RegionCache;
import de.erethon.factions.region.LazyChunk;
import de.erethon.factions.region.RoadMap;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.war.LogisticsConfig;
import de.erethon.factions.war.WarScoreType;
import de.erethon.factions.war.structure.OccupyWarStructure;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Set;

public class CaravanRouting implements Listener {

    private static final int UPDATE_SECONDS = 5;
    private static final int UPDATES_PER_MINUTE = 60 / UPDATE_SECONDS;
    /** The road map prepares itself right after the server started. */
    private static final int START_DELAY = 20 * 5;

    private final Factions plugin = Factions.get();

    private final Set<ActiveCaravanRoute> activeRoutes = new HashSet<>();
    private final Map<CaravanChunkPos, ActiveCaravanRoute> chunksPosToRoutes = new HashMap<>();
    private final Map<ActiveCaravanRoute, UUID> realCaravanIds = new HashMap<>();
    private final CaravanRoutePlanner planner;
    private int updates;
    /** Where caravans start and end in a region. */
    private final Map<Region, RoadMap.Point> stops = new HashMap<>();

    public CaravanRouting() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        planner = new CaravanRoutePlanner(() -> Bukkit.getServicesManager().load(RoadMap.class), task -> {
            if (plugin.isEnabled()) {
                Bukkit.getScheduler().runTask(plugin, task);
            }
        }, System::currentTimeMillis, FLogger.WARN::log);
        plugin.getServer().getScheduler().scheduleSyncRepeatingTask(plugin, this::updateRoutes, START_DELAY, 20 * UPDATE_SECONDS);
        loadActiveRoutesFromDatabase();
    }

    public void addActiveRoute(ActiveCaravanRoute route) {
        activeRoutes.add(route);
        saveActiveRoutesToDatabase();
    }

    public void startRoute(ActiveCaravanRoute route, boolean spawnRealCaravan) {
        addActiveRoute(route);
        if (spawnRealCaravan) {
            spawnRealCaravan(route);
        }
    }

    public void removeActiveRoute(ActiveCaravanRoute route) {
        activeRoutes.remove(route);
        saveActiveRoutesToDatabase();
    }

    /** Finds the route a supply caravan takes from the capital of the alliance to the destination. */
    public @NotNull SupplyRoute findSupplyRoute(@NotNull WarRegion destination, @NotNull Alliance alliance) {
        Region capital = alliance.getCapital();
        return capital == null ? SupplyRoute.NONE : findRoute(capital, destination);
    }

    /** Finds the way between two regions, no matter who holds them. */
    public @NotNull SupplyRoute findRoute(@NotNull Region start, @NotNull WarRegion end) {
        RoadMap.Point from = getStop(start), to = getStop(end);
        if (from == null || to == null || start == end || !start.getWorldId().equals(end.getWorldId())) {
            return SupplyRoute.NONE;
        }
        CaravanRoutePlanner.Way way = planner.find(start.getWorldId(), from, to);
        return new SupplyRoute(way.status(), way.status() == CaravanRoutePlanner.Status.FOUND ? new CaravanRoute(start, end, way.nodes()) : null);
    }

    /** @return the capture circle of the region, else another structure, else its middle. Null if it is empty */
    private @Nullable RoadMap.Point getStop(@NotNull Region region) {
        return stops.computeIfAbsent(region, CaravanRouting::findStop);
    }

    /** Call this when the structures of the region changed. */
    public void forgetStop(@NotNull Region region) {
        stops.remove(region);
    }

    private static @Nullable RoadMap.Point findStop(Region region) {
        if (region instanceof WarRegion warRegion) {
            RegionStructure structure = warRegion.getStructures().values().stream()
                    .min(Comparator.comparing((RegionStructure other) -> !(other instanceof OccupyWarStructure)).thenComparing(RegionStructure::getName))
                    .orElse(null);
            if (structure != null) {
                io.papermc.paper.math.Position center = structure.getCenterPosition();
                return new RoadMap.Point(center.blockX(), center.blockZ());
            }
        }
        double x = region.getChunks().stream().mapToInt(LazyChunk::getX).average().orElse(0);
        double z = region.getChunks().stream().mapToInt(LazyChunk::getZ).average().orElse(0);
        // The middle of a bent region may be outside of it
        return region.getChunks().stream().min(Comparator.comparingDouble(chunk -> Math.hypot(chunk.getX() - x, chunk.getZ() - z)))
                .map(chunk -> new RoadMap.Point(chunk.getX() * 16 + 8, chunk.getZ() * 16 + 8)).orElse(null);
    }

    public void onCaravanArrived(ActiveCaravanRoute route) {
        WarRegion warRegion = route.route().end();
        RegionalWarTracker tracker = warRegion.getRegionalWarTracker();
        Faction sender = plugin.getFactionCache().getById(route.senderFactionId());
        Faction contributor = sender != null ? sender : tracker.getOperatingFaction();
        double lostOnTheWay = plugin.getLivingRegions() == null ? 0 : plugin.getLivingRegions().onCaravanArrived(route.route());
        if (lostOnTheWay > 0) {
            FBroadcastUtil.broadcastWar(WarIcon.CART, net.kyori.adventure.text.Component.translatable("factions.living.caravan.robbed",
                    net.kyori.adventure.text.Component.text(Math.round(lostOnTheWay * 100)), net.kyori.adventure.text.Component.text(warRegion.getName())));
        }
        if (route.supplies() > 0) {
            int supplies = (int) Math.round(route.supplies() * (1 - lostOnTheWay));
            if (tracker.isLowestRankedAlliance(warRegion.getAlliance())) {
                supplies = (int) Math.ceil(supplies * 1.15);
            }
            int stored = tracker.addRepairSupplies(supplies);
            Factions.log("Caravan delivered " + stored + "/" + supplies + " repair supplies to " + warRegion.getName());
            FBroadcastUtil.broadcastWar(WarIcon.CART, FMessage.WAR_CARAVAN_ARRIVED, String.valueOf(stored), warRegion.getName());
        }
        if (!route.cargo().isEmpty()) {
            Map<Resource, Integer> stored = new EnumMap<>(Resource.class);
            int lost = 0;
            int total = 0;
            for (Map.Entry<Resource, Integer> entry : route.cargo().entrySet()) {
                int brought = (int) Math.round(entry.getValue() * (1 - lostOnTheWay));
                int accepted = tracker.addToDepot(entry.getKey(), brought);
                if (accepted > 0) {
                    stored.put(entry.getKey(), accepted);
                }
                lost += brought - accepted;
                total += accepted;
            }
            tracker.addContribution(contributor, "materiel_delivered", total);
            plugin.getWarCampaign().recordDelivery(contributor, total);
            Factions.log("Caravan delivered " + stored + " to the front depot of " + warRegion.getName() + " (" + lost + " did not fit)");
            FBroadcastUtil.broadcastWar(WarIcon.CART, FMessage.WAR_CARAVAN_ARRIVED_CARGO, describeCargo(stored), warRegion.getName());
            if (lost > 0) {
                FBroadcastUtil.broadcastWar(WarIcon.CART, FMessage.WAR_CARAVAN_DEPOT_FULL, String.valueOf(lost), warRegion.getName());
            }
        }
        tracker.addContribution(contributor, "caravan_deliveries", 1);
    }

    /**
     * Called when the carrier of a caravan is killed. The caravan and its cargo are lost.
     */
    public void onCaravanDestroyed(ActiveCaravanRoute route) {
        if (!activeRoutes.remove(route)) {
            return;
        }
        realCaravanIds.remove(route);
        saveActiveRoutesToDatabase();
        String destination = route.route().end().getName();
        Factions.log("Caravan to " + destination + " was destroyed. Lost cargo: " + route.cargo() + ", supplies: " + route.supplies());
        FBroadcastUtil.broadcastWar(WarIcon.SKULL, FMessage.WAR_CARAVAN_DESTROYED, destination);
    }

    /**
     * Called when a visible carrier dies. Enemy raiders earn war score and carry part of the
     * cargo to their own nearest front depot; the rest is lost.
     */
    public void onCaravanRaided(ActiveCaravanRoute route, Alliance owner, org.bukkit.entity.Player raider, org.bukkit.Location location) {
        if (!activeRoutes.contains(route)) {
            return;
        }
        FPlayer fRaider = raider == null ? null : plugin.getFPlayerCache().getByPlayer(raider);
        Alliance raiders = fRaider == null ? null : fRaider.getAlliance();
        if (raiders == null || raiders == owner) {
            onCaravanDestroyed(route);
            return;
        }
        activeRoutes.remove(route);
        realCaravanIds.remove(route);
        saveActiveRoutesToDatabase();
        LogisticsConfig config = plugin.getLogisticsConfig();
        String destination = route.route().end().getName();
        if (plugin.getCurrentWarPhase().isInfluencingScoring() && config.getRaidWarScore() > 0) {
            plugin.getWar().getScore().add(raiders, config.getRaidWarScore(), WarScoreType.CARAVAN_RAID);
        }
        WarRegion depot = findNearestDepot(raiders, location);
        Map<Resource, Integer> loot = new EnumMap<>(Resource.class);
        int lootSupplies = 0;
        if (depot != null && config.getRaidLootShare() > 0) {
            RegionalWarTracker tracker = depot.getRegionalWarTracker();
            for (Map.Entry<Resource, Integer> entry : route.cargo().entrySet()) {
                int accepted = tracker.addToDepot(entry.getKey(), (int) Math.floor(entry.getValue() * config.getRaidLootShare()));
                if (accepted > 0) {
                    loot.put(entry.getKey(), accepted);
                }
            }
            lootSupplies = tracker.addRepairSupplies((int) Math.floor(route.supplies() * config.getRaidLootShare()));
            tracker.addContribution(fRaider.getFaction(), "caravans_raided", 1);
        }
        plugin.getWarCampaign().award(fRaider, de.erethon.factions.war.campaign.TrackEvent.RAID);
        plugin.getWarCampaign().recordRaid(destination);
        Factions.log("Caravan to " + destination + " was raided by " + raiders.getName() + ". Cargo: " + route.cargo()
                + ", supplies: " + route.supplies() + ". Loot: " + loot + " + " + lootSupplies + " supplies to " + (depot == null ? "-" : depot.getName()));
        if (loot.isEmpty() && lootSupplies <= 0) {
            FBroadcastUtil.broadcastWar(WarIcon.SKULL, FMessage.WAR_CARAVAN_RAIDED, raiders.getName(), destination);
            return;
        }
        String lootText = describeCargo(loot);
        if (lootSupplies > 0) {
            lootText = (loot.isEmpty() ? "" : lootText + ", ") + lootSupplies + " " + de.erethon.factions.war.WarUpgradeConfig.SUPPLIES;
        }
        FBroadcastUtil.broadcastWar(WarIcon.SKULL, FMessage.WAR_CARAVAN_RAIDED_LOOT, raiders.getName(), destination, lootText, depot.getName());
    }

    private WarRegion findNearestDepot(Alliance alliance, org.bukkit.Location location) {
        WarRegion nearest = null;
        double best = Double.MAX_VALUE;
        for (RegionCache cache : plugin.getRegionManager()) {
            for (Region region : cache) {
                if (!(region instanceof WarRegion warRegion) || warRegion.getAlliance() != alliance || !warRegion.getWorld().equals(location.getWorld())) {
                    continue;
                }
                for (RegionStructure structure : warRegion.getStructures().values()) {
                    io.papermc.paper.math.Position center = structure.getCenterPosition();
                    double dx = center.x() - location.getX();
                    double dz = center.z() - location.getZ();
                    double distance = dx * dx + dz * dz;
                    if (distance < best) {
                        best = distance;
                        nearest = warRegion;
                    }
                }
            }
        }
        return nearest;
    }

    /** Players of the caravan's alliance close to the carrier when it arrives count as its escort. */
    private void rewardEscorts(ActiveCaravanRoute route, CaravanCarrier carrier) {
        WarRegion warRegion = route.route().end();
        if (warRegion.getAlliance() == null) {
            return;
        }
        LogisticsConfig config = plugin.getLogisticsConfig();
        int escorts = 0;
        for (org.bukkit.entity.Player player : carrier.getBukkitEntity().getLocation().getNearbyPlayers(config.getEscortRadius())) {
            FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
            if (fPlayer == null || fPlayer.getAlliance() != warRegion.getAlliance()) {
                continue;
            }
            escorts++;
            warRegion.getRegionalWarTracker().addContribution(fPlayer.getFaction(), "caravans_escorted", 1);
            plugin.getWarCampaign().award(fPlayer, de.erethon.factions.war.campaign.TrackEvent.ESCORT);
            plugin.getWarHud().notice(player, WarIcon.CART, FMessage.WAR_CARAVAN_ESCORTED.message(warRegion.getName()));
        }
        if (escorts > 0 && plugin.getCurrentWarPhase().isInfluencingScoring() && config.getEscortWarScore() > 0) {
            plugin.getWar().getScore().add(warRegion.getAlliance(), config.getEscortWarScore(), WarScoreType.CARAVAN_ESCORT);
        }
    }

    public static String describeCargo(Map<Resource, Integer> cargo) {
        List<String> parts = new ArrayList<>();
        cargo.forEach((resource, amount) -> parts.add(amount + " " + resource.getId()));
        return parts.isEmpty() ? "-" : String.join(", ", parts);
    }

    public Set<ActiveCaravanRoute> getActiveRoutes() {
        return java.util.Collections.unmodifiableSet(activeRoutes);
    }

    /** @return where the caravan is right now, null if it still waits for its way */
    public @Nullable RoadMap.Point getPlace(@NotNull ActiveCaravanRoute route) {
        UUID uuid = realCaravanIds.get(route);
        if (uuid != null && ((CraftWorld) route.route().start().getWorld()).getHandle().getEntity(uuid) instanceof CaravanCarrier carrier) {
            return new RoadMap.Point(carrier.getBlockX(), carrier.getBlockZ());
        }
        return route.hasWay() ? route.place() : null;
    }

    // We process routes every x seconds, so they "move" through the world
    // Even when they are not in loaded chunks
    private void updateRoutes() {
        boolean fullMinute = updates++ % UPDATES_PER_MINUTE == 0;
        boolean save = fullMinute && !activeRoutes.isEmpty();
        double blocks = plugin.getLogisticsConfig().getCaravanBlocksPerMinute() / (double) UPDATES_PER_MINUTE;
        for (ActiveCaravanRoute route : List.copyOf(activeRoutes)) {
            discardStaleVisual(route);
            if (hasRealCaravan(route)) {
                continue;
            }
            if (!route.hasWay()) {
                findWayFor(route);
                continue;
            }
            route.travel(blocks, node -> canAppear(route, node));
            if (route.isAtEnd()) {
                onCaravanArrived(route);
                activeRoutes.remove(route);
                discardVisual(route);
                save = true;
            }
        }
        if (save) {
            saveActiveRoutesToDatabase();
        }
        // Keep a map of chunk positions to routes. If one of those chunks gets loaded, spawn in the real NPC caravan
        chunksPosToRoutes.clear();
        for (ActiveCaravanRoute route : List.copyOf(activeRoutes)) {
            if (!route.hasWay()) {
                continue;
            }
            RoadMap.Point currentNode = route.currentNode();
            int chunkX = currentNode.x() >> 4;
            int chunkZ = currentNode.z() >> 4;
            chunksPosToRoutes.put(new CaravanChunkPos(chunkX, chunkZ), route);
            if (canAppear(route, currentNode) && !hasRealCaravan(route)) {
                spawnRealCaravan(route);
            }
        }
        if (!fullMinute) {
            return;
        }
        // So that factions do not have to wait for the search when they send one
        stops.clear();
        for (RegionCache cache : plugin.getRegionManager()) {
            for (Region region : cache) {
                if (region instanceof WarRegion warRegion && warRegion.getAlliance() != null) {
                    findSupplyRoute(warRegion, warRegion.getAlliance());
                }
            }
        }
    }

    private static boolean canAppear(ActiveCaravanRoute caravan, RoadMap.Point node) {
        Region start = caravan.route().start();
        return start.getAlliance() != null && start.getWorld().isChunkLoaded(node.x() >> 4, node.z() >> 4);
    }

    /** Caravans that were on the road before routes were planned automatically start again. */
    private void findWayFor(ActiveCaravanRoute caravan) {
        CaravanRoute old = caravan.route();
        SupplyRoute found = findRoute(old.start(), old.end());
        if (found.route() != null) {
            caravan.depart(found.route());
            return;
        }
        if (found.status() != CaravanRoutePlanner.Status.NONE) {
            return;
        }
        activeRoutes.remove(caravan);
        Faction sender = plugin.getFactionCache().getById(caravan.senderFactionId());
        Alliance alliance = sender != null ? sender.getAlliance() : old.start().getAlliance();
        if (alliance != null) {
            caravan.cargo().forEach(alliance.getWarChest()::add);
            alliance.getWarChest().add(null, caravan.supplies());
            alliance.saveData();
        }
        FLogger.WAR.log("There is no way for the caravan from " + old.start().getName() + " to " + old.end().getName()
                + ". Its goods went back to " + (alliance == null ? "nobody" : "the war chest of " + alliance.getName())
                + ": " + caravan.cargo() + ", supplies: " + caravan.supplies());
    }

    /** @return the height to stand on, or the other one where the world is not loaded */
    static double groundAt(@NotNull World world, @NotNull RoadMap.Point node, double other) {
        return world.isChunkLoaded(node.x() >> 4, node.z() >> 4)
                ? world.getHighestBlockYAt(node.x(), node.z(), HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1 : other;
    }

    // If a chunk gets loaded, check if there is a caravan route that goes through it
    // If there is, spawn in the real caravan so players can see and protect it
    @EventHandler
    private void onEntityChunkLoad(EntitiesLoadEvent event) {
        CaravanChunkPos chunkPos = new CaravanChunkPos(event.getChunk().getX(), event.getChunk().getZ());
        ActiveCaravanRoute route = chunksPosToRoutes.get(chunkPos);
        if (route == null) {
            return;
        }
        if (hasRealCaravan(route)) {
            return;
        }
        // Spawn in the real caravan
        spawnRealCaravan(route);
    }

    /** Ravagers break leaves, and heavy mobs trample fields. */
    @EventHandler(ignoreCancelled = true)
    private void onBlockChange(EntityChangeBlockEvent event) {
        net.minecraft.world.entity.Entity entity = ((CraftEntity) event.getEntity()).getHandle();
        if (entity instanceof CaravanCarrier || entity instanceof CaravanGuard) {
            event.setCancelled(true);
        }
    }

    public void spawnRealCaravan(ActiveCaravanRoute route) {
        if (route.route().start().getAlliance() == null) {
            Factions.log("Cannot spawn caravan for route from " + route.route().start().getName() + ": start region has no alliance");
            return;
        }
        discardVisual(route);
        World world = route.route().start().getWorld();
        route.appear(place -> canAppear(route, place));
        RoadMap.Point node = RoadSpot.near(world, route.currentNode());
        double y = world.getHighestBlockYAt(node.x(), node.z(), HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1;
        CaravanCarrier carrier = new CaravanCarrier(world, node.x() + 0.5, y, node.z() + 0.5, route.route().start().getAlliance(), route, this);
        ((CraftWorld) world).getHandle().addFreshEntity(carrier);
        carrier.startVisuals();
        realCaravanIds.put(route, carrier.getUUID());
    }

    public void onVisualReachedNextNode(ActiveCaravanRoute route, CaravanCarrier carrier) {
        if (!activeRoutes.contains(route)) {
            return;
        }
        UUID activeId = realCaravanIds.get(route);
        if (activeId == null || !activeId.equals(carrier.getUUID())) {
            carrier.discard();
            return;
        }
        route.advance();
        saveActiveRoutesToDatabase();
        if (!route.isAtEnd()) {
            return;
        }
        rewardEscorts(route, carrier);
        onCaravanArrived(route);
        activeRoutes.remove(route);
        discardVisual(route);
        saveActiveRoutesToDatabase();
    }

    public void removeRouteWithRealCaravan(ActiveCaravanRoute route) {
        realCaravanIds.remove(route);
        saveActiveRoutesToDatabase();
    }

    private boolean hasRealCaravan(ActiveCaravanRoute route) {
        UUID uuid = realCaravanIds.get(route);
        if (uuid == null) {
            return false;
        }
        return ((CraftWorld) route.route().start().getWorld()).getHandle().getEntity(uuid) instanceof CaravanCarrier;
    }

    private void discardStaleVisual(ActiveCaravanRoute route) {
        if (!hasRealCaravan(route)) {
            realCaravanIds.remove(route);
        }
    }

    private void discardVisual(ActiveCaravanRoute route) {
        UUID uuid = realCaravanIds.remove(route);
        if (uuid == null) {
            return;
        }
        net.minecraft.world.entity.Entity entity = ((CraftWorld) route.route().start().getWorld()).getHandle().getEntity(uuid);
        if (entity != null) {
            if (entity instanceof CaravanCarrier carrier) {
                carrier.discardVisuals();
            }
            entity.discard();
        }
    }

    private void loadActiveRoutesFromDatabase() {
        YamlConfiguration cfg = new YamlConfiguration();
        plugin.getDatabaseManager().loadActiveCaravanRoutesState().ifPresent(state -> {
            try {
                cfg.loadFromString(state);
            } catch (Exception e) {
                Factions.log("Failed to load active caravan routes from database");
                e.printStackTrace();
            }
        });
        for (SavedCaravan saved : SavedCaravan.readAll(cfg)) {
            Region start = plugin.getRegionManager().getRegionById(saved.startRegion());
            if (start == null || !(plugin.getRegionManager().getRegionById(saved.endRegion()) instanceof WarRegion end)) {
                FLogger.WAR.log("Dropped a caravan from region " + saved.startRegion() + " to " + saved.endRegion() + ", which are not there any more.");
                continue;
            }
            activeRoutes.add(new ActiveCaravanRoute(new CaravanRoute(start, end, saved.nodes()), saved.currentNodeIndex(),
                    saved.supplies(), saved.cargo(), saved.senderFaction()));
        }
    }

    /** With the next tick, as several caravans often move at once. */
    private void saveActiveRoutesToDatabase() {
        plugin.getPendingSaves().soon("caravans", this::saveActiveRoutes);
    }

    private void saveActiveRoutes() {
        YamlConfiguration cfg = new YamlConfiguration();
        int i = 0;
        for (ActiveCaravanRoute route : activeRoutes) {
            new SavedCaravan(route.route().start().getId(), route.route().end().getId(), route.route().nodes(), route.currentNodeIndex(),
                    route.supplies(), route.cargo(), route.senderFactionId()).write(cfg.createSection("active." + i++));
        }
        plugin.getDatabaseManager().saveActiveCaravanRoutesState(cfg.saveToString());
    }
}

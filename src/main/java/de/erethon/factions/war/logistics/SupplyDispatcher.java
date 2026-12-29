package de.erethon.factions.war.logistics;

import de.erethon.factions.war.hud.WarIcon;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.economy.FStorage;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionCache;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.war.LogisticsConfig;
import de.erethon.factions.war.RegionalWarTracker;
import de.erethon.factions.war.WarObjectiveTier;
import de.erethon.factions.war.WarUpgradeConfig;
import de.erethon.factions.war.entities.caravans.ActiveCaravanRoute;
import de.erethon.factions.war.entities.caravans.CaravanRoute;
import de.erethon.factions.war.entities.caravans.CaravanRoutePlanner;
import de.erethon.factions.war.entities.caravans.CaravanRouting;
import de.erethon.factions.war.entities.caravans.SupplyRoute;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

/**
 * Sends supply caravans from a faction's town stock to a front depot, by hand ("send now")
 * or automatically from the faction's {@link MusterOrder}.
 */
public final class SupplyDispatcher {

    private static final long CHECK_INTERVAL_TICKS = 20 * 60;

    private final Factions plugin = Factions.get();
    private final CaravanRouting routing;
    /** When the next caravan of a camp may leave. */
    private final Map<WarRegion, CampDeparture> departures = new HashMap<>();

    public SupplyDispatcher(@NotNull CaravanRouting routing) {
        this.routing = routing;
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::runMusterOrders, CHECK_INTERVAL_TICKS, CHECK_INTERVAL_TICKS);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::runCamps, CHECK_INTERVAL_TICKS, CHECK_INTERVAL_TICKS);
    }

    /**
     * What one caravan would carry. {@code cargo} and {@code supplies} are already limited by town stock,
     * depot room (minus goods already on the road) and the caravan size.
     */
    public record Shipment(@NotNull SupplyRoute route, @NotNull Map<Resource, Integer> cargo, int supplies) {
        public int total() {
            return supplies + cargo.values().stream().mapToInt(Integer::intValue).sum();
        }

        public @NotNull String describe() {
            Map<String, Integer> parts = new LinkedHashMap<>();
            if (supplies > 0) {
                parts.put(WarUpgradeConfig.SUPPLIES, supplies);
            }
            cargo.forEach((resource, amount) -> parts.put(resource.getId(), amount));
            List<String> text = new ArrayList<>();
            parts.forEach((id, amount) -> text.add(amount + " " + id));
            return text.isEmpty() ? "-" : String.join(", ", text);
        }
    }

    public enum Result {
        SENT,
        NO_DESTINATION,
        NO_ROUTE,
        /** The way there is not known yet. */
        ROUTE_SEARCHING,
        /** Nothing can plan the way there right now. */
        ROUTE_UNAVAILABLE,
        NOTHING_TO_SEND;

        /** @return why nothing can leave, null if the way was found */
        public static @Nullable Result ofMissing(@NotNull CaravanRoutePlanner.Status status) {
            return switch (status) {
                case FOUND -> null;
                case SEARCHING -> ROUTE_SEARCHING;
                case UNAVAILABLE -> ROUTE_UNAVAILABLE;
                case NONE -> NO_ROUTE;
            };
        }
    }

    /* Destinations */

    /**
     * @return the war regions of the alliance that a caravan can reach, sorted by name. Those whose way is not known yet are among them
     */
    public @NotNull List<WarRegion> getDestinations(@Nullable Alliance alliance) {
        List<WarRegion> destinations = new ArrayList<>();
        if (alliance == null) {
            return destinations;
        }
        for (RegionCache cache : plugin.getRegionManager()) {
            for (Region region : cache) {
                if (region instanceof WarRegion warRegion && warRegion.getAlliance() == alliance
                        && routing.findSupplyRoute(warRegion, alliance).status() != CaravanRoutePlanner.Status.NONE) {
                    destinations.add(warRegion);
                }
            }
        }
        destinations.sort(Comparator.comparing(Region::getName));
        return destinations;
    }

    public @Nullable WarRegion getDestination(@NotNull Faction faction) {
        Region region = plugin.getRegionManager().getRegionById(faction.getMusterOrder().getDestinationRegionId());
        if (!(region instanceof WarRegion warRegion) || warRegion.getAlliance() == null || warRegion.getAlliance() != faction.getAlliance()) {
            return null;
        }
        return warRegion;
    }

    /* Planning */

    /** Goods of this kind that are already on the road to the region. {@code null} = repair supplies. */
    public int getInFlight(@NotNull WarRegion region, @Nullable Resource resource) {
        int inFlight = 0;
        for (ActiveCaravanRoute active : routing.getActiveRoutes()) {
            if (active.route().end() == region) {
                inFlight += resource == null ? active.supplies() : active.cargo().getOrDefault(resource, 0);
            }
        }
        return inFlight;
    }

    public int getRoom(@NotNull WarRegion region, @Nullable Resource resource) {
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        int space = resource == null ? tracker.getRepairSupplySpace() : tracker.getDepotSpace(resource);
        return Math.max(0, space - getInFlight(region, resource));
    }

    public int getRationStock(@NotNull Faction faction) {
        FStorage storage = faction.getStorage();
        return plugin.getWarUpgradeConfig().getSupplyRations().stream().mapToInt(storage::getResource).sum();
    }

    /** What the faction's muster order would send to its destination right now. */
    public @NotNull Shipment planMuster(@NotNull Faction faction) {
        MusterOrder order = faction.getMusterOrder();
        WarRegion destination = getDestination(faction);
        Map<Resource, Integer> wanted = new EnumMap<>(Resource.class);
        order.getShares().forEach((resource, share) -> wanted.put(resource, faction.getStorage().getResource(resource) * share / 100));
        int supplies = getRationStock(faction) * order.getSuppliesShare() / 100;
        return plan(faction, destination, wanted, supplies);
    }

    /**
     * Limits the wanted goods to town stock and depot room, then scales them down evenly
     * if they exceed the caravan size.
     */
    public @NotNull Shipment plan(@NotNull Faction faction, @Nullable WarRegion destination, @NotNull Map<Resource, Integer> wanted, int wantedSupplies) {
        return plan(faction.getAlliance(), destination, wanted, wantedSupplies, faction.getStorage()::getResource, getRationStock(faction));
    }

    private @NotNull Shipment plan(@Nullable Alliance alliance, @Nullable WarRegion destination, @NotNull Map<Resource, Integer> wanted, int wantedSupplies,
                                   @NotNull ToIntFunction<Resource> stock, int suppliesStock) {
        if (destination == null || alliance == null) {
            return new Shipment(SupplyRoute.NONE, Map.of(), 0);
        }
        SupplyRoute route = routing.findSupplyRoute(destination, alliance);
        Map<Resource, Integer> cargo = new EnumMap<>(Resource.class);
        for (Map.Entry<Resource, Integer> entry : wanted.entrySet()) {
            int amount = Math.min(entry.getValue(), Math.min(stock.applyAsInt(entry.getKey()), getRoom(destination, entry.getKey())));
            if (amount > 0) {
                cargo.put(entry.getKey(), amount);
            }
        }
        int supplies = Math.max(0, Math.min(wantedSupplies, Math.min(suppliesStock, getRoom(destination, null))));
        int total = supplies + cargo.values().stream().mapToInt(Integer::intValue).sum();
        int max = plugin.getLogisticsConfig().getMaxCargoPerCaravan();
        if (total > max) {
            double factor = max / (double) total;
            supplies = (int) Math.floor(supplies * factor);
            cargo.replaceAll((resource, amount) -> (int) Math.floor(amount * factor));
            cargo.values().removeIf(amount -> amount <= 0);
        }
        return new Shipment(route, cargo, supplies);
    }

    /* Sending */

    /**
     * Takes the shipment's goods from the town stock and starts the caravan.
     */
    public @NotNull Result send(@NotNull Faction faction, @Nullable WarRegion destination, @NotNull Shipment shipment) {
        if (destination == null) {
            return Result.NO_DESTINATION;
        }
        CaravanRoute route = shipment.route().route();
        if (route == null) {
            return Result.ofMissing(shipment.route().status());
        }
        if (shipment.total() <= 0) {
            return Result.NOTHING_TO_SEND;
        }
        FStorage storage = faction.getStorage();
        shipment.cargo().forEach(storage::removeResource);
        if (shipment.supplies() > 0) {
            takeRations(storage, shipment.supplies());
        }
        routing.startRoute(new ActiveCaravanRoute(route, shipment.supplies(), shipment.cargo(), faction.getId()), false);
        destination.getRegionalWarTracker().addContribution(faction, "supplies_sent", shipment.total());
        faction.notice(WarIcon.CART, FMessage.WAR_CARAVAN_DISPATCHED.message(shipment.describe(), route.start().getName(), destination.getName()));
        return Result.SENT;
    }

    /**
     * Removes rations from the storage, the most-stocked ration first so towns keep a varied diet.
     */
    public void takeRations(@NotNull FStorage storage, int amount) {
        int remaining = amount;
        for (Resource ration : plugin.getWarUpgradeConfig().getSupplyRations().stream()
                .sorted(Comparator.comparingInt(storage::getResource).reversed()).toList()) {
            int taken = Math.min(remaining, storage.getResource(ration));
            if (taken > 0) {
                storage.removeResource(ration, taken);
                remaining -= taken;
            }
            if (remaining <= 0) {
                break;
            }
        }
    }

    /* War chest */

    public @Nullable WarRegion getChestDestination(@NotNull Alliance alliance) {
        Region region = plugin.getRegionManager().getRegionById(alliance.getWarChest().getDestinationRegionId());
        if (!(region instanceof WarRegion warRegion) || warRegion.getAlliance() != alliance) {
            return null;
        }
        return warRegion;
    }

    /** What one caravan would carry from the war chest to the destination: as much of everything as fits. */
    public @NotNull Shipment planChest(@NotNull Alliance alliance, @Nullable WarRegion destination) {
        WarChest chest = alliance.getWarChest();
        return plan(alliance, destination, chest.getGoods(), chest.get(null), chest::get, chest.get(null));
    }

    /**
     * Takes one caravan load from the war chest and sends it to the chest's destination.
     *
     * @param sender the faction of the leader who sends it; it gets the contribution
     */
    public @NotNull Result sendChest(@NotNull Faction sender, @NotNull Alliance alliance) {
        WarRegion destination = getChestDestination(alliance);
        Shipment shipment = planChest(alliance, destination);
        if (destination == null) {
            return Result.NO_DESTINATION;
        }
        CaravanRoute route = shipment.route().route();
        if (route == null) {
            return Result.ofMissing(shipment.route().status());
        }
        if (shipment.total() <= 0) {
            return Result.NOTHING_TO_SEND;
        }
        WarChest chest = alliance.getWarChest();
        shipment.cargo().forEach(chest::remove);
        chest.remove(null, shipment.supplies());
        alliance.saveData();
        routing.startRoute(new ActiveCaravanRoute(route, shipment.supplies(), shipment.cargo(), sender.getId()), false);
        destination.getRegionalWarTracker().addContribution(sender, "supplies_sent", shipment.total());
        alliance.notice(WarIcon.CART, FMessage.WAR_CHEST_DISPATCHED.message(sender.getName(), shipment.describe(), route.start().getName(), destination.getName()));
        return Result.SENT;
    }

    /**
     * Moves goods from the town stock into the alliance war chest. {@code null} = rations, which become supplies.
     *
     * @return the amount that moved
     */
    public int donate(@NotNull Faction faction, @Nullable Resource resource, int amount) {
        Alliance alliance = faction.getAlliance();
        if (alliance == null) {
            return 0;
        }
        WarChest chest = alliance.getWarChest();
        int stock = resource == null ? getRationStock(faction) : faction.getStorage().getResource(resource);
        int moved = Math.min(Math.min(amount, stock), chest.getRoom(resource));
        if (moved <= 0) {
            return 0;
        }
        if (resource == null) {
            takeRations(faction.getStorage(), moved);
        } else {
            faction.getStorage().removeResource(resource, moved);
        }
        chest.add(resource, moved);
        faction.saveData();
        alliance.saveData();
        return moved;
    }

    /**
     * Moves the configured share of a disbanding town's war goods and rations into its alliance's war chest.
     */
    public void collectDisbandedTown(@NotNull Faction faction) {
        Alliance alliance = faction.getAlliance();
        double share = plugin.getLogisticsConfig().getWarChestDisbandedTownShare();
        if (alliance == null || share <= 0) {
            return;
        }
        WarChest chest = alliance.getWarChest();
        Map<String, Integer> moved = new LinkedHashMap<>();
        int supplies = chest.add(null, (int) Math.floor(getRationStock(faction) * share));
        if (supplies > 0) {
            takeRations(faction.getStorage(), supplies);
            moved.put(WarUpgradeConfig.SUPPLIES, supplies);
        }
        for (Resource resource : plugin.getWarUpgradeConfig().getMaterielResources()) {
            int added = chest.add(resource, (int) Math.floor(faction.getStorage().getResource(resource) * share));
            if (added > 0) {
                faction.getStorage().removeResource(resource, added);
                moved.put(resource.getId(), added);
            }
        }
        if (moved.isEmpty()) {
            return;
        }
        alliance.saveData();
        List<String> text = new ArrayList<>();
        moved.forEach((id, amount) -> text.add(amount + " " + id));
        alliance.notice(WarIcon.CART, FMessage.WAR_CHEST_DISBANDED_TOWN.message(faction.getName(), String.join(", ", text)));
    }

    /** Sends the muster order now and restarts its timer. */
    public @NotNull Result sendMusterNow(@NotNull Faction faction) {
        Shipment shipment = planMuster(faction);
        Result result = send(faction, getDestination(faction), shipment);
        if (result == Result.SENT) {
            faction.getMusterOrder().setLastDispatch(System.currentTimeMillis());
            faction.saveData();
        }
        return result;
    }

    /** Milliseconds until the next automatic caravan of this faction, 0 if it is due. */
    public long getTimeUntilNextDispatch(@NotNull Faction faction) {
        long interval = plugin.getLogisticsConfig().getDispatchIntervalMinutes() * 60_000L;
        return Math.max(0, faction.getMusterOrder().getLastDispatch() + interval - System.currentTimeMillis());
    }

    private record CampDeparture(Alliance alliance, long time) {
    }

    /** On war nights, camps supply the towers and castles of whoever holds them. */
    private void runCamps() {
        LogisticsConfig config = plugin.getLogisticsConfig();
        if (!plugin.getCurrentWarPhase().isAllowCapture() || config.getCampSupplies() <= 0) {
            departures.clear();
            return;
        }
        long now = System.currentTimeMillis();
        for (RegionCache cache : plugin.getRegionManager()) {
            for (Region region : cache) {
                if (!(region instanceof WarRegion camp) || camp.getRegionalWarTracker().getTier() != WarObjectiveTier.CAMP) {
                    continue;
                }
                Alliance alliance = camp.getAlliance();
                CampDeparture next = departures.get(camp);
                if (next == null || next.alliance() != alliance) {
                    // A new owner has to hold the camp for a while first
                    departures.put(camp, new CampDeparture(alliance, now + config.getCampIntervalMinutes() * 60_000L));
                } else if (alliance != null && now >= next.time() && supplyFrom(camp, alliance, config.getCampSupplies())) {
                    departures.put(camp, new CampDeparture(alliance, now + config.getCampIntervalMinutes() * 60_000L));
                }
            }
        }
    }

    private boolean supplyFrom(WarRegion camp, Alliance alliance, int supplies) {
        List<WarRegion> hungry = new ArrayList<>();
        for (RegionCache cache : plugin.getRegionManager()) {
            for (Region region : cache) {
                if (region instanceof WarRegion war && war.getAlliance() == alliance && war.getWorldId().equals(camp.getWorldId())
                        && war.getRegionalWarTracker().getTier() != WarObjectiveTier.CAMP && !war.getStructures().isEmpty() && getRoom(war, null) >= supplies) {
                    hungry.add(war);
                }
            }
        }
        hungry.sort(Comparator.comparingDouble((WarRegion war) -> getRoom(war, null) / (double) Math.max(1, war.getRegionalWarTracker().getDepotCapacity())).reversed());
        for (WarRegion destination : hungry) {
            SupplyRoute found = routing.findRoute(camp, destination);
            if (found.status() == CaravanRoutePlanner.Status.SEARCHING) {
                // Known soon
                return false;
            }
            if (found.route() != null) {
                Faction operator = camp.getRegionalWarTracker().getOperatingFaction();
                routing.startRoute(new ActiveCaravanRoute(found.route(), supplies, Map.of(), operator == null ? -1 : operator.getId()), false);
                return true;
            }
        }
        return false;
    }

    private void runMusterOrders() {
        LogisticsConfig config = plugin.getLogisticsConfig();
        for (Faction faction : plugin.getFactionCache()) {
            MusterOrder order = faction.getMusterOrder();
            if (!order.hasCargo() || order.getDestinationRegionId() < 0 || getTimeUntilNextDispatch(faction) > 0) {
                continue;
            }
            WarRegion destination = getDestination(faction);
            CaravanRoutePlanner.Status route = destination == null ? CaravanRoutePlanner.Status.NONE
                    : routing.findSupplyRoute(destination, faction.getAlliance()).status();
            if (route == CaravanRoutePlanner.Status.NONE) {
                Region lost = plugin.getRegionManager().getRegionById(order.getDestinationRegionId());
                order.setDestinationRegionId(-1);
                faction.notice(WarIcon.CART, FMessage.WAR_MUSTER_DESTINATION_LOST.message(lost == null ? "?" : lost.getName()));
                faction.saveData();
                continue;
            }
            if (route != CaravanRoutePlanner.Status.FOUND) {
                // Leaves as soon as the way is known
                continue;
            }
            // The timer restarts even when nothing leaves, so a full depot is checked once per interval.
            order.setLastDispatch(System.currentTimeMillis());
            Shipment shipment = planMuster(faction);
            if (shipment.total() >= config.getMinCargoPerCaravan()) {
                send(faction, destination, shipment);
            }
            faction.saveData();
        }
    }
}

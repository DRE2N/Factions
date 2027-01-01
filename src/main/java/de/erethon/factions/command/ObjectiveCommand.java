package de.erethon.factions.command;

import de.erethon.factions.war.hud.WarIcon;
import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.economy.FStorage;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.util.FPermissionUtil;
import de.erethon.factions.util.FBroadcastUtil;
import de.erethon.factions.economy.gui.FactionWarUi;
import de.erethon.factions.war.RegionalWarTracker;
import de.erethon.factions.war.WarObjectiveUpgrade;
import de.erethon.factions.war.WarUpgradeConfig;
import de.erethon.factions.war.entities.caravans.ActiveCaravanRoute;
import de.erethon.factions.war.logistics.SupplyDispatcher;
import de.erethon.factions.war.entities.caravans.CaravanRoute;
import de.erethon.factions.war.entities.caravans.CaravanRoutePlanner;
import de.erethon.factions.war.entities.caravans.CaravanRouting;
import de.erethon.factions.war.entities.caravans.SupplyRoute;
import de.erethon.factions.war.structure.CrystalWarStructure;
import de.erethon.factions.war.structure.WarCastleStructure;
import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

public class ObjectiveCommand extends FCommand {

    private static final List<String> SUBCOMMANDS = List.of("info", "claim", "upgrade", "supply", "repair", "debug");

    public ObjectiveCommand() {
        setCommand("objective");
        setAliases("obj");
        setMinMaxArgs(0, Integer.MAX_VALUE);
        setPermissionFromName();
        setFUsage(getCommand() + " [info|claim|upgrade|supply|repair|debug]");
        setDescription("War objective commands");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        String sub = args.length >= 2 ? args[1].toLowerCase() : "info";
        switch (sub) {
            case "info" -> sendInfo(sender, getWarRegion(sender, args.length >= 3 ? args[2] : null));
            case "claim" -> claim(sender, getWarRegion(sender, args.length >= 3 ? args[2] : null));
            case "upgrade" -> upgrade(sender, args, getWarRegion(sender, args.length >= 4 ? args[3] : null));
            case "supply" -> supply(sender, args, getWarRegion(sender, args.length >= 5 ? args[4] : null));
            case "repair" -> repair(sender, getWarRegion(sender, args.length >= 3 ? args[2] : null));
            case "debug" -> debug(sender, args, getWarRegion(sender, args.length >= 4 ? args[3] : null));
            default -> displayHelp(sender);
        }
    }

    private WarRegion getWarRegion(CommandSender sender, String arg) {
        Region region = arg == null ? getRegion(getFPlayer(sender)) : getRegion(arg);
        assure(region instanceof WarRegion, FMessage.ERROR_REGION_IS_NOT_A_WARZONE);
        return (WarRegion) region;
    }

    private void sendInfo(CommandSender sender, WarRegion region) {
        if (sender instanceof Player player) {
            de.erethon.factions.economy.gui.FactionEconomyUi.get().war().showRegion(player, region);
            return;
        }
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        Faction operator = tracker.getOperatingFaction();
        sender.sendMessage(FMessage.WAR_OBJECTIVE_INFO_NAME.message(region.getName()));
        sender.sendMessage(region.getAlliance() == null
                ? FMessage.WAR_OBJECTIVE_INFO_ALLIANCE_NONE.message()
                : FMessage.WAR_OBJECTIVE_INFO_ALLIANCE.message(region.getAlliance().getName()));
        sender.sendMessage(operator == null
                ? FMessage.WAR_OBJECTIVE_INFO_OPERATOR_NONE.message()
                : FMessage.WAR_OBJECTIVE_INFO_OPERATOR.message(operator.getName()));
        sender.sendMessage(FMessage.WAR_OBJECTIVE_INFO_TIER.message(tracker.getTier().name()));
        sender.sendMessage(FMessage.WAR_OBJECTIVE_INFO_POINT_VALUE.message(String.valueOf(tracker.getRegionValue())));
        sender.sendMessage(tracker.isCaptureUnlocked()
                ? FMessage.WAR_OBJECTIVE_INFO_CAPTURE_UNLOCKED_YES.message()
                : FMessage.WAR_OBJECTIVE_INFO_CAPTURE_UNLOCKED_NO.message());
        sender.sendMessage(tracker.isContested()
                ? FMessage.WAR_OBJECTIVE_INFO_CONTESTED_YES.message(formatPercent(tracker.getHighestCaptureProgressPercent()))
                : FMessage.WAR_OBJECTIVE_INFO_CONTESTED_NO.message(formatPercent(tracker.getHighestCaptureProgressPercent())));
        sender.sendMessage(waypointState(tracker));
        sender.sendMessage(FMessage.WAR_OBJECTIVE_INFO_REPAIR_SUPPLIES.message(tracker.getRepairSupplies() + "/" + tracker.getDepotCapacity()));
        sender.sendMessage(FMessage.WAR_OBJECTIVE_INFO_DEPOT.message(String.valueOf(tracker.getDepotCapacity()), CaravanRouting.describeCargo(tracker.getDepot())));
        sender.sendMessage(FMessage.WAR_OBJECTIVE_INFO_UPGRADES.message(Arrays.toString(Arrays.stream(WarObjectiveUpgrade.values()).filter(upgrade -> tracker.getUpgradeLevel(upgrade) > 0).map(upgrade -> upgrade.name() + "=" + tracker.getUpgradeLevel(upgrade)).toArray())));
        sender.sendMessage(FMessage.WAR_OBJECTIVE_INFO_CRYSTALS.message(String.valueOf(region.getStructures(CrystalWarStructure.class).values().stream().filter(c -> !c.isDepleted()).count())));
    }

    private void claim(CommandSender sender, WarRegion region) {
        FPlayer fPlayer = getFPlayer(sender);
        assurePlayerHasFaction(fPlayer);
        assureSenderHasModPerms(sender, fPlayer.getFaction());
        assure(region.getAlliance() == fPlayer.getAlliance(), FMessage.ERROR_PERMITLESS_ALLIANCE);
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        assure(tracker.getOperatingFaction() == null, FMessage.ERROR_REGION_ALREADY_OCCUPIED, region.getName());
        tracker.setOperatingFaction(fPlayer.getFaction());
        region.saveData();
        plugin.getWarHud().answer(sender, WarIcon.FLAG, FMessage.WAR_OBJECTIVE_CLAIMED.message(region.getName()));
    }

    private void upgrade(CommandSender sender, String[] args, WarRegion region) {
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        FPlayer fPlayer = getFPlayer(sender);
        if (args.length < 3) {
            if (sender instanceof Player player && fPlayer.getFaction() != null && fPlayer.getAlliance() == region.getAlliance()) {
                de.erethon.factions.economy.gui.FactionEconomyUi.get().war().showFront(player, region);
            } else {
                listUpgrades(sender, fPlayer, region);
            }
            return;
        }
        assurePlayerHasFaction(fPlayer);
        WarObjectiveUpgrade upgrade = WarObjectiveUpgrade.getByName(args[2]);
        assure(upgrade != null && FactionWarUi.upgrades().contains(upgrade), FMessage.ERROR_WAR_OBJECTIVE_TYPE_NOT_FOUND, args[2]);
        int level = tracker.getUpgradeLevel(upgrade) + 1;
        WarUpgradeConfig.UpgradeCost cost = tracker.getModifiedUpgradeCost(fPlayer.getAlliance(), upgrade, level);
        tracker.buyUpgrade(fPlayer.getFaction(), upgrade, level, fPlayer.getPlayer(), result -> {
            switch (result) {
                case NOT_OPERATOR -> sender.sendMessage(FMessage.ERROR_WAR_OBJECTIVE_NOT_OPERATOR.message(region.getName()));
                case NOT_SUPPORTED -> sender.sendMessage(FMessage.ERROR_WAR_OBJECTIVE_UPGRADE_UNSUPPORTED.message(upgrade.name()));
                case MAX_LEVEL -> sender.sendMessage(FMessage.ERROR_WAR_OBJECTIVE_UPGRADE_MAXED.message(upgrade.name()));
                case MISSING_DEPOT -> sender.sendMessage(FMessage.ERROR_WAR_OBJECTIVE_DEPOT_MISSING.message(String.join(", ", tracker.getMissingDepotCost(cost))));
                case MISSING_HERONE -> sender.sendMessage(FMessage.ERROR_FACTION_HAS_NOT_ENOUGH_MONEY.message(String.valueOf(cost.herone())));
                case OUTDATED -> listUpgrades(sender, fPlayer, region);
                case SUCCESS -> {
                    region.saveData();
                    plugin.getWarHud().answer(sender, WarIcon.HAMMER, FMessage.WAR_OBJECTIVE_UPGRADE_BOUGHT.message(upgrade.name(), region.getName()));
                    if (upgrade == WarObjectiveUpgrade.WAYPOINT) {
                        FBroadcastUtil.broadcastWar(WarIcon.FLAG, FMessage.WAR_OBJECTIVE_WAYPOINT_ENABLED, region.getName());
                    }
                }
            }
        });
    }

    private void listUpgrades(CommandSender sender, FPlayer fPlayer, WarRegion region) {
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        sender.sendMessage(FMessage.WAR_OBJECTIVE_UPGRADE_LIST_HEADER.message(region.getName()));
        for (WarObjectiveUpgrade upgrade : FactionWarUi.upgrades()) {
            if (upgrade == WarObjectiveUpgrade.WAYPOINT && !tracker.getTier().supportsWaypoint()) {
                continue;
            }
            int level = tracker.getUpgradeLevel(upgrade);
            String max = String.valueOf(tracker.getMaxUpgradeLevel(upgrade));
            WarUpgradeConfig.UpgradeCost next = tracker.getModifiedUpgradeCost(fPlayer == null ? null : fPlayer.getAlliance(), upgrade, level + 1);
            sender.sendMessage(next == null
                    ? FMessage.WAR_OBJECTIVE_UPGRADE_LIST_MAXED.message(upgrade.name(), String.valueOf(level), max)
                    : FMessage.WAR_OBJECTIVE_UPGRADE_LIST_ENTRY.message(upgrade.name(), String.valueOf(level), max, next.describe()));
        }
    }

    /**
     * /f objective supply <resource|supplies> <amount> [region]
     * Sends goods from the town stock to the objective's front depot by caravan.
     */
    private void supply(CommandSender sender, String[] args, WarRegion region) {
        assure(args.length >= 4, FMessage.ERROR_WAR_OBJECTIVE_UNKNOWN_CARGO, "");
        FPlayer fPlayer = getFPlayer(sender);
        assurePlayerHasFaction(fPlayer);
        Faction faction = fPlayer.getFaction();
        assureSenderHasModPerms(sender, faction);
        assure(region.getAlliance() != null && region.getAlliance() == faction.getAlliance(), FMessage.ERROR_PERMITLESS_ALLIANCE);
        boolean supplies = args[2].equalsIgnoreCase(WarUpgradeConfig.SUPPLIES);
        Resource resource = supplies ? null : Resource.getById(args[2]);
        assure(supplies || resource != null && !resource.isHidden(), FMessage.ERROR_WAR_OBJECTIVE_UNKNOWN_CARGO, args[2]);
        int amount = parseInt(args[3]);
        assure(amount > 0, FMessage.ERROR_WAR_OBJECTIVE_UNKNOWN_CARGO, args[3]);

        RegionalWarTracker tracker = region.getRegionalWarTracker();
        CaravanRouting routing = plugin.getWar().getCaravanRouting();
        SupplyRoute found = routing.findSupplyRoute(region, faction.getAlliance());
        assure(found.status() != CaravanRoutePlanner.Status.NONE, FMessage.ERROR_WAR_OBJECTIVE_NO_SUPPLY_ROUTE, region.getName());
        assure(found.status() != CaravanRoutePlanner.Status.SEARCHING, FMessage.WAR_MUSTER_ROUTE_SEARCHING);
        assure(found.route() != null, FMessage.WAR_MUSTER_ROUTE_UNAVAILABLE);
        CaravanRoute route = found.route();

        SupplyDispatcher dispatcher = plugin.getWar().getSupplyDispatcher();
        int space = dispatcher.getRoom(region, resource);
        String cargoName = supplies ? WarUpgradeConfig.SUPPLIES : resource.getId();
        assure(amount <= space, FMessage.ERROR_WAR_OBJECTIVE_DEPOT_FULL, region.getName(), String.valueOf(space), cargoName);

        FStorage storage = faction.getStorage();
        ActiveCaravanRoute caravan;
        if (supplies) {
            int available = dispatcher.getRationStock(faction);
            assure(available >= amount, FMessage.ERROR_WAR_OBJECTIVE_NOT_ENOUGH_STOCK, String.valueOf(available), cargoName);
            dispatcher.takeRations(storage, amount);
            caravan = new ActiveCaravanRoute(route, amount, Map.of(), faction.getId());
        } else {
            int available = storage.getResource(resource);
            assure(available >= amount, FMessage.ERROR_WAR_OBJECTIVE_NOT_ENOUGH_STOCK, String.valueOf(available), cargoName);
            storage.removeResource(resource, amount);
            caravan = new ActiveCaravanRoute(route, 0, Map.of(resource, amount), faction.getId());
        }
        routing.startRoute(caravan, false);
        tracker.addContribution(faction, "supplies_sent", amount);
        plugin.getWarHud().answer(sender, WarIcon.CART, FMessage.WAR_CARAVAN_DISPATCHED.message(amount + " " + cargoName, route.start().getName(), region.getName()));
    }

    private void repair(CommandSender sender, WarRegion region) {
        FPlayer fPlayer = getFPlayer(sender);
        assurePlayerHasFaction(fPlayer);
        assure(region.getAlliance() == fPlayer.getAlliance(), FMessage.ERROR_PERMITLESS_ALLIANCE);
        assure(region.getRegionalWarTracker().getRepairSupplies() > 0, FMessage.ERROR_NOT_ENOUGH_MONEY, "repair supplies");
        WarCastleStructure castle = region.getStructures(WarCastleStructure.class).values().stream().findFirst().orElse(null);
        assure(castle != null, FMessage.ERROR_WAR_OBJECTIVE_NOT_FOUND, "castle");
        if (!castle.startRepair()) {
            plugin.getWarHud().answer(sender, WarIcon.HAMMER, Component.translatable("factions.war.castle.intact"));
            return;
        }
        region.getRegionalWarTracker().addContribution(fPlayer.getFaction(), "repairs_started", 1);
        int repairScore = plugin.getScoringConfig().getRepairScore();
        if (repairScore > 0 && plugin.getCurrentWarPhase().isInfluencingScoring() && plugin.getWar() != null) {
            plugin.getWar().getScore().add(region.getAlliance(), repairScore, de.erethon.factions.war.WarScoreType.DEFENSE);
        }
        plugin.getWarCampaign().award(fPlayer, de.erethon.factions.war.campaign.TrackEvent.REPAIR);
        region.saveData();
        plugin.getWarHud().answer(sender, WarIcon.HAMMER, FMessage.WAR_OBJECTIVE_REPAIR_STARTED.message(region.getName()));
    }

    private Component waypointState(RegionalWarTracker tracker) {
        if (tracker.getWaypointSpawn() == null) {
            return FMessage.WAR_OBJECTIVE_INFO_WAYPOINT_NOT_SET.message();
        }
        if (tracker.getUpgradeLevel(WarObjectiveUpgrade.WAYPOINT) > 0) {
            return FMessage.WAR_OBJECTIVE_INFO_WAYPOINT_ENABLED.message();
        }
        return FMessage.WAR_OBJECTIVE_INFO_WAYPOINT_LOCKED.message();
    }

    private String formatPercent(double percent) {
        return String.format(java.util.Locale.ROOT, "%.1f", percent);
    }

    private void debug(CommandSender sender, String[] args, WarRegion region) {
        assure(FPermissionUtil.isBypass(sender), FMessage.ERROR_NO_PERMISSION);
        assure(args.length >= 3, FMessage.ERROR_WAR_OBJECTIVE_TYPE_NOT_FOUND, "");
        switch (args[2].toLowerCase()) {
            case "scoretick" -> plugin.getWar().getScore().rebuildPotentialPoints();
            case "deplete" -> region.getStructures(CrystalWarStructure.class).values().forEach(c -> c.forceDeplete());
            case "recharge" -> region.getStructures(CrystalWarStructure.class).values().forEach(CrystalWarStructure::restore);
            case "reset" -> region.getRegionalWarTracker().clearCycleState();
            default -> {
                displayHelp(sender);
                return;
            }
        }
        region.saveData();
        long crystals = region.getStructures(CrystalWarStructure.class).size();
        long charged = region.getStructures(CrystalWarStructure.class).values().stream().filter(c -> !c.isDepleted()).count();
        sender.sendMessage(Component.text("Objective debug action applied. Capture unlocked: "
                + region.getRegionalWarTracker().isCaptureUnlocked()
                + " (" + (crystals - charged) + "/" + crystals + " crystals depleted)."));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, String[] args) {
        if (args.length == 2) {
            return getTabList(SUBCOMMANDS, args[1]);
        }
        if (args.length == 3 && "upgrade".equalsIgnoreCase(args[1])) {
            return getTabList(FactionWarUi.upgrades().stream().map(Enum::name).toList(), args[2]);
        }
        if (args.length == 3 && "supply".equalsIgnoreCase(args[1])) {
            List<String> cargo = new java.util.ArrayList<>(Resource.visible().stream().map(Resource::getId).toList());
            cargo.add(0, WarUpgradeConfig.SUPPLIES);
            return getTabList(cargo, args[2]);
        }
        if (args.length == 5 && "supply".equalsIgnoreCase(args[1])) {
            if (sender instanceof Player player) {
                return getTabRegions(player, args[4]);
            }
            return getTabRegions(args[4]);
        }
        if (args.length == 3 && "debug".equalsIgnoreCase(args[1])) {
            return getTabList(List.of("scoretick", "deplete", "recharge", "reset"), args[2]);
        }
        if ((args.length == 3 && List.of("info", "claim", "repair").contains(args[1].toLowerCase()))
                || (args.length == 4 && List.of("upgrade", "debug").contains(args[1].toLowerCase()))) {
            if (sender instanceof Player player) {
                return getTabRegions(player, args[args.length - 1]);
            }
            return getTabRegions(args[args.length - 1]);
        }
        return null;
    }
}

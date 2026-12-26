package de.erethon.factions.economy.gui;

import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionCache;
import de.erethon.factions.region.RegionMap;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.util.FBroadcastUtil;
import de.erethon.factions.war.RegionalWarTracker;
import de.erethon.factions.war.WarObjectiveUpgrade;
import de.erethon.factions.war.WarUpgradeConfig;
import de.erethon.factions.war.campaign.CampaignConfig;
import de.erethon.factions.war.campaign.TrackEvent;
import de.erethon.factions.war.campaign.WarCampaign;
import de.erethon.factions.war.campaign.WarEffort;
import de.erethon.factions.war.campaign.WarTrack;
import de.erethon.factions.war.edict.Edict;
import de.erethon.factions.war.edict.EdictConfig;
import de.erethon.factions.war.edict.EdictPoll;
import de.erethon.factions.war.edict.EdictService;
import de.erethon.factions.war.entities.caravans.CaravanRouting;
import de.erethon.factions.war.logistics.MusterOrder;
import de.erethon.factions.war.logistics.SupplyDispatcher;
import de.erethon.factions.war.logistics.WarChest;
import de.erethon.rhea.Rhea;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * The war window of a faction: the muster order that feeds caravans to the front, and the
 * front depots with their upgrades. Everything the war commands do for logistics is reachable here.
 */
public final class FactionWarUi {
    private static final TextColor COPPER = FactionEconomyUi.COPPER;
    private static final TextColor SEA = FactionEconomyUi.SEA;
    private static final int ROWS = 5;
    /** Donation buttons of the war chest page; -1 donates everything that fits. */
    private static final int[] DONATIONS = {10, 50, 250, -1};

    private final FactionEconomyUi ui;
    private final Factions plugin = Factions.get();
    /** What the next page tells a player about their last click, as they do not see the chat behind it. */
    private final Map<UUID, Component> notices = new HashMap<>();

    FactionWarUi(FactionEconomyUi ui) {
        this.ui = ui;
    }

    /* Muster order */

    /**
     * @param selected index into {@link #goods()}; 0 is repair supplies
     */
    public void showLogistics(Player player, Faction faction, int listPage, int selected) {
        SupplyDispatcher dispatcher = plugin.getWar().getSupplyDispatcher();
        MusterOrder order = faction.getMusterOrder();
        List<Resource> goods = goods();
        int lastPage = Math.max(0, (goods.size() - 1) / ROWS);
        int current = Math.clamp(listPage, 0, lastPage);
        int chosen = Math.clamp(selected, 0, goods.size() - 1);
        Resource good = goods.get(chosen);
        boolean canEdit = canEdit(player, faction);

        Rhea.DialogBuilder page = ui.warPage(player, faction, "logistics", "logistics_title",
                click -> showLogistics(click, faction, current, chosen));
        tabs(player, faction, page);
        ui.put(page, "list_heading", ui.tr(player, "muster_goods"));
        for (int i = 0; i < ROWS && current * ROWS + i < goods.size(); i++) {
            int index = current * ROWS + i;
            Resource row = goods.get(index);
            Component label = goodName(player, row).append(Component.text("  " + share(order, row) + "%"));
            ui.put(page, "row_" + i, index == chosen ? label.color(COPPER) : label);
            page.action("good:" + i, click -> showLogistics(click, faction, current, index));
        }
        ui.pager(player, page, current, lastPage,
                click -> showLogistics(click, faction, current - 1, (current - 1) * ROWS),
                click -> showLogistics(click, faction, current + 1, (current + 1) * ROWS));

        SupplyDispatcher.Shipment plan = dispatcher.planMuster(faction);
        int stock = good == null ? dispatcher.getRationStock(faction) : faction.getStorage().getResource(good);
        int planned = good == null ? plan.supplies() : plan.cargo().getOrDefault(good, 0);
        ui.put(page, "detail_title", goodName(player, good));
        ui.put(page, "detail_0", ui.tr(player, "muster_stock", Component.text(stock), Component.text(planned)));
        if (good == null) {
            Component rations = ui.tr(player, "muster_rations");
            for (Resource ration : plugin.getWarUpgradeConfig().getSupplyRations()) {
                rations = rations.append(Component.newline()).append(ui.local(player, ration.displayName()))
                        .append(Component.text(" " + faction.getStorage().getResource(ration)));
            }
            page.hover("good:" + (chosen - current * ROWS), rations);
        }
        ui.put(page, "subheading", ui.tr(player, "muster_share_heading"));
        List<Integer> options = plugin.getLogisticsConfig().getShareOptions();
        for (int i = 0; i < options.size(); i++) {
            int value = options.get(i);
            Component label = ui.tr(player, "muster_share_option", Component.text(value));
            ui.put(page, "option_" + i, share(order, good) == value ? label.color(COPPER) : label);
            page.action("share:" + i, click -> {
                if (!canEdit(click, faction)) {
                    tell(click, FMessage.WAR_MUSTER_NO_PERMISSION.message());
                } else {
                    setShare(order, good, value);
                    faction.saveData();
                }
                showLogistics(click, faction, current, chosen);
            });
        }

        WarRegion destination = dispatcher.getDestination(faction);
        ui.put(page, "detail_1", destination == null ? ui.tr(player, "muster_no_front")
                : ui.tr(player, "muster_front", Component.text(destination.getName())));
        ui.put(page, "detail_2", nextCaravan(player, faction, destination, plan));
        ui.put(page, "detail_note", canEdit ? ui.tr(player, "muster_interval", Component.text(plugin.getLogisticsConfig().getDispatchIntervalMinutes()))
                : ui.tr(player, "muster_read_only"));
        page.hover("muster:note", ui.tr(player, "muster_help", Component.text(plugin.getLogisticsConfig().getMinCargoPerCaravan()),
                Component.text(plugin.getLogisticsConfig().getMaxCargoPerCaravan())));

        List<WarRegion> destinations = dispatcher.getDestinations(faction.getAlliance());
        ui.put(page, "settings_button", ui.tr(player, "muster_change_front"));
        page.hover("muster:front", destinations.isEmpty() ? ui.tr(player, "muster_no_routes")
                : ui.tr(player, "muster_fronts", Component.text(destinations.size())));
        page.action("muster:front", click -> {
            if (!canEdit(click, faction)) {
                tell(click, FMessage.WAR_MUSTER_NO_PERMISSION.message());
            } else if (destinations.isEmpty()) {
                tell(click, FMessage.WAR_MUSTER_NO_ROUTE.message());
            } else {
                if (chooseFront(click, faction, destinations, destination, false)) {
                    return;
                }
                int at = destination == null ? -1 : destinations.indexOf(destination);
                order.setDestinationRegionId(destinations.get((at + 1) % destinations.size()).getId());
                faction.saveData();
            }
            showLogistics(click, faction, current, chosen);
        });
        ui.put(page, "button", ui.tr(player, "muster_send_now"));
        page.hover("muster:send", ui.tr(player, "muster_send_hover", Component.text(plan.describe())));
        page.action("muster:send", click -> {
            if (!canEdit(click, faction)) {
                tell(click, FMessage.WAR_MUSTER_NO_PERMISSION.message());
            } else {
                SupplyDispatcher.Shipment shipment = dispatcher.planMuster(faction);
                tell(click, sendResult(click, dispatcher.sendMusterNow(faction), shipment, FMessage.WAR_MUSTER_NOTHING_TO_SEND));
            }
            showLogistics(click, faction, current, chosen);
        });
        page.show(player);
    }

    private Component nextCaravan(Player player, Faction faction, WarRegion destination, SupplyDispatcher.Shipment plan) {
        if (destination == null || !faction.getMusterOrder().hasCargo()) {
            return ui.tr(player, "muster_idle");
        }
        Component problem = routeProblem(player, plan);
        if (problem != null) {
            return problem;
        }
        long minutes = (plugin.getWar().getSupplyDispatcher().getTimeUntilNextDispatch(faction) + 59_999) / 60_000;
        Component amount = Component.text(plan.total(), plan.total() >= plugin.getLogisticsConfig().getMinCargoPerCaravan() ? SEA : NamedTextColor.RED);
        return minutes <= 0 ? ui.tr(player, "muster_due", amount) : ui.tr(player, "muster_next", Component.text(minutes), amount);
    }

    /** @param shipment what was planned right before it was sent */
    private Component sendResult(Player player, SupplyDispatcher.Result result, SupplyDispatcher.Shipment shipment, FMessage nothingToSend) {
        return switch (result) {
            case NO_DESTINATION -> FMessage.WAR_MUSTER_NO_DESTINATION.message();
            case NO_ROUTE -> FMessage.WAR_MUSTER_NO_ROUTE.message();
            case ROUTE_SEARCHING -> FMessage.WAR_MUSTER_ROUTE_SEARCHING.message();
            case ROUTE_UNAVAILABLE -> FMessage.WAR_MUSTER_ROUTE_UNAVAILABLE.message();
            case NOTHING_TO_SEND -> nothingToSend.message();
            case SENT -> ui.tr(player, "muster_sent", Component.text(shipment.route().route().end().getName()),
                    Component.text(shipment.describe())).color(NamedTextColor.GREEN);
        };
    }

    /** @return why no caravan can leave, null if its way is known */
    private Component routeProblem(Player player, SupplyDispatcher.Shipment plan) {
        return switch (plan.route().status()) {
            case FOUND -> null;
            case SEARCHING -> ui.tr(player, "muster_route_searching");
            case UNAVAILABLE -> ui.tr(player, "muster_route_unavailable");
            case NONE -> ui.tr(player, "muster_route_none");
        };
    }

    /** Repair supplies first (as {@code null}), then the goods upgrades ask for. */
    private List<Resource> goods() {
        List<Resource> goods = new ArrayList<>();
        goods.add(null);
        goods.addAll(plugin.getWarUpgradeConfig().getMaterielResources());
        return goods;
    }

    private Component goodName(Player player, Resource good) {
        return good == null ? ui.tr(player, "muster_supplies") : ui.local(player, good.displayName());
    }

    private int share(MusterOrder order, Resource good) {
        return good == null ? order.getSuppliesShare() : order.getShare(good);
    }

    private void setShare(MusterOrder order, Resource good, int value) {
        if (good == null) {
            order.setSuppliesShare(value);
        } else {
            order.setShare(good, value);
        }
    }

    private boolean canEdit(Player player, Faction faction) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        return fPlayer != null && faction.isPrivileged(fPlayer);
    }

    /* Choosing a front on the map */

    /**
     * @param chest whether it is about the war chest of the alliance, otherwise about the goods of the faction
     * @return why the player can not send caravans to this region, null if they can
     */
    public @Nullable Component getFrontProblem(@NotNull Player player, @NotNull Faction faction, @NotNull WarRegion region, boolean chest) {
        if (chest ? !isLeader(player, faction) : !canEdit(player, faction)) {
            return (chest ? FMessage.WAR_CHEST_NO_SEND_PERMISSION : FMessage.WAR_MUSTER_NO_PERMISSION).message();
        }
        Alliance alliance = faction.getAlliance();
        if (alliance == null || region.getAlliance() != alliance) {
            return FMessage.ERROR_PERMITLESS_ALLIANCE.message();
        }
        return plugin.getWar().getSupplyDispatcher().getDestinations(alliance).contains(region) ? null : FMessage.WAR_MUSTER_NO_ROUTE.message();
    }

    /** @return whether the caravans go to this region already */
    public boolean isFront(@NotNull Faction faction, @NotNull WarRegion region, boolean chest) {
        SupplyDispatcher dispatcher = plugin.getWar().getSupplyDispatcher();
        return region == (!chest ? dispatcher.getDestination(faction)
                : faction.getAlliance() == null ? null : dispatcher.getChestDestination(faction.getAlliance()));
    }

    /** Sends the caravans to this region from now on, if the player may do that, and opens the page about them. */
    public void setFront(@NotNull Player player, @NotNull Faction faction, @NotNull WarRegion region, boolean chest) {
        if (!isFront(faction, region, chest)) {
            Component problem = getFrontProblem(player, faction, region, chest);
            if (problem != null) {
                tell(player, problem);
            } else if (chest) {
                faction.getAlliance().getWarChest().setDestinationRegionId(region.getId());
                faction.getAlliance().saveData();
            } else {
                faction.getMusterOrder().setDestinationRegionId(region.getId());
                faction.saveData();
            }
        }
        if (chest) {
            showChest(player, faction, 0, 0);
        } else {
            showLogistics(player, faction, 0, 0);
        }
    }

    private boolean chooseFront(Player player, Faction faction, List<WarRegion> choices, WarRegion current, boolean chest) {
        return choose(player, ui.tr(player, chest ? "map_chest" : "map_muster"), choices, current,
                (click, region) -> setFront(click, faction, region, chest));
    }

    /** The front depots, to click on if there is a map. */
    public void chooseDepot(@NotNull Player player, @NotNull Faction faction) {
        if (!choose(player, ui.tr(player, "map_front"), fronts(faction), null, (click, region) -> showFront(click, faction, 0, region))) {
            showFront(player, faction, 0, null);
        }
    }

    private boolean choose(Player player, Component title, List<WarRegion> choices, WarRegion current, BiConsumer<Player, WarRegion> chosen) {
        RegionMap map = Bukkit.getServicesManager().load(RegionMap.class);
        if (map == null || choices.isEmpty() || !map.choose(player, title, choices, current, (click, region) -> chosen.accept(click, (WarRegion) region))) {
            return false;
        }
        player.closeDialog();
        return true;
    }

    /* War chest */

    /**
     * @param selected index into {@link #goods()}; 0 is repair supplies
     */
    public void showChest(Player player, Faction faction, int listPage, int selected) {
        Alliance alliance = faction.getAlliance();
        if (alliance == null) {
            tell(player, FMessage.ERROR_PLAYER_IS_NOT_IN_AN_ALLIANCE.message());
            showLogistics(player, faction, 0, 0);
            return;
        }
        SupplyDispatcher dispatcher = plugin.getWar().getSupplyDispatcher();
        WarChest chest = alliance.getWarChest();
        List<Resource> goods = goods();
        int lastPage = Math.max(0, (goods.size() - 1) / ROWS);
        int current = Math.clamp(listPage, 0, lastPage);
        int chosen = Math.clamp(selected, 0, goods.size() - 1);
        Resource good = goods.get(chosen);
        boolean canDonate = canEdit(player, faction);
        boolean canSend = isLeader(player, faction);

        Rhea.DialogBuilder page = ui.warPage(player, faction, "chest", "chest_title",
                click -> showChest(click, faction, current, chosen));
        tabs(player, faction, page);
        ui.put(page, "list_heading", ui.tr(player, "chest_goods", Component.text(alliance.getName())));
        for (int i = 0; i < ROWS && current * ROWS + i < goods.size(); i++) {
            int index = current * ROWS + i;
            Resource row = goods.get(index);
            Component label = goodName(player, row).append(Component.text("  " + chest.get(row)));
            ui.put(page, "row_" + i, index == chosen ? label.color(COPPER) : label);
            page.action("good:" + i, click -> showChest(click, faction, current, index));
        }
        ui.pager(player, page, current, lastPage,
                click -> showChest(click, faction, current - 1, (current - 1) * ROWS),
                click -> showChest(click, faction, current + 1, (current + 1) * ROWS));

        int stock = good == null ? dispatcher.getRationStock(faction) : faction.getStorage().getResource(good);
        ui.put(page, "detail_title", goodName(player, good));
        ui.put(page, "detail_0", ui.tr(player, "chest_stock", Component.text(chest.get(good)), Component.text(chest.getCapacity()), Component.text(stock)));
        ui.put(page, "subheading", ui.tr(player, "chest_donate_heading"));
        for (int i = 0; i < DONATIONS.length; i++) {
            int amount = DONATIONS[i];
            ui.put(page, "option_" + i, amount < 0 ? ui.tr(player, "chest_donate_all") : ui.tr(player, "chest_donate_option", Component.text(amount)));
            page.action("donate:" + i, click -> {
                if (!canEdit(click, faction)) {
                    tell(click, FMessage.WAR_CHEST_NO_DONATE_PERMISSION.message());
                } else {
                    int moved = dispatcher.donate(faction, good, amount < 0 ? Integer.MAX_VALUE : amount);
                    if (moved <= 0) {
                        tell(click, FMessage.WAR_CHEST_NOTHING_DONATED.message());
                    } else {
                        Component donated = FMessage.WAR_CHEST_DONATED.message(Component.text(faction.getName()), Component.text(moved), goodName(click, good));
                        alliance.sendMessage(donated);
                        tell(click, donated);
                        plugin.getWarCampaign().award(plugin.getFPlayerCache().getByPlayer(click), TrackEvent.DONATION, moved / 10);
                    }
                }
                showChest(click, faction, current, chosen);
            });
        }

        WarRegion destination = dispatcher.getChestDestination(alliance);
        SupplyDispatcher.Shipment plan = dispatcher.planChest(alliance, destination);
        ui.put(page, "detail_1", destination == null ? ui.tr(player, "muster_no_front")
                : ui.tr(player, "muster_front", Component.text(destination.getName())));
        Component problem = destination == null ? null : routeProblem(player, plan);
        ui.put(page, "detail_2", problem != null ? problem : ui.tr(player, "chest_next_load", Component.text(plan.total())));
        ui.put(page, "detail_note", canSend ? ui.tr(player, "chest_leader_note") : canDonate ? ui.tr(player, "chest_mod_note") : ui.tr(player, "muster_read_only"));
        page.hover("chest:note", ui.tr(player, "chest_help", Component.text(plugin.getLogisticsConfig().getMaxCargoPerCaravan())));

        List<WarRegion> destinations = dispatcher.getDestinations(alliance);
        ui.put(page, "settings_button", ui.tr(player, "muster_change_front"));
        page.hover("chest:front", destinations.isEmpty() ? ui.tr(player, "muster_no_routes")
                : ui.tr(player, "muster_fronts", Component.text(destinations.size())));
        page.action("chest:front", click -> {
            if (!isLeader(click, faction)) {
                tell(click, FMessage.WAR_CHEST_NO_SEND_PERMISSION.message());
            } else if (destinations.isEmpty()) {
                tell(click, FMessage.WAR_MUSTER_NO_ROUTE.message());
            } else {
                if (chooseFront(click, faction, destinations, destination, true)) {
                    return;
                }
                int at = destination == null ? -1 : destinations.indexOf(destination);
                chest.setDestinationRegionId(destinations.get((at + 1) % destinations.size()).getId());
                alliance.saveData();
            }
            showChest(click, faction, current, chosen);
        });
        ui.put(page, "button", ui.tr(player, "chest_send"));
        page.hover("chest:send", ui.tr(player, "chest_send_hover", Component.text(plan.describe())));
        page.action("chest:send", click -> {
            if (!isLeader(click, faction)) {
                tell(click, FMessage.WAR_CHEST_NO_SEND_PERMISSION.message());
            } else {
                SupplyDispatcher.Shipment shipment = dispatcher.planChest(alliance, dispatcher.getChestDestination(alliance));
                tell(click, sendResult(click, dispatcher.sendChest(faction, alliance), shipment, FMessage.WAR_CHEST_EMPTY));
            }
            showChest(click, faction, current, chosen);
        });
        page.show(player);
    }

    private boolean isLeader(Player player, Faction faction) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        return fPlayer != null && (faction.isAdmin(fPlayer) || fPlayer.isBypass());
    }

    /* War effort board */

    /**
     * @param selected index into the board goals of war/campaign.yml
     */
    public void showEffort(Player player, Faction faction, int listPage, int selected) {
        Alliance alliance = faction.getAlliance();
        if (alliance == null) {
            tell(player, FMessage.ERROR_PLAYER_IS_NOT_IN_AN_ALLIANCE.message());
            showLogistics(player, faction, 0, 0);
            return;
        }
        WarCampaign campaign = plugin.getWarCampaign();
        CampaignConfig config = campaign.getConfig();
        WarEffort effort = alliance.getWarEffort();
        boolean leading = campaign.isLeading(alliance);
        List<CampaignConfig.Tier> tiers = config.getTiers();
        int tier = campaign.getTier(alliance);
        int nextIndex = Math.min(tier, Math.max(0, tiers.size() - 1));
        List<String> goals = new ArrayList<>(config.getGoals().keySet());

        Rhea.DialogBuilder page = ui.warPage(player, faction, "effort", "effort_title",
                click -> showEffort(click, faction, listPage, selected));
        tabs(player, faction, page);
        ui.put(page, "list_heading", ui.tr(player, "effort_goals", Component.text(alliance.getName())));
        int lastPage = Math.max(0, (goals.size() - 1) / ROWS);
        int current = Math.clamp(listPage, 0, lastPage);
        int chosen = goals.isEmpty() ? 0 : Math.clamp(selected, 0, goals.size() - 1);
        for (int i = 0; i < ROWS && current * ROWS + i < goals.size(); i++) {
            int index = current * ROWS + i;
            String row = goals.get(index);
            long needed = WarEffort.required(config, config.getGoals().get(row), nextIndex, leading);
            Component label = effortGoodName(player, row).append(Component.text("  " + effort.get(row) + "/" + needed));
            ui.put(page, "row_" + i, index == chosen ? label.color(COPPER) : label);
            page.action("good:" + i, click -> showEffort(click, faction, current, index));
        }
        ui.pager(player, page, current, lastPage,
                click -> showEffort(click, faction, current - 1, (current - 1) * ROWS),
                click -> showEffort(click, faction, current + 1, (current + 1) * ROWS));

        if (!goals.isEmpty()) {
            String good = goals.get(chosen);
            Resource resource = good.equals(CampaignConfig.SUPPLIES) ? null : Resource.getById(good);
            SupplyDispatcher dispatcher = plugin.getWar().getSupplyDispatcher();
            int stock = resource == null ? dispatcher.getRationStock(faction) : faction.getStorage().getResource(resource);
            long needed = WarEffort.required(config, config.getGoals().get(good), nextIndex, leading);
            ui.put(page, "detail_title", effortGoodName(player, good));
            ui.put(page, "detail_0", ui.tr(player, "effort_stock", Component.text(effort.get(good)), Component.text(needed), Component.text(stock)));
            ui.put(page, "subheading", ui.tr(player, "effort_donate_heading",
                    Component.text(effort.getTownAllowance(faction.getId(), config.getDailyTownCap()))));
            for (int i = 0; i < DONATIONS.length; i++) {
                int amount = DONATIONS[i];
                ui.put(page, "option_" + i, amount < 0 ? ui.tr(player, "chest_donate_all") : ui.tr(player, "chest_donate_option", Component.text(amount)));
                page.action("donate:" + i, click -> {
                    if (!canEdit(click, faction)) {
                        tell(click, FMessage.WAR_CHEST_NO_DONATE_PERMISSION.message());
                    } else {
                        int moved = campaign.donate(faction, plugin.getFPlayerCache().getByPlayer(click), good, amount < 0 ? Integer.MAX_VALUE : amount);
                        if (moved <= 0) {
                            tell(click, FMessage.WAR_EFFORT_NOTHING_DONATED.message());
                        } else {
                            Component donated = FMessage.WAR_EFFORT_DONATED.message(Component.text(faction.getName()), Component.text(moved), effortGoodName(click, good));
                            alliance.sendMessage(donated);
                            tell(click, donated);
                        }
                    }
                    showEffort(click, faction, current, chosen);
                });
            }
        } else {
            ui.put(page, "detail_title", ui.tr(player, "effort_no_goals"));
        }

        ui.put(page, "detail_1", ui.tr(player, "effort_tier", Component.text(tier), Component.text(tiers.size()),
                tier == 0 ? ui.tr(player, "effort_tier_none") : Component.text(tiers.get(tier - 1).name())));
        ui.put(page, "detail_2", tier >= tiers.size() ? ui.tr(player, "effort_all_tiers")
                : ui.tr(player, "effort_next", Component.text((int) Math.floor(effort.getProgressToNext(config, leading) * 100)),
                Component.text(tiers.get(tier).name())));
        ui.put(page, "detail_note", ui.tr(player, "effort_note"));
        page.hover("effort:note", effortHelp(player, campaign, alliance));

        List<CampaignConfig.NodeType> nodes = campaign.getHeldNodes(alliance);
        ui.put(page, "settings_button", ui.tr(player, "effort_nodes", Component.text(nodes.size())));
        List<Component> nodeLines = new ArrayList<>();
        nodeLines.add(ui.tr(player, "effort_nodes_help"));
        for (CampaignConfig.NodeType node : nodes) {
            List<String> produce = new ArrayList<>();
            node.production().forEach((resource, amount) -> produce.add(amount + " " + resource.getId()));
            nodeLines.add(Component.text("• " + node.displayName() + ": " + String.join(", ", produce), COPPER));
        }
        if (nodes.isEmpty()) {
            nodeLines.add(ui.tr(player, "effort_no_nodes"));
        }
        page.hover("effort:nodes", Component.join(JoinConfiguration.newlines(), nodeLines));
        page.show(player);
    }

    /* Imperial edicts */

    /**
     * The edict pool of war/edicts.yml: what is enacted, and the emperor's vote while it is open.
     *
     * @param selected index into the edict pool
     */
    public void showEdicts(Player player, Faction faction, int listPage, int selected) {
        EdictService service = plugin.getEdictService();
        EdictConfig config = plugin.getEdictConfig();
        List<Edict> edicts = new ArrayList<>(config.getEdicts().values());
        boolean german = player.locale().getLanguage().equals("de");
        Alliance emperor = service.getEmperor();
        EdictPoll poll = emperor == null || !(emperor.getPolls().get(EdictPoll.NAME) instanceof EdictPoll open) || !open.isOpen() ? null : open;
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);

        Rhea.DialogBuilder page = ui.warPage(player, faction, "edicts", "edicts_title",
                click -> showEdicts(click, faction, listPage, selected));
        tabs(player, faction, page);
        ui.put(page, "list_heading", emperor == null ? ui.tr(player, "edicts_no_emperor")
                : ui.tr(player, "edicts_heading", emperor.getColoredName()));
        int lastPage = Math.max(0, (edicts.size() - 1) / ROWS);
        int current = Math.clamp(listPage, 0, lastPage);
        int chosen = edicts.isEmpty() ? 0 : Math.clamp(selected, 0, edicts.size() - 1);
        for (int i = 0; i < ROWS && current * ROWS + i < edicts.size(); i++) {
            int index = current * ROWS + i;
            Edict row = edicts.get(index);
            String mark = service.isActive(row.id()) ? "\u2726 " : poll != null && !row.always() ? poll.getVotes(row.id()) + "  " : "";
            Component label = Component.text(mark + row.name(german));
            ui.put(page, "row_" + i, index == chosen ? label.color(COPPER) : service.isActive(row.id()) ? label.color(SEA) : label);
            page.action("good:" + i, click -> showEdicts(click, faction, current, index));
        }
        ui.pager(player, page, current, lastPage,
                click -> showEdicts(click, faction, current - 1, (current - 1) * ROWS),
                click -> showEdicts(click, faction, current + 1, (current + 1) * ROWS));

        if (edicts.isEmpty()) {
            ui.put(page, "detail_title", ui.tr(player, "edicts_none"));
        } else {
            Edict edict = edicts.get(chosen);
            ui.put(page, "detail_title", Component.text(edict.name(german)));
            ui.put(page, "detail_0", Component.text(edict.description(german)));
            page.hover("good:" + (chosen - current * ROWS), ui.tr(player, "edicts_effect", edictEffect(player, edict),
                    ui.tr(player, "edicts_target_" + edict.target().name().toLowerCase(Locale.ROOT))));
            ui.put(page, "subheading", poll != null ? ui.tr(player, "edicts_vote_heading", Component.text(config.getEdictsPerReign()))
                    : ui.tr(player, "edicts_effect", edictEffect(player, edict),
                    ui.tr(player, "edicts_target_" + edict.target().name().toLowerCase(Locale.ROOT))));
            if (poll != null && !edict.always()) {
                boolean voted = fPlayer != null && hasVote(poll, edict.id(), fPlayer);
                ui.put(page, "option_0", ui.tr(player, voted ? "edicts_unvote" : "edicts_vote", Component.text(poll.getVotes(edict.id()))));
                page.action("donate:0", click -> {
                    FPlayer voter = plugin.getFPlayerCache().getByPlayer(click);
                    if (voter == null || !poll.canParticipate(voter)) {
                        tell(click, FMessage.WAR_EDICT_VOTE_NOT_ALLOWED.message());
                    } else if (poll.toggleVote(voter, edict.id())) {
                        tell(click, FMessage.WAR_EDICT_VOTE_SET.message(edict.name(german)));
                    } else {
                        tell(click, FMessage.WAR_EDICT_VOTE_REMOVED.message(edict.name(german)));
                    }
                    showEdicts(click, faction, current, chosen);
                });
            }
        }

        List<Edict> active = service.getActive();
        ui.put(page, "detail_1", active.isEmpty() ? ui.tr(player, "edicts_active_none")
                : ui.tr(player, "edicts_active", Component.text(String.join(", ", active.stream().map(e -> e.name(german)).toList()))));
        ui.put(page, "detail_2", poll != null ? ui.tr(player, "edicts_poll_open", Component.text(Math.max(0, (poll.getCloseTime() - System.currentTimeMillis()) / 3_600_000L)))
                : ui.tr(player, "edicts_poll_closed"));
        ui.put(page, "detail_note", ui.tr(player, "edicts_note"));
        page.hover("effort:note", ui.tr(player, "edicts_help", Component.text(config.getEdictsPerReign())));
        int revenge = (int) Math.round(service.getRevengeDiscount(faction.getAlliance()) * 100);
        ui.put(page, "settings_button", ui.tr(player, "edicts_revenge", Component.text(revenge)));
        page.hover("effort:nodes", ui.tr(player, "edicts_revenge_help", Component.text((int) Math.round(config.getRevengeDiscount() * 100))));
        page.show(player);
    }

    private Component edictEffect(Player player, Edict edict) {
        String value = edict.effect().isPercent()
                ? (edict.value() >= 0 ? "+" : "") + Math.round(edict.value() * 100) + "%"
                : String.valueOf(Math.round(edict.value()));
        return ui.tr(player, "edicts_effect_" + edict.effect().name().toLowerCase(Locale.ROOT), Component.text(value));
    }

    private static boolean hasVote(EdictPoll poll, String id, FPlayer fPlayer) {
        for (var entry : poll.getEntries()) {
            if (entry.getSubject().equals(id)) {
                return entry.containsVote(fPlayer.getUniqueId());
            }
        }
        return false;
    }

    private Component effortGoodName(Player player, String good) {
        return goodName(player, good.equals(CampaignConfig.SUPPLIES) ? null : Resource.getById(good));
    }

    private Component effortHelp(Player player, WarCampaign campaign, Alliance alliance) {
        CampaignConfig config = campaign.getConfig();
        List<Component> lines = new ArrayList<>();
        int tier = campaign.getTier(alliance);
        lines.add(ui.tr(player, "effort_bonus", Component.text(campaign.getChestCapacityBonus(alliance)),
                Component.text(tier == 0 ? 0 : (int) Math.round(sumNodeBonus(config, tier) * 100)),
                Component.text((int) Math.round(campaign.getUpgradeDiscount(alliance) * 100))));
        lines.add(ui.tr(player, "effort_help", Component.text(config.getDailyTownCap())));
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        if (fPlayer != null) {
            for (WarTrack track : WarTrack.values()) {
                int points = fPlayer.getTrackPoints(track, campaign.getSeason());
                String title = config.getTitle(track, points);
                int next = config.getNextTitlePoints(track, points);
                lines.add(ui.tr(player, "effort_track", Component.translatable("factions.war.track." + track.key()),
                        Component.text(points), Component.text(title == null ? "-" : title),
                        next < 0 ? Component.text("-") : Component.text(next)));
            }
        }
        return Component.join(JoinConfiguration.newlines(), lines);
    }

    private static double sumNodeBonus(CampaignConfig config, int tier) {
        double sum = 0;
        for (int i = 0; i < tier && i < config.getTiers().size(); i++) {
            sum += config.getTiers().get(i).nodeProduction();
        }
        return sum;
    }

    /* Front depots */

    public void showFront(Player player, Faction faction, int listPage, WarRegion selected) {
        List<WarRegion> regions = fronts(faction);
        int lastPage = Math.max(0, (regions.size() - 1) / ROWS);
        int current = Math.clamp(listPage, 0, lastPage);
        WarRegion region = selected != null && regions.contains(selected) ? selected
                : regions.isEmpty() ? null : regions.get(Math.min(current * ROWS, regions.size() - 1));

        Rhea.DialogBuilder page = ui.warPage(player, faction, "front", "front_title",
                click -> showFront(click, faction, current, region));
        tabs(player, faction, page);
        ui.put(page, "list_heading", ui.tr(player, "front_regions"));
        for (int i = 0; i < ROWS && current * ROWS + i < regions.size(); i++) {
            WarRegion row = regions.get(current * ROWS + i);
            Component label = Component.text(row.getName());
            if (row.getRegionalWarTracker().getOperatingFaction() == faction) {
                label = label.append(Component.text("  ★", COPPER));
            }
            ui.put(page, "row_" + i, row == region ? label.color(COPPER) : label);
            page.action("region:" + i, click -> showFront(click, faction, current, row));
        }
        ui.pager(player, page, current, lastPage,
                click -> showFront(click, faction, current - 1, null),
                click -> showFront(click, faction, current + 1, null));
        if (region == null) {
            ui.put(page, "detail_title", ui.tr(player, "front_none"));
            page.show(player);
            return;
        }

        RegionalWarTracker tracker = region.getRegionalWarTracker();
        int supplies = tracker.getRepairSupplies();
        int supplyCapacity = supplies + tracker.getRepairSupplySpace();
        ui.put(page, "detail_title", Component.text(region.getName()));
        ui.put(page, "detail_0", ui.tr(player, "front_supplies", Component.text(supplies), Component.text(supplyCapacity)));
        page.meter("depot", supplyCapacity <= 0 ? 0 : (double) supplies / supplyCapacity, supplies <= 0 ? NamedTextColor.RED : SEA);
        ui.put(page, "detail_1", tracker.getDepot().isEmpty() ? ui.tr(player, "front_depot_empty")
                : ui.tr(player, "front_depot", Component.text(CaravanRouting.describeCargo(tracker.getDepot()))));
        Component depotHover = ui.tr(player, "front_depot_capacity", Component.text(tracker.getDepotCapacity()));
        for (Resource resource : plugin.getWarUpgradeConfig().getMaterielResources()) {
            depotHover = depotHover.append(Component.newline()).append(ui.local(player, resource.displayName()))
                    .append(Component.text(" " + tracker.getDepotStock(resource) + "/" + tracker.getDepotCapacity()));
        }
        page.hover("front:depot", depotHover);

        Faction operator = tracker.getOperatingFaction();
        ui.put(page, "subheading", ui.tr(player, "front_upgrades"));
        WarObjectiveUpgrade[] upgrades = WarObjectiveUpgrade.values();
        for (int i = 0; i < upgrades.length && i < 6; i++) {
            upgradeButton(player, faction, page, i, upgrades[i], region, current);
        }
        if (operator == null) {
            ui.put(page, "detail_note", ui.tr(player, "front_take_command"));
            page.action("front:command", click -> {
                if (!canEdit(click, faction)) {
                    tell(click, FMessage.ERROR_NO_PERMISSION.message());
                } else if (tracker.getOperatingFaction() == null && tracker.canOperate(faction)) {
                    tracker.setOperatingFaction(faction);
                    region.saveData();
                    tell(click, FMessage.WAR_OBJECTIVE_CLAIMED.message(region.getName()));
                } else {
                    tell(click, FMessage.ERROR_REGION_ALREADY_CLAIMED.message());
                }
                showFront(click, faction, current, region);
            });
        } else {
            ui.put(page, "detail_note", operator == faction ? ui.tr(player, "front_operated_self")
                    : ui.tr(player, "front_operated_other", Component.text(operator.getName())));
        }
        page.show(player);
    }

    private void upgradeButton(Player player, Faction faction, Rhea.DialogBuilder page, int slot, WarObjectiveUpgrade upgrade, WarRegion region, int listPage) {
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        Component name = upgradeName(player, upgrade);
        if (upgrade == WarObjectiveUpgrade.WAYPOINT && !tracker.getTier().supportsWaypoint()) {
            ui.put(page, "option_" + slot, name.append(Component.text("  -")).color(NamedTextColor.GRAY));
            page.hover("upgrade:" + slot, ui.tr(player, "upgrade_unsupported"));
            return;
        }
        int level = tracker.getUpgradeLevel(upgrade);
        int max = tracker.getMaxUpgradeLevel(upgrade);
        WarUpgradeConfig.UpgradeCost cost = tracker.getModifiedUpgradeCost(faction.getAlliance(), upgrade, level + 1);
        boolean affordable = cost != null && tracker.getMissingDepotCost(cost).isEmpty();
        Component label = name.append(Component.text("  " + level + "/" + max));
        ui.put(page, "option_" + slot, cost == null ? label.color(COPPER) : affordable ? label.color(SEA) : label);
        if (cost == null) {
            page.hover("upgrade:" + slot, ui.tr(player, "upgrade_maxed"));
            return;
        }
        Component hover = ui.tr(player, "upgrade_cost", Component.text(cost.describe()));
        List<String> missing = tracker.getMissingDepotCost(cost);
        if (!missing.isEmpty()) {
            hover = hover.append(Component.newline()).append(ui.tr(player, "upgrade_missing", Component.text(String.join(", ", missing))));
        }
        page.hover("upgrade:" + slot, hover);
        page.action("upgrade:" + slot, click -> {
            buy(click, faction, region, upgrade);
            showFront(click, faction, listPage, region);
        });
    }

    private Component upgradeName(Player player, WarObjectiveUpgrade upgrade) {
        return ui.tr(player, "upgrade_" + upgrade.name().toLowerCase(Locale.ROOT));
    }

    private void buy(Player player, Faction faction, WarRegion region, WarObjectiveUpgrade upgrade) {
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        Component name = upgradeName(player, upgrade);
        WarUpgradeConfig.UpgradeCost cost = tracker.getModifiedUpgradeCost(faction.getAlliance(), upgrade, tracker.getUpgradeLevel(upgrade) + 1);
        switch (tracker.buyUpgrade(faction, upgrade, player)) {
            case NOT_OPERATOR -> tell(player, FMessage.ERROR_WAR_OBJECTIVE_NOT_OPERATOR.message(region.getName()));
            case NOT_SUPPORTED -> tell(player, FMessage.ERROR_WAR_OBJECTIVE_UPGRADE_UNSUPPORTED.message(name));
            case MAX_LEVEL -> tell(player, FMessage.ERROR_WAR_OBJECTIVE_UPGRADE_MAXED.message(name));
            case MISSING_DEPOT -> tell(player, FMessage.ERROR_WAR_OBJECTIVE_DEPOT_MISSING.message(String.join(", ", tracker.getMissingDepotCost(cost))));
            case MISSING_HERONE -> tell(player, FMessage.ERROR_FACTION_HAS_NOT_ENOUGH_MONEY.message(String.valueOf(cost.herone())));
            case SUCCESS -> {
                region.saveData();
                tell(player, FMessage.WAR_OBJECTIVE_UPGRADE_BOUGHT.message(name, Component.text(region.getName())));
                if (upgrade == WarObjectiveUpgrade.WAYPOINT) {
                    FBroadcastUtil.broadcastWar(FMessage.WAR_OBJECTIVE_WAYPOINT_ENABLED, region.getName());
                }
            }
        }
    }

    /** All war regions of the faction's alliance, sorted by name. */
    private List<WarRegion> fronts(Faction faction) {
        List<WarRegion> regions = new ArrayList<>();
        if (faction.getAlliance() == null) {
            return regions;
        }
        for (RegionCache cache : plugin.getRegionManager()) {
            for (Region region : cache) {
                if (region instanceof WarRegion warRegion && warRegion.getAlliance() == faction.getAlliance()) {
                    regions.add(warRegion);
                }
            }
        }
        regions.sort(Comparator.comparing(Region::getName));
        return regions;
    }

    /** Shows the message on the next war page the player gets to see. */
    private void tell(Player player, Component message) {
        notices.put(player.getUniqueId(), ui.local(player, message));
    }

    /** What all war pages have in common. */
    private void tabs(Player player, Faction faction, Rhea.DialogBuilder page) {
        Component notice = notices.remove(player.getUniqueId());
        if (notice != null) {
            ui.put(page, "notice", notice);
            page.hover("war:notice", notice);
        }
        ui.put(page, "tab_logistics", ui.tr(player, "tab_logistics"));
        ui.put(page, "tab_front", ui.tr(player, "tab_front"));
        ui.put(page, "tab_chest", ui.tr(player, "tab_chest"));
        ui.put(page, "tab_effort", ui.tr(player, "tab_effort"));
        ui.put(page, "tab_edicts", ui.tr(player, "tab_edicts"));
        page.action("war:edicts", click -> showEdicts(click, faction, 0, 0));
        page.action("war:effort", click -> showEffort(click, faction, 0, 0));
        page.action("war:chest", click -> showChest(click, faction, 0, 0));
        page.action("war:logistics", click -> showLogistics(click, faction, 0, 0));
        page.action("war:front", click -> chooseDepot(click, faction));
    }
}

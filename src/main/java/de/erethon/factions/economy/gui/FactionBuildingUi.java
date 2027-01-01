package de.erethon.factions.economy.gui;

import de.erethon.factions.Factions;
import de.erethon.factions.building.BuildSite;
import de.erethon.factions.building.BuildSitePlacer;
import de.erethon.factions.building.BuildSiteState;
import de.erethon.factions.building.Building;
import de.erethon.factions.building.BuildingEffectData;
import de.erethon.factions.building.BuildingEffectText;
import de.erethon.factions.building.BuildingUserConfig;
import de.erethon.factions.building.RequirementFail;
import de.erethon.factions.building.effects.BlockDependentResourceProduction;
import de.erethon.factions.building.effects.ModifyProduction;
import de.erethon.factions.economy.population.PopulationLevel;
import de.erethon.factions.economy.report.EconomyCycleReport;
import de.erethon.factions.economy.report.ResourceOriginReport;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import de.erethon.rhea.Rhea;
import de.erethon.rhea.RheaTip;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/** Buildings of the town and those it could build; the building model still owns every mutation. */
public final class FactionBuildingUi {
    private static final int ROWS = 5;
    private static final int COSTS = 4;
    private static final String FIELDS = "BlockDependentResourceProduction";

    /** Which buildings the list shows. Each one is a page of its own, because the chosen button is painted. */
    private enum Filter {
        TOWN, READY, ALL;

        String id() { return name().toLowerCase(Locale.ROOT); }
    }

    /**
     * What a building takes and gives each day.
     * @param measured if the outputs are those of the last day or counted from the fields of a site. Otherwise, an amount of zero depends on the surroundings.
     */
    private record Flow(Map<Resource, Integer> inputs, Map<Resource, Integer> outputs, boolean measured) { }

    private final FactionEconomyUi ui;

    FactionBuildingUi(FactionEconomyUi ui) { this.ui = ui; }

    /** Opens the buildings of the town, or everything there is if it has none yet. */
    public void showCatalog(Player player, Faction faction) {
        if (sites(faction).isEmpty()) showBuildings(player, faction, Filter.ALL, 0, null);
        else showTown(player, faction, 0, null);
    }

    void showReady(Player player, Faction faction) {
        showBuildings(player, faction, Filter.READY, 0, null);
    }

    private void showTown(Player player, Faction faction, int listPage, BuildSite selected) {
        List<BuildSite> all = sites(faction);
        int last = Math.max(0, (all.size() - 1) / ROWS);
        int current = Math.clamp(listPage, 0, last);
        BuildSite site = selected != null && all.contains(selected) ? selected : all.isEmpty() ? null : all.get(current * ROWS);
        Rhea.DialogBuilder page = list(player, faction, Filter.TOWN, click -> showTown(click, faction, current, site));
        for (int i = 0; i < ROWS && current * ROWS + i < all.size(); i++) {
            BuildSite row = all.get(current * ROWS + i);
            entry(player, page, i, row.getBuilding(), row == site, state(player, row));
            page.action("building:" + i, click -> showTown(click, faction, current, row));
        }
        ui.pager(player, page, current, last,
                click -> showTown(click, faction, current - 1, null),
                click -> showTown(click, faction, current + 1, null));
        if (site == null) {
            ui.put(page, "detail_title", ui.tr(player, "no_buildings"));
        } else {
            Building building = site.getBuilding();
            ui.put(page, "detail_title", name(player, building));
            ui.put(page, "description", description(player, building));
            flow(player, faction, page, building, flow(faction, site), site.getConfiguredEffects());
            List<Component> effects = effects(player, site.getConfiguredEffects());
            ui.put(page, "effects", lines(effects, 0, 2));
            Component problem = problems(player, site).stream().findFirst().orElse(null);
            page.icon("state_icon", problem == null ? "check" : "alert", problem == null ? FactionEconomyUi.SEA : FactionEconomyUi.RED);
            ui.put(page, "state", problem == null ? state(player, site) : problem);
            ui.put(page, "button", ui.tr(player, "open"));
            page.action("building:open", click -> showSite(click, site));
        }
        page.show(player);
    }

    private void showBuildings(Player player, Faction faction, Filter filter, int listPage, Building selected) {
        List<Building> all = catalog(faction, filter);
        int last = Math.max(0, (all.size() - 1) / ROWS);
        int current = Math.clamp(listPage, 0, last);
        Building building = selected != null ? selected : all.isEmpty() ? null : all.get(current * ROWS);
        Rhea.DialogBuilder page = list(player, faction, filter, click -> showBuildings(click, faction, filter, current, building));
        for (int i = 0; i < ROWS && current * ROWS + i < all.size(); i++) {
            Building row = all.get(current * ROWS + i);
            List<Component> missing = missing(player, faction, row);
            entry(player, page, i, row, row == building, row.isUnlocked(faction)
                    ? ui.tr(player, "buildable").color(FactionEconomyUi.SEA)
                    : missing.isEmpty() ? ui.tr(player, "locked").color(FactionEconomyUi.DIM)
                    : ui.tr(player, "missing", ui.list(missing, 2)).color(FactionEconomyUi.DIM));
            page.action("building:" + i, click -> showBuildings(click, faction, filter, current, row));
        }
        ui.pager(player, page, current, last,
                click -> showBuildings(click, faction, filter, current - 1, null),
                click -> showBuildings(click, faction, filter, current + 1, null));
        if (building == null) ui.put(page, "detail_title", ui.tr(player, "none_buildable"));
        else detail(player, faction, filter, current, building, page);
        page.show(player);
    }

    private void detail(Player player, Faction faction, Filter filter, int listPage, Building building, Rhea.DialogBuilder page) {
        ui.put(page, "detail_title", name(player, building));
        ui.put(page, "description", description(player, building));
        flow(player, faction, page, building, configured(building.getEffects()), building.getEffects());
        ui.put(page, "subheading", ui.tr(player, building.getUnlockCost().isEmpty() ? "no_cost" : "costs"));
        List<Map.Entry<Resource, Integer>> costs = building.getUnlockCost().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList();
        for (int i = 0; i < Math.min(COSTS, costs.size()); i++) {
            Resource resource = costs.get(i).getKey();
            int stored = faction.getStorage().getResource(resource), needed = costs.get(i).getValue();
            page.icon("cost_" + i, FactionGoodsUi.icon(resource), NamedTextColor.WHITE);
            ui.put(page, "cost_value_" + i, Component.text(stored + "/" + needed,
                    stored >= needed ? NamedTextColor.WHITE : FactionEconomyUi.RED));
            page.action("cost:" + i, click -> ui.showGood(click, faction, resource));
            page.hover("cost:" + i, ui.tip(ui.name(player, resource.displayName())).icon(FactionGoodsUi.icon(resource), FactionEconomyUi.COPPER)
                    .value(ui.tr(player, "costs"), ui.text(player, needed)).value(ui.tr(player, "stock"), ui.text(player, stored))
                    .meter((double) stored / Math.max(1, needed), stored >= needed ? FactionEconomyUi.SEA : FactionEconomyUi.RED));
        }

        // Only what cannot be solved by walking elsewhere locks the button. Place mode checks the spot itself.
        List<Component> missing = new ArrayList<>(missing(player, faction, building));
        if (building.isUnique() && building.hasBuildSiteAlready(faction)) missing.add(ui.tr(player, "blocked_unique_building"));
        if (!mayBuild(player, faction)) missing.add(ui.tr(player, "blocked_no_permission"));
        if (!missing.isEmpty()) {
            page.icon("state_icon", "lock", FactionEconomyUi.RED);
            ui.put(page, "state", ui.tr(player, "missing", ui.list(missing, 4)).color(FactionEconomyUi.RED));
            ui.put(page, "button", ui.tr(player, "locked").color(FactionEconomyUi.DIM));
            RheaTip tip = ui.tip(ui.tr(player, "requirements")).icon("lock", FactionEconomyUi.RED);
            missing.forEach(tip::text);
            page.hover("building:open", tip);
            return;
        }
        RequirementFail place = building.checkRequirements(player, faction, player.getLocation()).stream()
                .filter(RequirementFail::dependsOnPlace).min(Comparator.naturalOrder()).orElse(null);
        page.icon("state_icon", place == null ? "check" : "alert", place == null ? FactionEconomyUi.SEA : FactionEconomyUi.COPPER);
        ui.put(page, "state", place == null ? ui.tr(player, "ready_to_place").color(FactionEconomyUi.SEA)
                : ui.tr(player, "place_elsewhere", ui.tr(player, "blocked_" + place.name().toLowerCase(Locale.ROOT))).color(FactionEconomyUi.COPPER));
        ui.put(page, "button", ui.tr(player, "place"));
        page.action("building:open", click -> {
            FPlayer fPlayer = Factions.get().getFPlayerCache().getByPlayer(click);
            if (!mayBuild(click, faction) || !building.isUnlocked(faction)) {
                showBuildings(click, faction, filter, listPage, building);
                return;
            }
            click.closeDialog();
            if (faction.isBuildingBlockedByUnrest(fPlayer)) {
                click.sendMessage(Component.translatable("factions.error.unrest"));
                return;
            }
            new BuildSitePlacer(building, fPlayer, faction);
        });
    }

    private static boolean mayBuild(Player player, Faction faction) {
        FPlayer fPlayer = Factions.get().getFPlayerCache().getByPlayer(player);
        return fPlayer != null && fPlayer.getFaction() == faction && faction.isPrivileged(fPlayer);
    }

    /** The parts that all three lists share. */
    private Rhea.DialogBuilder list(Player player, Faction faction, Filter filter, java.util.function.Consumer<Player> refresh) {
        Rhea.DialogBuilder page = ui.page(player, faction, "buildings-" + filter.id(), refresh);
        for (Filter option : Filter.values()) {
            ui.put(page, "filter_" + option.id(), ui.tr(player, "filter_" + option.id()));
            page.action("filter:" + option.id(), click -> {
                if (option == Filter.TOWN) showTown(click, faction, 0, null);
                else showBuildings(click, faction, option, 0, null);
            });
        }
        return page;
    }

    private void entry(Player player, Rhea.DialogBuilder page, int row, Building building, boolean chosen, Component note) {
        page.icon("entry_" + row, icon(building), chosen ? FactionEconomyUi.COPPER : NamedTextColor.WHITE);
        ui.put(page, "entry_name_" + row, name(player, building).color(chosen ? FactionEconomyUi.COPPER : NamedTextColor.WHITE));
        ui.put(page, "entry_note_" + row, note);
    }

    public void showSite(Player player, BuildSite site) {
        Faction faction = site.getFaction();
        if (faction == null) return;
        Rhea.DialogBuilder page = ui.page(player, faction, "site", click -> showSite(click, site));
        ui.put(page, "detail_title", name(player, site.getBuilding()));
        ui.put(page, "site_state", state(player, site));
        flow(player, faction, page, site.getBuilding(), flow(faction, site), site.getConfiguredEffects());

        ui.put(page, "chests_label", ui.tr(player, "chests"));
        chest(player, page, "chest_in", site.requiresInputChest(), site.getInputBufferItemCount(), site.getInputBufferCapacityItems());
        chest(player, page, "chest_out", site.requiresOutputChest(), site.getOutputBufferItemCount(), site.getOutputBufferCapacityItems());

        List<Component> problems = problems(player, site);
        site.getUpgradeReadinessBlockerLines().forEach(line -> problems.add(ui.name(player, line)));
        page.icon("problem_icon", problems.isEmpty() ? "check" : "alert", problems.isEmpty() ? FactionEconomyUi.SEA : FactionEconomyUi.RED);
        ui.put(page, "problem", problems.isEmpty() ? ui.tr(player, "no_problems") : problems.getFirst());
        if (problems.size() > 1) ui.put(page, "problem_note", problems.size() == 2 ? problems.get(1)
                : ui.tr(player, "more_problems", Component.text(problems.size() - 1)));
        if (!problems.isEmpty()) {
            RheaTip tip = ui.tip(ui.tr(player, "problems")).icon("alert", FactionEconomyUi.RED);
            problems.forEach(tip::text);
            page.hover("site:problems", tip);
        }
        progress(player, site, page);

        List<Component> effects = new ArrayList<>(efficiency(player, site));
        effects.addAll(effects(player, site.getConfiguredEffects()));
        ui.put(page, "effects", lines(effects, 0, 2));
        if (!effects.isEmpty()) page.hover("site:effects", effectTip(player, effects));

        boolean configurable = !site.getBuilding().getUserConfig().settings().isEmpty();
        ui.put(page, "settings_button", ui.tr(player, configurable ? "settings" : "no_settings")
                .color(configurable ? NamedTextColor.WHITE : FactionEconomyUi.DIM));
        if (configurable) page.action("site:settings", click -> showSettings(click, site, 0, 0, 0));
        boolean upgradable = site.canBeginUpgrade() && site.canConfigure(player);
        ui.put(page, "button", ui.tr(player, "begin_upgrade").color(upgradable ? NamedTextColor.WHITE : FactionEconomyUi.DIM));
        if (upgradable) page.action("site:upgrade", click -> {
            if (site.canConfigure(click) && site.canBeginUpgrade()) site.beginUpgrade(click);
            showSite(click, site);
        });
        page.show(player);
    }

    private void chest(Player player, Rhea.DialogBuilder page, String id, boolean used, int items, int capacity) {
        ui.put(page, id + "_label", ui.tr(player, id).color(used ? NamedTextColor.WHITE : FactionEconomyUi.DIM));
        if (used && capacity > 0) page.meter(id, (double) items / capacity, items >= capacity ? FactionEconomyUi.COPPER : FactionEconomyUi.SEA);
    }

    /** Construction first, then the way to the next stage. */
    private void progress(Player player, BuildSite site, Rhea.DialogBuilder page) {
        if (site.isUpgradeInProgress() || !site.isFinished()) {
            int percent = site.isUpgradeInProgress() ? site.getUpgradeProgressPercent() : site.getProgressPercent();
            ui.put(page, "progress_label", site.isUpgradeInProgress()
                    ? ui.tr(player, "upgrade_to", ui.name(player, site.getUpgradeTargetName())) : ui.tr(player, "construction"));
            ui.put(page, "progress_note", Component.text(percent + " %"));
            page.meter("progress", percent / 100.0, FactionEconomyUi.SEA);
        } else if (site.getUpgradeConfig() == null) {
            ui.put(page, "progress_label", ui.tr(player, "no_upgrade").color(FactionEconomyUi.DIM));
        } else {
            int done = site.getUpgradeSatisfiedPaydays(), needed = site.getUpgradeRequiredSatisfiedPaydays();
            ui.put(page, "progress_label", ui.tr(player, "upgrade_to", ui.name(player, site.getUpgradeTargetName())));
            ui.put(page, "progress_note", site.isUpgradeReady() ? ui.tr(player, "upgrade_ready").color(FactionEconomyUi.SEA)
                    : ui.tr(player, "upgrade_days", Component.text(done), Component.text(needed)));
            page.meter("progress", site.isUpgradeReady() || needed <= 0 ? 1 : (double) done / needed, FactionEconomyUi.COPPER);
        }
    }

    public void showSettings(Player player, BuildSite site, int settingPage, int selectedIndex, int optionPage) {
        Faction faction = site.getFaction();
        if (faction == null) return;
        List<BuildingUserConfig.Setting> settings = site.getBuilding().getUserConfig().settings();
        if (settings.isEmpty()) { showSite(player, site); return; }
        int last = (settings.size() - 1) / 4;
        int current = Math.clamp(settingPage, 0, last);
        int selected = Math.clamp(selectedIndex, 0, settings.size() - 1);
        BuildingUserConfig.Setting setting = settings.get(selected);
        Rhea.DialogBuilder page = ui.page(player, faction, "settings",
                click -> showSettings(click, site, current, selected, optionPage));
        ui.put(page, "view_title", ui.tr(player, "settings_title"));
        ui.put(page, "list_heading", ui.tr(player, "settings"));
        for (int i = 0; i < 4 && current * 4 + i < settings.size(); i++) {
            int index = current * 4 + i;
            BuildingUserConfig.Setting row = settings.get(index);
            ui.put(page, "row_" + i, ui.local(player, row.displayName())
                    .color(index == selected ? FactionEconomyUi.COPPER : NamedTextColor.WHITE));
            page.action("setting:" + i, click -> showSettings(click, site, current, index, 0));
        }
        ui.pager(player, page, current, last,
                click -> showSettings(click, site, current - 1, selected, 0),
                click -> showSettings(click, site, current + 1, selected, 0));
        ui.put(page, "detail_title", ui.local(player, setting.displayName()));
        ui.put(page, "subheading", ui.tr(player, "choose_option"));
        String saved = site.getString("userConfig." + setting.id(), setting.defaultOption());
        String chosen = setting.selected(saved).id();
        List<BuildingUserConfig.Option> options = List.copyOf(setting.options().values());
        int optionPages = Math.max(1, (options.size() + 3) / 4);
        int offset = Math.floorMod(optionPage, optionPages) * 4;
        for (int i = 0; i < 4 && offset + i < options.size(); i++) {
            BuildingUserConfig.Option option = options.get(offset + i);
            boolean available = option.available(faction);
            Component label = ui.local(player, option.displayName());
            ui.put(page, "option_" + i, label.color(option.id().equals(chosen) ? FactionEconomyUi.COPPER
                    : available ? NamedTextColor.WHITE : NamedTextColor.GRAY));
            if (available && site.canConfigure(player)) page.action("option:" + i, click -> {
                if (site.canConfigure(click) && option.available(site.getFaction()))
                    site.configure(click, setting.id(), option.id());
                showSettings(click, site, current, selected, optionPage);
            });
        }
        ui.put(page, "detail_note", optionPages > 1 ? ui.tr(player, "more_options", Component.text(optionPage % optionPages + 1),
                Component.text(optionPages)) : site.canConfigure(player) ? Component.empty() : ui.tr(player, "read_only"));
        if (optionPages > 1) page.action("options:next", click -> showSettings(click, site, current, selected, optionPage + 1));
        page.show(player);
    }

    private static List<BuildSite> sites(Faction faction) {
        // Those that need somebody go first, then the ones under construction.
        return faction.getFactionBuildings().stream().sorted(Comparator
                .comparingInt((BuildSite site) -> switch (site.getState()) {
                    case DENIED, DAMAGED -> 0;
                    case ACTIVE -> 2;
                    default -> 1;
                }).thenComparing(site -> site.getBuilding().getId()).thenComparing(BuildSite::getUUIDString)).toList();
    }

    /** The buildings of the menu, the ones the town can build right now first. */
    private List<Building> catalog(Faction faction, Filter filter) {
        return menuBuildings().filter(building -> filter == Filter.ALL || building.isUnlocked(faction))
                .sorted(Comparator.comparing((Building building) -> !building.isUnlocked(faction)).thenComparing(Building::getId)).toList();
    }

    /** Buildings the town could build but does not have yet. */
    List<Building> newBuildings(Faction faction) {
        return menuBuildings().filter(building -> building.isUnlocked(faction) && !building.hasBuildSiteAlready(faction))
                .sorted(Comparator.comparing(Building::getId)).toList();
    }

    static Stream<Building> menuBuildings() {
        return Factions.get().getBuildingManager().getBuildings().stream().filter(Building::isShownInBuildingMenu);
    }

    private Component name(Player player, Building building) {
        return ui.name(player, ui.buildingName(building.getId()));
    }

    /** A building looks like what it is there for. */
    static String icon(Building building) {
        Flow flow = configured(building.getEffects());
        if (!flow.outputs().isEmpty()) return FactionGoodsUi.icon(flow.outputs().keySet().iterator().next());
        return effect(building.getEffects(), "AddHousing") != null ? "home" : "building";
    }

    private Component state(Player player, BuildSite site) {
        BuildSiteState state = site.getState();
        Component name = ui.local(player, Component.translatable("factions.building.state." + state.name().toLowerCase(Locale.ROOT)));
        if (!site.isFinished() && state != BuildSiteState.DAMAGED) name = name.append(Component.text(" · " + site.getProgressPercent() + " %"));
        TextColor color = switch (state) {
            case DENIED, DAMAGED -> FactionEconomyUi.RED;
            case ACTIVE -> FactionEconomyUi.SEA;
            default -> FactionEconomyUi.COPPER;
        };
        return name.color(color);
    }

    private List<Component> problems(Player player, BuildSite site) {
        List<Component> problems = new ArrayList<>();
        if (site.getProblemMessage() != null) problems.add(Component.text(site.getProblemMessage()));
        if (!site.getMissingSections().isEmpty()) problems.add(ui.tr(player, "missing",
                Component.text(String.join(", ", site.getMissingSections()))));
        site.getEffects().stream().filter(effect -> !(effect instanceof BlockDependentResourceProduction))
                .forEach(effect -> effect.getStatusLines().forEach(line -> problems.add(ui.name(player, line))));
        return problems;
    }

    /** How well fields and the like are used. */
    List<Component> efficiency(Player player, BuildSite site) {
        return site.getEffects().stream().filter(BlockDependentResourceProduction.class::isInstance)
                .flatMap(effect -> effect.getStatusLines().stream()).map(line -> ui.name(player, line)).toList();
    }

    private List<Component> effects(Player player, Collection<BuildingEffectData> effects) {
        return BuildingEffectText.describe(effects).stream().map(value -> ui.name(player, value)).toList();
    }

    private RheaTip effectTip(Player player, List<Component> effects) {
        RheaTip tip = ui.tip(ui.tr(player, "effects")).icon("building", FactionEconomyUi.COPPER);
        effects.forEach(tip::text);
        return tip;
    }

    private static BuildingEffectData effect(Collection<BuildingEffectData> effects, String id) {
        return effects.stream().filter(effect -> effect.getId().equals(id)).findFirst().orElse(null);
    }

    /** What the building needs, and what it really made on the last day. Without a report it is what the building makes as it stands now. */
    private static Flow flow(Faction faction, BuildSite site) {
        Flow config = configured(site.getConfiguredEffects());
        Flow planned = new Flow(ModifyProduction.consumed(site, config.inputs()), ModifyProduction.produced(site, config.outputs()), config.measured());
        EconomyCycleReport report = faction.getEconomy().getLastReport();
        if (report.productionChains().stream().noneMatch(chain -> chain.siteId().equals(site.getUUIDString()))) return expected(faction, site, planned);
        Map<Resource, Integer> outputs = new EnumMap<>(Resource.class);
        planned.outputs().keySet().forEach(resource -> outputs.put(resource, (int) Math.round(made(report, site, resource))));
        return new Flow(planned.inputs(), outputs, true);
    }

    private static Flow expected(Faction faction, BuildSite site, Flow planned) {
        Map<Resource, Double> amounts = new EnumMap<>(Resource.class);
        planned.outputs().forEach((resource, amount) -> amounts.put(resource, (double) amount));
        boolean fields = false;
        for (BuildingEffectData effect : site.getConfiguredEffects()) {
            if (!effect.getId().equals(FIELDS)) continue;
            fields = true;
            BlockDependentResourceProduction.amounts(effect, site::getBlockCount).forEach((resource, amount) ->
                    amounts.merge(resource, amount * ModifyProduction.productionFactor(site, resource), Double::sum));
        }
        Map<Resource, Integer> outputs = new EnumMap<>(Resource.class);
        amounts.forEach((resource, amount) -> outputs.put(resource,
                (int) Math.round(amount * faction.getEconomy().getProductionFactors(resource).total())));
        return new Flow(planned.inputs(), outputs, fields);
    }

    /** What the building made of a good on the last day, with all bonuses. */
    static double made(EconomyCycleReport report, BuildSite site, Resource resource) {
        ResourceOriginReport origin = report.origins().get(resource);
        return origin == null ? 0 : origin.sites().getOrDefault(site.getUUIDString(), 0.0) * origin.factors().total();
    }

    static Map<Resource, Integer> plannedOutputs(Collection<BuildingEffectData> effects) { return configured(effects).outputs(); }

    static Map<Resource, Integer> plannedInputs(Collection<BuildingEffectData> effects) { return configured(effects).inputs(); }

    /** Buildings of the menu that make a good. */
    List<Building> makers(Resource resource) {
        return menuBuildings().filter(building -> plannedOutputs(building.getEffects()).containsKey(resource))
                .sorted(Comparator.comparing(Building::getId)).toList();
    }

    void showBuilding(Player player, Faction faction, Building building) {
        showBuildings(player, faction, Filter.ALL, Math.max(0, catalog(faction, Filter.ALL).indexOf(building)) / ROWS, building);
    }

    /** Opens the only building right away, or the list of the town's buildings at the first of them. */
    void showSites(Player player, Faction faction, List<BuildSite> chosen) {
        if (chosen.size() == 1) showSite(player, chosen.getFirst());
        else showTown(player, faction, Math.max(0, sites(faction).indexOf(chosen.getFirst())) / ROWS, chosen.getFirst());
    }

    /** What the config says. Goods from fields count as 0, since their amount depends on the blocks of each site. */
    private static Flow configured(Collection<BuildingEffectData> effects) {
        Map<Resource, Integer> inputs = new EnumMap<>(Resource.class), outputs = new EnumMap<>(Resource.class);
        for (BuildingEffectData effect : effects) {
            boolean input = effect.getId().equals("ResourceConsumption");
            if (!input && !effect.getId().endsWith("ResourceProduction")) continue;
            ConfigurationSection goods = effect.getConfigurationSection(input ? "consumption" : "production");
            if (goods == null) continue;
            for (String key : goods.getKeys(false)) {
                Resource resource = Resource.getById(key);
                if (resource != null) (input ? inputs : outputs).merge(resource, effect.getId().equals(FIELDS) ? 0 : goods.getInt(key), Integer::sum);
            }
        }
        return new Flow(inputs, outputs, false);
    }

    /** What goes in, the building, and what comes out. Homes and the like show what they are good for instead of goods. */
    private void flow(Player player, Faction faction, Rhea.DialogBuilder page, Building building, Flow flow, Collection<BuildingEffectData> effects) {
        goods(player, faction, page, "in", flow.inputs(), false);
        page.icon("flow_mid", "building", FactionEconomyUi.COPPER);
        ui.put(page, "flow_mid_name", name(player, building));
        BuildingEffectData upkeep = effect(effects, "MoneyConsumption");
        if (upkeep != null && upkeep.getInt("amount") > 0) ui.put(page, "flow_mid_value",
                ui.tr(player, "money_per_day", ui.text(player, upkeep.getInt("amount"))));
        List<Component> effectLines = effects(player, effects);
        if (!effectLines.isEmpty()) page.hover("flow:mid", effectTip(player, effectLines));

        BuildingEffectData housing = effect(effects, "AddHousing");
        if (!flow.outputs().isEmpty() || housing == null) {
            goods(player, faction, page, "out", flow.outputs(), flow.measured());
            return;
        }
        page.icon("flow_out", "home", NamedTextColor.WHITE);
        ui.put(page, "flow_out_name", ui.tr(player, "housing"));
        PopulationLevel level = Stream.of(PopulationLevel.values())
                .filter(value -> value.name().equalsIgnoreCase(housing.getString("level", "peasant"))).findFirst().orElse(PopulationLevel.PEASANT);
        ui.put(page, "flow_out_value", Component.text(housing.getInt("amount") + " ").append(ui.name(player, level.displayName())));
    }

    private void goods(Player player, Faction faction, Rhea.DialogBuilder page, String side, Map<Resource, Integer> goods, boolean measured) {
        if (goods.isEmpty()) {
            ui.put(page, "flow_" + side + "_name", ui.tr(player, side.equals("in") ? "no_inputs" : "no_outputs").color(FactionEconomyUi.DIM));
            return;
        }
        Resource first = goods.keySet().iterator().next();
        page.icon("flow_" + side, FactionGoodsUi.icon(first), NamedTextColor.WHITE);
        ui.put(page, "flow_" + side + "_name", goods.size() == 1 ? ui.name(player, first.displayName())
                : ui.name(player, first.displayName()).append(Component.text(" +" + (goods.size() - 1))));
        ui.put(page, "flow_" + side + "_value", perDay(player, goods.get(first), measured));
        page.action("flow:" + side, click -> ui.showGood(click, faction, first));
        RheaTip tip = ui.tip(ui.tr(player, side.equals("in") ? "used" : "made")).icon(FactionGoodsUi.icon(first), FactionEconomyUi.COPPER);
        goods.forEach((resource, amount) -> tip.value(ui.name(player, resource.displayName()), perDay(player, amount, measured)));
        page.hover("flow:" + side, tip);
    }

    private Component perDay(Player player, int amount, boolean measured) {
        return amount <= 0 && !measured ? ui.tr(player, "variable") : ui.tr(player, "per_day", ui.text(player, amount));
    }

    private Component description(Player player, Building building) {
        List<Component> lines = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            String key = "factions.building.buildings." + building.getId() + ".description." + i;
            Component value = ui.local(player, Component.translatable(key));
            if (!PlainTextComponentSerializer.plainText().serialize(value).equals(key)) lines.add(value);
        }
        return lines(lines, 0, 2);
    }

    /** Buildings, citizens and goods that are still missing, as "name current/needed". */
    private List<Component> missing(Player player, Faction faction, Building building) {
        List<Component> lines = new ArrayList<>();
        building.getRequiredBuildings().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            long finished = faction.getFactionBuildings().stream()
                    .filter(site -> site.isFinished() && site.getBuilding().getId().equals(entry.getKey())).count();
            addMissing(player, lines, ui.buildingName(entry.getKey()), finished, entry.getValue());
        });
        building.getRequiredPopulation().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry ->
                addMissing(player, lines, entry.getKey().displayName(), faction.getPopulation(entry.getKey()), entry.getValue()));
        building.getUnlockCost().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry ->
                addMissing(player, lines, entry.getKey().displayName(), faction.getStorage().getResource(entry.getKey()), entry.getValue()));
        return lines;
    }

    private void addMissing(Player player, List<Component> lines, Component name, long current, int needed) {
        if (current < needed) lines.add(ui.name(player, name).append(Component.text(" " + current + "/" + needed)));
    }

    private Component lines(List<Component> values, int offset, int limit) {
        Component result = Component.empty();
        for (int i = offset; i < Math.min(values.size(), offset + limit); i++) {
            if (i > offset) result = result.append(Component.newline());
            result = result.append(values.get(i));
        }
        return result;
    }
}

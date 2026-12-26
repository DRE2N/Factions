package de.erethon.factions.economy.gui;

import de.erethon.factions.building.BuildSite;
import de.erethon.factions.building.Building;
import de.erethon.factions.building.effects.ResourceChainEffect;
import de.erethon.factions.economy.population.PopulationLevel;
import de.erethon.factions.economy.report.EconomyCycleReport;
import de.erethon.factions.economy.report.PopulationLevelReport;
import de.erethon.factions.economy.report.ResourceFlowReport;
import de.erethon.factions.economy.report.ResourceOriginReport;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.faction.Faction;
import de.erethon.rhea.Rhea;
import de.erethon.rhea.RheaTip;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** One good from its producers over everything that changes the amount to its consumers. */
final class FactionGoodFlowUi {
    private static final int ROWS = 6;
    private static final int FACTORS = 8;

    /** @param amount for the order, the largest first */
    private record Row(String icon, TextColor color, Component name, Component value, double amount, RheaTip tip, Consumer<Player> open) { }

    private final FactionEconomyUi ui;

    FactionGoodFlowUi(FactionEconomyUi ui) { this.ui = ui; }

    void show(Player player, Faction faction, Resource resource) {
        EconomyCycleReport report = faction.getEconomy().getLastReport();
        ResourceFlowReport flow = report.resources().get(resource);
        GoodsForecast forecast = ui.goods().forecast(faction, resource);
        int stored = faction.getStorage().getResource(resource), capacity = faction.getStorage().getResourceLimit(resource);
        Rhea.DialogBuilder page = ui.page(player, faction, "good", click -> show(click, faction, resource));
        page.icon("detail_icon", FactionGoodsUi.icon(resource), FactionEconomyUi.COPPER);
        ui.put(page, "detail_title", ui.name(player, resource.displayName()));
        ui.put(page, "detail_status", ui.goods().status(player, forecast));
        ui.put(page, "stock_label", ui.tr(player, "stock"));
        ui.put(page, "stock_value", Component.text(ui.amount(player, stored) + " / " + ui.amount(player, capacity)));
        page.meter("storage", FactionGoodsUi.share(stored, capacity), FactionGoodsUi.color(forecast));

        ui.put(page, "makers_heading", ui.tr(player, "makers"));
        ui.put(page, "factors_heading", ui.tr(player, "factors"));
        ui.put(page, "users_heading", ui.tr(player, "users"));
        if (flow != null) {
            ui.put(page, "makers_total", Component.text("+" + ui.amount(player, flow.acceptedProduction()), FactionEconomyUi.COPPER));
            ui.put(page, "users_total", Component.text("-" + ui.amount(player, flow.consumed()), FactionEconomyUi.SEA));
        }
        rows(player, page, "maker", makers(player, faction, resource, report), "no_makers");
        rows(player, page, "user", users(player, faction, resource, report), "no_users");
        factors(player, faction, resource, report, page);
        ui.put(page, "all_goods", ui.tr(player, "all_goods"));
        page.action("goods:all", click -> ui.showResources(click, faction, resource));
        page.show(player);
    }

    private void rows(Player player, Rhea.DialogBuilder page, String side, List<Row> rows, String empty) {
        if (rows.isEmpty()) ui.put(page, side + "_name_0", ui.tr(player, empty).color(FactionEconomyUi.DIM));
        int shown = rows.size() > ROWS ? ROWS - 1 : rows.size();
        for (int i = 0; i < shown; i++) {
            Row row = rows.get(i);
            page.icon(side + "_" + i, row.icon(), row.color());
            ui.put(page, side + "_name_" + i, row.name().colorIfAbsent(row.color()));
            ui.put(page, side + "_value_" + i, row.value());
            if (row.open() != null) page.action(side + ":" + i, row.open());
            if (row.tip() != null) page.hover(side + ":" + i, row.tip());
        }
        if (shown == rows.size()) return;
        List<Row> rest = rows.subList(shown, rows.size());
        ui.put(page, side + "_name_" + shown, ui.tr(player, "more", Component.text(rest.size())).color(FactionEconomyUi.SOFT));
        RheaTip tip = ui.tip(ui.tr(player, "more", Component.text(rest.size())));
        rest.stream().limit(12).forEach(row -> tip.value(row.name(), row.value()));
        page.hover(side + ":" + shown, tip);
    }

    private static Map<String, List<BuildSite>> grouped(Faction faction, java.util.function.Predicate<BuildSite> wanted) {
        return faction.getFactionBuildings().stream().filter(BuildSite::isFinished).filter(wanted)
                .collect(Collectors.groupingBy(site -> site.getBuilding().getId(), TreeMap::new, Collectors.toList()));
    }

    private Component groupName(Player player, String building, List<BuildSite> sites) {
        Component name = ui.name(player, ui.buildingName(building));
        return sites.size() == 1 ? name : name.append(Component.text(" ×" + sites.size()));
    }

    /** The town's buildings and nodes, followed by buildings that could make the good but do not stand yet. */
    private List<Row> makers(Player player, Faction faction, Resource resource, EconomyCycleReport report) {
        List<Row> rows = new ArrayList<>();
        boolean known = !report.resources().isEmpty();
        Map<String, List<BuildSite>> groups = grouped(faction, site -> FactionBuildingUi.plannedOutputs(site.getConfiguredEffects()).containsKey(resource));
        groups.forEach((building, sites) -> {
            double total = sites.stream().mapToDouble(site -> FactionBuildingUi.made(report, site, resource)).sum();
            boolean slowed = known && sites.stream().anyMatch(site -> site.getInputShare() < 1);
            RheaTip tip = ui.tip(groupName(player, building, sites)).icon(FactionGoodsUi.icon(resource), FactionEconomyUi.COPPER);
            sites.stream().limit(6).forEach(site -> {
                Component made = known ? ui.text(player, FactionBuildingUi.made(report, site, resource)) : Component.text("–");
                tip.value(ui.tr(player, "made"), made);
                if (known) tip.value(ui.tr(player, "supply").color(FactionEconomyUi.SOFT), Component.text(ui.percent(site.getInputShare()) + " %",
                        site.getInputShare() < 1 ? FactionEconomyUi.RED : FactionEconomyUi.SOFT));
                ui.buildings().efficiency(player, site).forEach(line -> tip.text(line.colorIfAbsent(FactionEconomyUi.SOFT)));
            });
            if (sites.size() > 6) tip.text(ui.tr(player, "more", Component.text(sites.size() - 6)));
            rows.add(new Row(FactionBuildingUi.icon(sites.getFirst().getBuilding()), slowed ? FactionEconomyUi.RED : NamedTextColor.WHITE,
                    groupName(player, building, sites), known ? ui.text(player, total) : Component.text("–"), total, tip,
                    click -> ui.buildings().showSites(click, faction, sites)));
        });
        ResourceOriginReport origin = report.origins().get(resource);
        if (origin != null && origin.nodes() > 0) {
            double nodes = origin.nodes() * origin.factors().total();
            rows.add(new Row("other", NamedTextColor.WHITE, ui.tr(player, "nodes"), ui.text(player, nodes), nodes, null, null));
        }
        rows.sort(Comparator.comparingDouble(Row::amount).reversed());
        for (Building building : ui.buildings().makers(resource)) {
            if (groups.containsKey(building.getId())) continue;
            boolean planned = building.hasBuildSiteAlready(faction);
            rows.add(new Row(FactionBuildingUi.icon(building), FactionEconomyUi.DIM, ui.name(player, ui.buildingName(building.getId())),
                    ui.tr(player, planned ? "in_construction" : "not_built").color(FactionEconomyUi.DIM), 0, null,
                    click -> ui.buildings().showBuilding(click, faction, building)));
        }
        return rows;
    }

    private List<Row> users(Player player, Faction faction, Resource resource, EconomyCycleReport report) {
        List<Row> rows = new ArrayList<>();
        for (PopulationLevel level : PopulationLevel.values()) {
            PopulationLevelReport last = report.population().get(level);
            if (last == null) continue;
            double used = last.consumed().getOrDefault(resource, 0.0), wanted = last.required().getOrDefault(resource, 0.0);
            if (used <= 0 && wanted <= 0) continue;
            double met = last.satisfaction().getOrDefault(resource, 1.0);
            boolean open = wanted > 0 && met < 1;
            RheaTip tip = ui.tip(ui.name(player, level.displayName())).icon(FactionCitizenUi.icon(level), FactionEconomyUi.COPPER)
                    .value(ui.tr(player, "used"), ui.text(player, used));
            if (wanted > 0) tip.value(ui.tr(player, "demand"), ui.text(player, wanted))
                    .meter(met, open ? FactionEconomyUi.RED : FactionEconomyUi.SEA);
            rows.add(new Row(FactionCitizenUi.icon(level), NamedTextColor.WHITE, ui.name(player, level.displayName()),
                    usage(player, used, wanted, open), Math.max(used, wanted), tip, click -> ui.showPopulation(click, faction, level)));
        }
        boolean known = !report.resources().isEmpty();
        grouped(faction, site -> FactionBuildingUi.plannedInputs(site.getConfiguredEffects()).containsKey(resource)).forEach((building, sites) -> {
            double wanted = sites.stream().mapToInt(site -> FactionBuildingUi.plannedInputs(site.getConfiguredEffects()).get(resource)).sum();
            double used = sites.stream().flatMap(site -> site.getEffects().stream())
                    .mapToInt(effect -> effect instanceof ResourceChainEffect chain ? chain.getUsedResources().getOrDefault(resource, 0) : 0).sum();
            boolean open = known && used < wanted;
            RheaTip tip = ui.tip(groupName(player, building, sites)).icon(FactionBuildingUi.icon(sites.getFirst().getBuilding()), FactionEconomyUi.COPPER);
            if (known) tip.value(ui.tr(player, "used"), ui.text(player, used));
            tip.value(ui.tr(player, "demand"), ui.text(player, wanted));
            if (known) tip.meter(FactionGoodsUi.share(used, wanted), open ? FactionEconomyUi.RED : FactionEconomyUi.SEA);
            rows.add(new Row(FactionBuildingUi.icon(sites.getFirst().getBuilding()), NamedTextColor.WHITE, groupName(player, building, sites),
                    known ? usage(player, used, wanted, open) : ui.text(player, wanted), wanted, tip,
                    click -> ui.buildings().showSites(click, faction, sites)));
        });
        rows.sort(Comparator.comparingDouble(Row::amount).reversed());
        return rows;
    }

    private Component usage(Player player, double used, double wanted, boolean open) {
        return open ? Component.text(ui.amount(player, used) + " / " + ui.amount(player, wanted), FactionEconomyUi.RED) : ui.text(player, used);
    }

    /** From what the buildings made to what reached the stores, one line for each thing that changed it. */
    private void factors(Player player, Faction faction, Resource resource, EconomyCycleReport report, Rhea.DialogBuilder page) {
        ResourceOriginReport origin = report.origins().get(resource);
        ResourceOriginReport.Factors factors = origin == null ? faction.getEconomy().getProductionFactors(resource) : origin.factors();
        List<Component[]> lines = new ArrayList<>();
        if (origin != null) lines.add(new Component[]{ui.tr(player, "base_yield"), ui.text(player, origin.base())});
        if (origin != null && Math.abs(origin.added()) >= .5) lines.add(new Component[]{ui.tr(player, "goods_bonus"), signed(player, origin.added())});
        lines.add(new Component[]{ui.tr(player, "factor_town"), percent(factors.town())});
        lines.add(new Component[]{ui.tr(player, "factor_charter"), percent(factors.charter())});
        lines.add(new Component[]{ui.tr(player, "factor_edicts"), percent(factors.edicts())});
        lines.add(new Component[]{ui.tr(player, "factor_upkeep"), percent(factors.upkeep())});
        ResourceFlowReport flow = report.resources().get(resource);
        if (flow != null) {
            if (flow.lostProduction() >= .5) lines.add(new Component[]{ui.tr(player, "lost"), signed(player, -flow.lostProduction())});
            lines.add(new Component[]{ui.tr(player, "made"), ui.text(player, flow.acceptedProduction()).color(FactionEconomyUi.COPPER)});
        }
        for (int i = 0; i < Math.min(FACTORS, lines.size()); i++) {
            ui.put(page, "factor_name_" + i, lines.get(i)[0]);
            ui.put(page, "factor_value_" + i, lines.get(i)[1]);
        }
    }

    private Component signed(Player player, double amount) {
        return Component.text((amount < 0 ? "-" : "+") + ui.amount(player, Math.abs(amount)), amount < 0 ? FactionEconomyUi.RED : FactionEconomyUi.SEA);
    }

    private Component percent(double factor) {
        int change = ui.percent(factor - 1);
        return Component.text(change == 0 ? "±0 %" : (change > 0 ? "+" : "") + change + " %",
                change == 0 ? FactionEconomyUi.DIM : change < 0 ? FactionEconomyUi.RED : FactionEconomyUi.SEA);
    }
}

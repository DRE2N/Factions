package de.erethon.factions.economy.gui;

import de.erethon.factions.economy.EconomyHistory;
import de.erethon.factions.economy.report.EconomyCycleReport;
import de.erethon.factions.economy.report.ResourceFlowReport;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.faction.Faction;
import de.erethon.rhea.Rhea;
import de.erethon.rhea.RheaTip;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** All goods as tiles, with one of them explained beside them. */
final class FactionGoodsUi {
    private static final int TILES = 35;

    private final FactionEconomyUi ui;

    FactionGoodsUi(FactionEconomyUi ui) { this.ui = ui; }

    static String icon(Resource resource) {
        return resource.isRetired() ? "other" : resource.getId();
    }

    /** Retired and hidden goods only show up while the town still has some of them in storage. */
    private static List<Resource> visible(Faction faction) {
        List<Resource> result = new ArrayList<>(Resource.visible());
        Arrays.stream(Resource.values()).filter(resource -> resource.isHidden() && faction.getStorage().getResource(resource) > 0)
                .forEach(result::add);
        return result.size() > TILES ? result.subList(0, TILES) : result;
    }

    GoodsForecast forecast(Faction faction, Resource resource) {
        EconomyCycleReport report = faction.getEconomy().getLastReport();
        boolean unmet = report.population().values().stream().anyMatch(level ->
                level.required().getOrDefault(resource, 0.0) > 0 && level.satisfaction().getOrDefault(resource, 0.0) < 1);
        return GoodsForecast.of(faction.getStorage().getResource(resource), faction.getStorage().getResourceLimit(resource),
                report.resources().get(resource), unmet);
    }

    /** Goods that are gone or soon will be, the most urgent first. */
    List<Resource> runningOut(Faction faction) {
        return Resource.visible().stream().filter(resource -> forecast(faction, resource).runningOut())
                .sorted(Comparator.comparingInt(resource -> forecast(faction, resource).days())).toList();
    }

    List<Resource> full(Faction faction) {
        return Resource.visible().stream()
                .filter(resource -> forecast(faction, resource).state() == GoodsForecast.State.FULL).toList();
    }

    static TextColor color(GoodsForecast forecast) {
        return switch (forecast.state()) {
            case EMPTY, SHORT -> FactionEconomyUi.RED;
            case FULL -> FactionEconomyUi.COPPER;
            case UNKNOWN, UNUSED -> FactionEconomyUi.DIM;
            default -> FactionEconomyUi.SEA;
        };
    }

    Component status(Player player, GoodsForecast forecast) {
        String key = switch (forecast.state()) {
            case SHORT, SHRINKING -> forecast.days() == 0 ? "stock_today" : forecast.days() == 1 ? "stock_day" : "stock_days";
            default -> "stock_" + forecast.state().name().toLowerCase(java.util.Locale.ROOT);
        };
        return ui.tr(player, key, Component.text(forecast.days())).color(color(forecast));
    }

    RheaTip tip(Player player, Faction faction, Resource resource) {
        GoodsForecast forecast = forecast(faction, resource);
        int stored = faction.getStorage().getResource(resource);
        int capacity = faction.getStorage().getResourceLimit(resource);
        RheaTip tip = ui.tip(ui.name(player, resource.displayName())).icon(icon(resource), FactionEconomyUi.COPPER)
                .text(status(player, forecast))
                .value(ui.tr(player, "stock"), Component.text(ui.amount(player, stored) + " / " + ui.amount(player, capacity)))
                .meter(share(stored, capacity), color(forecast));
        ResourceFlowReport flow = faction.getEconomy().getLastReport().resources().get(resource);
        if (flow != null) tip.value(ui.tr(player, "made"), ui.text(player, flow.acceptedProduction()))
                .value(ui.tr(player, "used"), ui.text(player, flow.consumed()));
        return tip;
    }

    static double share(double value, double whole) {
        return whole <= 0 ? 0 : value / whole;
    }

    void show(Player player, Faction faction, Resource selected) {
        List<Resource> all = visible(faction);
        List<Resource> urgent = runningOut(faction);
        Resource resource = selected != null ? selected : urgent.isEmpty() ? all.getFirst() : urgent.getFirst();
        Rhea.DialogBuilder page = ui.page(player, faction, "resources", click -> show(click, faction, resource));
        for (int i = 0; i < all.size(); i++) {
            Resource tile = all.get(i);
            GoodsForecast forecast = forecast(faction, tile);
            int stored = faction.getStorage().getResource(tile);
            boolean chosen = tile == resource;
            page.icon("good_" + i, icon(tile), chosen ? FactionEconomyUi.COPPER : forecast.runningOut() ? FactionEconomyUi.RED
                    : stored > 0 ? NamedTextColor.WHITE : FactionEconomyUi.DIM);
            double filled = stored <= 0 ? 0 : Math.max(.06, share(stored, faction.getStorage().getResourceLimit(tile)));
            page.meter("good_meter_" + i, FactionEconomyUi.track(filled, color(forecast)));
            if (chosen) page.meter("good_mark_" + i, 1, FactionEconomyUi.COPPER);
            // The second click on a good goes on to its page.
            page.action("resource:" + i, click -> {
                if (chosen) ui.showGood(click, faction, tile);
                else show(click, faction, tile);
            });
            page.hover("resource:" + i, tip(player, faction, tile));
        }
        for (String state : List.of("short", "full", "fine")) ui.put(page, "legend_" + state, ui.tr(player, "legend_" + state));

        GoodsForecast forecast = forecast(faction, resource);
        int stored = faction.getStorage().getResource(resource);
        int capacity = faction.getStorage().getResourceLimit(resource);
        page.icon("detail_icon", icon(resource), FactionEconomyUi.COPPER);
        ui.put(page, "detail_title", ui.name(player, resource.displayName()));
        ui.put(page, "detail_status", status(player, forecast));
        ui.put(page, "stock_label", ui.tr(player, "stock"));
        ui.put(page, "stock_value", Component.text(ui.amount(player, stored) + " / " + ui.amount(player, capacity)));
        page.meter("storage", share(stored, capacity), color(forecast));

        ResourceFlowReport flow = faction.getEconomy().getLastReport().resources().get(resource);
        if (flow != null) {
            double most = Math.max(flow.acceptedProduction(), flow.consumed());
            ui.put(page, "made_label", ui.tr(player, "made"));
            ui.put(page, "made_value", ui.text(player, flow.acceptedProduction()));
            page.meter("made", share(flow.acceptedProduction(), most), FactionEconomyUi.COPPER);
            ui.put(page, "used_label", ui.tr(player, "used"));
            ui.put(page, "used_value", ui.text(player, flow.consumed()));
            page.meter("used", share(flow.consumed(), most), FactionEconomyUi.SEA);
        }
        history(player, faction, resource, page);
        ui.put(page, "button", ui.tr(player, "good_flow"));
        page.action("good:flow", click -> ui.showGood(click, faction, resource));
        page.show(player);
    }

    private void history(Player player, Faction faction, Resource resource, Rhea.DialogBuilder page) {
        List<EconomyHistory.Sample> samples = ui.lastDays(faction);
        List<Double> made = new ArrayList<>(), used = new ArrayList<>();
        List<RheaTip> tips = new ArrayList<>();
        for (EconomyHistory.Sample sample : samples) {
            EconomyHistory.ResourceSample value = sample.resources().getOrDefault(resource, new EconomyHistory.ResourceSample(0, 0, 0));
            made.add(Math.max(0, value.produced()));
            used.add(Math.max(0, value.consumed()));
            tips.add(ui.tip(ui.day(player, sample)).icon(icon(resource), FactionEconomyUi.COPPER)
                    .value(ui.tr(player, "made"), Component.text(ui.amount(player, value.produced()), FactionEconomyUi.COPPER))
                    .value(ui.tr(player, "used"), Component.text(ui.amount(player, value.consumed()), FactionEconomyUi.SEA))
                    .value(ui.tr(player, "stock"), ui.text(player, value.stored())));
        }
        page.bars("history", made, used, FactionEconomyUi.COPPER, FactionEconomyUi.SEA);
        page.barHovers("history", tips);
        ui.put(page, "chart_caption", ui.tr(player, samples.isEmpty() ? "no_cycle" : "last_days"));
    }
}

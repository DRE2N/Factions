package de.erethon.factions.economy.gui;

import de.erethon.factions.Factions;
import de.erethon.factions.building.Building;
import de.erethon.factions.economy.population.PopulationLevel;
import de.erethon.factions.economy.report.PopulationLevelReport;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.faction.Faction;
import de.erethon.rhea.Rhea;
import de.erethon.rhea.RheaTip;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The five groups of citizens with their homes, their mood and what they need. */
final class FactionCitizenUi {
    private static final int NEEDS = 8;
    private static final double UNHAPPY = .4;

    private final FactionEconomyUi ui;

    FactionCitizenUi(FactionEconomyUi ui) { this.ui = ui; }

    static String icon(PopulationLevel level) {
        return "tier_" + level.name().toLowerCase(Locale.ROOT);
    }

    static TextColor moodColor(double happiness) {
        return happiness < UNHAPPY ? FactionEconomyUi.RED : FactionEconomyUi.SEA;
    }

    static int housing(Faction faction, PopulationLevel level) {
        return (int) faction.getAttributeValue("housing_" + level.name().toLowerCase(Locale.ROOT), 0);
    }

    void show(Player player, Faction faction, PopulationLevel selected) {
        Rhea.DialogBuilder page = ui.page(player, faction, "population", click -> show(click, faction, selected));
        PopulationLevel[] levels = PopulationLevel.values();
        for (int i = 0; i < levels.length; i++) {
            PopulationLevel level = levels[i];
            int count = faction.getPopulation(level);
            boolean chosen = level == selected;
            page.icon("tier_" + i, icon(level), chosen ? FactionEconomyUi.COPPER : count > 0 ? NamedTextColor.WHITE : FactionEconomyUi.DIM);
            ui.put(page, "tier_name_" + i, ui.name(player, level.displayName()).color(chosen ? FactionEconomyUi.COPPER : NamedTextColor.WHITE));
            ui.put(page, "tier_count_" + i, Component.text(ui.amount(player, count)));
            if (count > 0) page.meter("tier_mood_" + i, faction.getHappiness(level), moodColor(faction.getHappiness(level)));
            if (chosen) page.meter("tier_mark_" + i, 1, FactionEconomyUi.COPPER);
            page.action("tier:" + i, click -> show(click, faction, level));
            page.hover("tier:" + i, tierTip(player, faction, level));
        }

        PopulationLevelReport report = faction.getEconomy().getLastReport().population().get(selected);
        int count = faction.getPopulation(selected);
        int homes = housing(faction, selected);
        double happiness = faction.getHappiness(selected);
        ui.put(page, "detail_title", ui.name(player, selected.displayName()));
        page.icon("housing_icon", "home", NamedTextColor.WHITE);
        ui.put(page, "housing_label", ui.tr(player, "housing_of", ui.text(player, count), ui.text(player, homes)));
        page.meter("housing", homes <= 0 ? count > 0 ? 1 : 0 : (double) count / homes,
                count > homes ? FactionEconomyUi.RED : count == homes ? FactionEconomyUi.COPPER : FactionEconomyUi.SEA);

        page.icon("mood_icon", happiness < UNHAPPY ? "mood_low" : "mood", NamedTextColor.WHITE);
        boolean moving = report != null && count > 0 && ui.percent(report.targetHappiness()) != ui.percent(happiness);
        ui.put(page, "mood_label", moving
                ? ui.tr(player, "mood_moving", Component.text(ui.percent(happiness)), Component.text(ui.percent(report.targetHappiness())))
                : ui.tr(player, "mood_value", Component.text(ui.percent(happiness))));
        List<Rhea.Span> mood = new ArrayList<>();
        mood.add(new Rhea.Span(0, happiness, moodColor(happiness)));
        if (moving) {
            double mark = Math.clamp(report.targetHappiness(), .01, .99);
            mood.add(new Rhea.Span(mark - .01, mark + .01, FactionEconomyUi.COPPER));
        }
        page.meter("happiness", mood);
        if (report != null) page.hover("tier:mood", ui.tip(ui.tr(player, "mood")).icon("mood", FactionEconomyUi.COPPER)
                .value(ui.tr(player, "needs"), percentPoints(player, report.baseSatisfaction()))
                .value(ui.tr(player, "variety"), percentPoints(player, report.varietyBonus()))
                .value(ui.tr(player, "buildings"), percentPoints(player, report.modifierBonus()))
                .value(ui.tr(player, "mood_target"), Component.text(ui.percent(report.targetHappiness()) + " %", FactionEconomyUi.COPPER)));

        ui.put(page, "subheading", ui.tr(player, "needs"));
        needs(player, faction, selected, report, page);
        outlook(player, faction, selected, report, page);
        page.show(player);
    }

    private RheaTip tierTip(Player player, Faction faction, PopulationLevel level) {
        int count = faction.getPopulation(level);
        RheaTip tip = ui.tip(ui.name(player, level.displayName())).icon(icon(level), FactionEconomyUi.COPPER)
                .value(ui.tr(player, "population"), ui.text(player, count))
                .value(ui.tr(player, "housing"), ui.text(player, housing(faction, level)));
        if (count > 0) tip.value(ui.tr(player, "mood"), Component.text(ui.percent(faction.getHappiness(level)) + " %"))
                .meter(faction.getHappiness(level), moodColor(faction.getHappiness(level)));
        List<Component> unlocks = Factions.get().getBuildingManager().getBuildings().stream()
                .filter(Building::isShownInBuildingMenu)
                .filter(building -> building.getRequiredPopulation().containsKey(level))
                .map(building -> ui.name(player, ui.buildingName(building.getId()))).toList();
        if (!unlocks.isEmpty()) tip.text(ui.tr(player, "unlocks", ui.list(unlocks, 6)).color(FactionEconomyUi.SOFT));
        return tip;
    }

    private Component percentPoints(Player player, double value) {
        int points = ui.percent(value);
        return Component.text((points > 0 ? "+" : "") + points + " %", points < 0 ? FactionEconomyUi.RED : NamedTextColor.WHITE);
    }

    private void needs(Player player, Faction faction, PopulationLevel level, PopulationLevelReport report, Rhea.DialogBuilder page) {
        List<Resource> needs = level.getResources().stream().sorted().limit(NEEDS).toList();
        for (int i = 0; i < needs.size(); i++) {
            Resource resource = needs.get(i);
            // The satisfaction also counts goods that were eaten instead, such as fish in place of grain.
            double met = report == null ? 0 : report.satisfaction().getOrDefault(resource, 0.0);
            double wanted = report == null ? 0 : report.required().getOrDefault(resource, 0.0);
            boolean open = wanted > 0 && met < 1;
            page.icon("need_" + i, FactionGoodsUi.icon(resource), wanted <= 0 ? FactionEconomyUi.DIM : NamedTextColor.WHITE);
            ui.put(page, "need_name_" + i, ui.name(player, resource.displayName()));
            if (wanted > 0) {
                ui.put(page, "need_value_" + i, Component.text(ui.amount(player, wanted * met) + " / " + ui.amount(player, wanted),
                        open ? FactionEconomyUi.RED : FactionEconomyUi.SOFT));
                page.meter("need_meter_" + i, FactionEconomyUi.track(met, open ? FactionEconomyUi.RED : FactionEconomyUi.SEA));
            }
            page.action("need:" + i, click -> ui.showGood(click, faction, resource));
            page.hover("need:" + i, ui.goods().tip(player, faction, resource));
        }
    }

    /** One line on what keeps citizens from rising, or what could make them fall. */
    private void outlook(Player player, Faction faction, PopulationLevel level, PopulationLevelReport report, Rhea.DialogBuilder page) {
        String icon = "check", key;
        TextColor color = FactionEconomyUi.SEA;
        Component detail = Component.empty();
        List<String> reasons = List.of();
        if (report == null) {
            key = "no_cycle";
        } else if (faction.getPopulation(level) == 0) {
            key = "no_citizens";
            icon = "users";
            color = FactionEconomyUi.DIM;
        } else if (!report.levelDownRisks().isEmpty()) {
            key = "fall_risk";
            icon = "alert";
            color = FactionEconomyUi.RED;
            reasons = report.levelDownRisks();
        } else if (level.above() == level) {
            key = "top_tier";
        } else if (!report.levelUpBlockers().isEmpty()) {
            key = "rise_blocked";
            icon = "lock";
            color = FactionEconomyUi.COPPER;
            reasons = report.levelUpBlockers();
        } else {
            key = "rise_open";
            icon = "up";
            detail = ui.name(player, level.above().displayName());
        }
        if (!reasons.isEmpty()) detail = ui.list(reasons.stream().map(reason -> blocker(player, reason)).toList(), 5);
        page.icon("outlook_icon", icon, color);
        ui.put(page, "outlook", ui.tr(player, key, detail));
        if (!reasons.isEmpty()) {
            RheaTip tip = ui.tip(ui.tr(player, key.equals("fall_risk") ? "fall" : "rise")).icon(icon, color);
            for (String reason : reasons) tip.text(ui.name(player, Component.translatable("factions.economy.reason." + reason.replace(':', '.'))));
            page.hover("tier:outlook", tip);
        }
    }

    private Component blocker(Player player, String reason) {
        if (reason.startsWith("resource:")) {
            Resource resource = Resource.getById(reason.substring("resource:".length()));
            if (resource != null) return ui.name(player, resource.displayName());
        }
        return ui.tr(player, "blocker_" + reason);
    }
}

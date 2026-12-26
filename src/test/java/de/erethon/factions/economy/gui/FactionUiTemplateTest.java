package de.erethon.factions.economy.gui;

import de.erethon.factions.building.RequirementFail;
import de.erethon.factions.economy.population.PopulationLevel;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.rhea.RheaTemplate;
import de.erethon.rhea.RheaText;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FactionUiTemplateTest {
    private static final List<String> ECONOMY = List.of("overview", "population", "resources", "good", "buildings-town", "buildings-ready",
            "buildings-all", "site", "settings");
    private static final List<String> WAR = List.of("logistics", "chest", "effort", "edicts", "front");

    private static RheaTemplate template(String id) {
        return RheaTemplate.read(FactionUiTemplateTest.class.getResourceAsStream("/rhea/templates/" + id + ".json"));
    }

    @Test
    void economyPagesShareTheirTabs() {
        for (String id : ECONOMY) {
            RheaTemplate template = template(id);
            for (String slot : List.of("header", "faction", "nav_overview", "nav_population", "nav_resources", "nav_buildings", "refresh_label")) {
                assertNotNull(template.slot(slot), id + ": " + slot);
            }
            assertTrue(template.actions().containsAll(List.of("go:overview", "go:population", "go:resources", "go:buildings", "refresh")), id);
            assertFalse(template.actions().contains("go:war"), id);
        }
    }

    @Test
    void warPagesAreAWindowOfTheirOwn() {
        for (String id : WAR) {
            RheaTemplate template = template(id);
            for (String slot : List.of("header", "faction", "view_title", "refresh_label", "tab_logistics", "tab_front", "tab_chest", "tab_effort", "tab_edicts")) {
                assertNotNull(template.slot(slot), id + ": " + slot);
            }
            assertFalse(template.actions().contains("go:overview"), id);
        }
        assertTrue(template("faction-profile-member").actions().contains("profile:war"));
        assertFalse(template("faction-profile").actions().contains("profile:war"));
    }

    @Test
    void visualBindingsExistOnTheirPages() {
        Map<String, List<String>> visuals = Map.of("overview", List.of("people", "mood", "trend"),
                "population", List.of("housing", "happiness", "tier_mood_4", "tier_mark_4", "need_meter_7"),
                "resources", List.of("storage", "made", "used", "history", "good_meter_34", "good_mark_34"),
                "site", List.of("progress", "chest_in", "chest_out"), "front", List.of("depot"));
        visuals.forEach((page, ids) -> ids.forEach(id -> assertNotNull(template(page).visual(id), page + ": " + id)));
    }

    @Test
    void everyGoodAndEveryTierHasItsIcon() {
        RheaTemplate template = template("resources");
        assertTrue(Resource.active().size() <= 35);
        for (Resource resource : Resource.values()) assertTrue(template.hasGlyph(FactionGoodsUi.icon(resource)), resource.name());
        for (PopulationLevel level : PopulationLevel.values()) assertTrue(template.hasGlyph(FactionCitizenUi.icon(level)), level.name());
        for (String icon : List.of("home", "mood", "mood_low", "users", "coins", "hammer", "alert", "check", "lock", "up", "next", "building")) {
            assertTrue(template.hasGlyph(icon), icon);
        }
    }

    /** Labels that never change have to fit without being cut off. */
    @Test
    void labelsFitTheirSlots() {
        Map<String, Map<String, List<String>>> labels = new LinkedHashMap<>();
        labels.put("overview", Map.of("header", List.of("header"), "nav_overview", List.of("nav_overview"), "nav_population", List.of("nav_population"),
                "nav_resources", List.of("nav_resources"), "nav_buildings", List.of("nav_buildings"), "refresh_label", List.of("refresh"),
                "card_people_title", List.of("population"), "card_mood_title", List.of("mood"), "card_payday_title", List.of("payday"),
                "trend_heading", List.of("trend_heading")));
        labels.put("resources", Map.of("legend_short", List.of("legend_short"), "legend_full", List.of("legend_full"), "legend_fine", List.of("legend_fine"),
                "button", List.of("good_flow"), "made_label", List.of("made"), "used_label", List.of("used"), "stock_label", List.of("stock"),
                "detail_status", List.of("stock_unknown", "stock_empty", "stock_today", "stock_full", "stock_growing", "stock_steady", "stock_unused")));
        labels.put("buildings-all", Map.of("filter_town", List.of("filter_town"), "filter_ready", List.of("filter_ready"), "filter_all", List.of("filter_all"),
                "button", List.of("place", "locked", "open"), "flow_in_name", List.of("no_inputs"), "flow_out_name", List.of("no_outputs", "housing"),
                "flow_out_value", List.of("variable"), "subheading", List.of("costs", "no_cost")));
        labels.put("good", Map.of("makers_heading", List.of("makers"), "users_heading", List.of("users"), "factors_heading", List.of("factors"),
                "maker_name_0", List.of("no_makers", "nodes"), "maker_value_0", List.of("not_built", "in_construction"), "user_name_0", List.of("no_users"),
                "factor_name_0", List.of("base_yield", "goods_bonus", "factor_town", "factor_charter", "factor_edicts", "factor_upkeep", "lost", "made"),
                "all_goods", List.of("all_goods")));
        labels.put("site", Map.of("chests_label", List.of("chests"), "chest_in_label", List.of("chest_in"), "chest_out_label", List.of("chest_out"),
                "settings_button", List.of("settings", "no_settings"), "button", List.of("begin_upgrade"), "progress_note", List.of("upgrade_ready")));
        List<String> tooLong = new ArrayList<>();
        for (String language : List.of("english", "german")) {
            YamlConfiguration file = YamlConfiguration.loadConfiguration(new File("src/main/resources/languages/" + language + ".yml"));
            labels.forEach((page, slots) -> slots.forEach((id, keys) -> {
                RheaTemplate.Slot slot = template(page).slot(id);
                RheaText text = new RheaText(getClass().getResourceAsStream("/rhea/templates/fonts/" + slot.fontFile()), (float) slot.fontSize(), slot.fontOversample());
                for (String key : keys) {
                    String label = file.getString("rhea." + key);
                    assertNotNull(label, language + ": " + key);
                    if (text.wrap(Component.text(label), slot.width()).size() > 1) tooLong.add(page + "/" + id + " " + language + ": " + label);
                }
            }));
        }
        assertEquals(List.of(), tooLong);
    }

    /** The labels are looked up by name, so a missing one would only be noticed in the game. */
    @Test
    void labelsWithBuiltNamesExist() {
        for (String language : List.of("english", "german")) {
            YamlConfiguration file = YamlConfiguration.loadConfiguration(new File("src/main/resources/languages/" + language + ".yml"));
            for (RequirementFail fail : RequirementFail.values()) assertNotNull(file.getString("rhea.blocked_" + fail.name().toLowerCase(Locale.ROOT)), fail.name());
            for (GoodsForecast.State state : GoodsForecast.State.values()) {
                if (state == GoodsForecast.State.SHORT || state == GoodsForecast.State.SHRINKING) continue;
                assertNotNull(file.getString("rhea.stock_" + state.name().toLowerCase(Locale.ROOT)), state.name());
            }
            for (String key : List.of("stock_today", "stock_day", "stock_days", "blocker_housing", "blocker_prerequisites", "blocker_sustain_resources", "blocker_low_happiness")) {
                assertNotNull(file.getString("rhea." + key), key);
            }
        }
    }

    /** Players do not see the chat behind the pages, so they have to be able to read why something did not work. */
    @Test
    void warMessagesFitTheirLine() {
        Map<String, List<String>> messages = new LinkedHashMap<>();
        for (String key : List.of("war.muster.noPermission", "war.muster.noRoute", "war.muster.noDestination", "war.muster.nothingToSend",
                "war.muster.routeSearching", "war.muster.routeUnavailable", "war.chest.noSendPermission", "war.chest.noDonatePermission",
                "war.chest.nothingDonated", "war.chest.empty", "war.effort.nothingDonated", "war.edict.voteNotAllowed",
                "error.playerIsNotInAnAlliance", "error.permitlessAlliance", "error.noPermission", "error.regionAlreadyClaimed")) {
            messages.put(key, List.of());
        }
        messages.put("rhea.muster_sent", List.of("Nordfeste", "120 supplies, 80 weapons, 60 stone, 40 wood"));
        messages.put("war.chest.donated", List.of("Bomboklad", "250", "Reparaturvorräte"));
        messages.put("war.effort.donated", List.of("Bomboklad", "250", "Reparaturvorräte"));
        messages.put("war.objective.claimed", List.of("Nordfeste"));
        messages.put("war.edict.voteSet", List.of("Erlass der offenen Straßen"));
        messages.put("war.edict.voteRemoved", List.of("Erlass der offenen Straßen"));
        messages.put("war.objective.upgrade.bought", List.of("Schnellere Reparatur", "Nordfeste"));
        messages.put("error.warObjectiveNotOperator", List.of("Nordfeste"));
        messages.put("error.warObjectiveUpgradeUnsupported", List.of("Schnellere Reparatur"));
        messages.put("error.warObjectiveUpgradeMaxed", List.of("Schnellere Reparatur"));
        messages.put("error.warObjectiveDepotMissing", List.of("200 stone, 100 wood"));
        messages.put("error.factionHasNotEnoughMoney", List.of("500"));
        List<String> tooLong = new ArrayList<>();
        for (String page : List.of("logistics", "chest", "effort", "edicts", "front")) {
            RheaTemplate template = RheaTemplate.read(getClass().getResourceAsStream("/rhea/templates/" + page + ".json"));
            assertTrue(template.actions().contains("war:notice"), page);
            RheaTemplate.Slot slot = template.slot("notice");
            RheaText text = new RheaText(getClass().getResourceAsStream("/rhea/templates/fonts/" + slot.fontFile()), (float) slot.fontSize(), slot.fontOversample());
            for (String language : List.of("english", "german")) {
                YamlConfiguration file = YamlConfiguration.loadConfiguration(new File("src/main/resources/languages/" + language + ".yml"));
                messages.forEach((key, values) -> {
                    String message = file.getString(key);
                    assertNotNull(message, language + ": " + key);
                    for (int i = 0; i < values.size(); i++) {
                        message = message.replace("<arg:" + i + ">", values.get(i));
                    }
                    message = message.replaceAll("<[^>]+>", "");
                    if (text.wrap(Component.text(message), slot.width()).size() > slot.height() / slot.lineAdvance()) {
                        tooLong.add(page + " " + language + ": " + message);
                    }
                });
            }
        }
        assertEquals(List.of(), tooLong);
    }

    @Test
    void missingBuildingTranslationsBecomeMeasuredText() {
        Component value = Component.text("Site: ").append(
                Component.translatable("factions.building.buildings.apple_tree.name"));
        Component printable = FactionEconomyUi.printable(value);
        assertTrue(printable instanceof TextComponent);
        assertTrue(printable.children().getFirst() instanceof TextComponent);
        assertTrue(((TextComponent) printable.children().getFirst()).content().equals("Apple Tree"));
    }
}

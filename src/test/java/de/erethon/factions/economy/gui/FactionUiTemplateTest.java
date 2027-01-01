package de.erethon.factions.economy.gui;

import de.erethon.factions.building.RequirementFail;
import de.erethon.factions.economy.population.PopulationLevel;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.war.WarObjectiveTier;
import de.erethon.factions.war.WarObjectiveUpgrade;
import de.erethon.factions.war.campaign.TrackEvent;
import de.erethon.factions.war.campaign.WarTrack;
import de.erethon.factions.war.edict.EdictEffect;
import de.erethon.factions.war.edict.EdictTarget;
import de.erethon.rhea.RheaTemplate;
import de.erethon.rhea.RheaText;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FactionUiTemplateTest {
    private static final List<String> ECONOMY = List.of("overview", "population", "resources", "good", "buildings-town", "buildings-ready",
            "buildings-all", "site", "settings");
    /** The first five have a second version for those who can give orders. */
    private static final List<String> WAR = List.of("war-map", "war-region", "war-score", "war-alliance", "war-edicts",
            "war-map-officer", "war-region-officer", "war-score-officer", "war-alliance-officer", "war-edicts-officer", "war-front", "war-supply", "war-chest");

    private static RheaTemplate template(String id) {
        return RheaTemplate.read(FactionUiTemplateTest.class.getResourceAsStream("/rhea/templates/" + id + ".json"));
    }

    @Test
    void economyPagesShareTheirTabs() {
        for (String id : ECONOMY) {
            RheaTemplate template = template(id);
            for (String slot : List.of("header", "faction", "nav_overview", "nav_population", "nav_resources", "nav_buildings")) {
                assertNotNull(template.slot(slot), id + ": " + slot);
            }
            assertTrue(template.actions().containsAll(List.of("go:overview", "go:population", "go:resources", "go:buildings")), id);
            assertFalse(template.actions().contains("refresh"), id);
            assertFalse(template.actions().contains("go:war"), id);
        }
    }

    @Test
    void warPagesAreAWindowOfTheirOwn() {
        for (String id : WAR) {
            RheaTemplate template = template(id);
            boolean officer = WAR.indexOf(id) >= 5;
            for (String slot : List.of("header", "faction", "nav_map", "nav_score", "nav_alliance", "nav_edicts")) {
                assertNotNull(template.slot(slot), id + ": " + slot);
            }
            // Members have nothing to click on the page of a region that could be refused
            if (!id.equals("war-region")) {
                assertNotNull(template.slot("notice"), id);
                assertTrue(template.actions().contains("war:notice"), id);
            }
            assertEquals(officer, template.actions().contains("go:supply"), id);
            assertFalse(template.actions().contains("go:population"), id);
            assertFalse(template.actions().contains("refresh"), id);
        }
        assertTrue(template("faction-profile-member").actions().contains("profile:war"));
        assertFalse(template("faction-profile").actions().contains("profile:war"));
    }

    /** Only those who lead a faction get orders, and everyone has the same map. */
    @Test
    void ordersAreOnlyOnTheOfficersPages() {
        for (String action : List.of("order:command", "order:front", "order:supply", "order:chest")) {
            assertTrue(template("war-region-officer").actions().contains(action), action);
            assertFalse(template("war-region").actions().contains(action), action);
        }
        assertTrue(template("war-alliance-officer").actions().contains("donate:0"));
        assertFalse(template("war-alliance").actions().contains("donate:0"));
        for (String id : List.of("war-map", "war-map-officer", "war-region", "war-region-officer")) {
            RheaTemplate template = template(id);
            // The areas have the IDs of the regions, which are not consecutive
            List<String> regions = template.actions().stream().filter(action -> action.matches("war:\\d+")).toList();
            assertEquals(36, regions.size(), id);
            for (String region : regions) assertNotNull(template.area(region).marker(), id + ": " + region);
        }
    }

    @Test
    void visualBindingsExistOnTheirPages() {
        Map<String, List<String>> visuals = Map.of("overview", List.of("people", "mood", "trend"),
                "population", List.of("housing", "happiness", "tier_mood_4", "tier_mark_4", "need_meter_7"),
                "resources", List.of("storage", "made", "used", "history", "good_meter_34", "good_mark_34"),
                "site", List.of("progress", "chest_in", "chest_out"), "war-front", List.of("supplies_bar", "upgrade_level_5", "upgrade_mark_5"),
                "war-region-officer", List.of("capture_bar", "supplies_bar"), "war-supply", List.of("good_steps_6"));
        visuals.forEach((page, ids) -> ids.forEach(id -> assertNotNull(template(page).visual(id), page + ": " + id)));
    }

    @Test
    void everyGoodAndEveryTierHasItsIcon() {
        RheaTemplate template = template("resources");
        assertTrue(Resource.active().size() <= 35);
        for (Resource resource : Resource.values()) assertTrue(template.hasGlyph(FactionGoodsUi.icon(resource)), resource.name());
        for (PopulationLevel level : PopulationLevel.values()) assertTrue(template.hasGlyph(FactionCitizenUi.icon(level)), level.name());
        for (String icon : List.of("home", "mood", "mood_low", "users", "coins", "hammer", "alert", "check", "lock", "up", "next", "building",
                "flag", "star", "crown", "scroll", "clock", "chest", "horses", "right", "marker")) {
            assertTrue(template.hasGlyph(icon), icon);
        }
        for (WarObjectiveUpgrade upgrade : WarObjectiveUpgrade.values()) assertTrue(template.hasGlyph(FactionWarUi.upgradeIcon(upgrade)), upgrade.name());
        for (WarTrack track : WarTrack.values()) assertTrue(template.hasGlyph(FactionWarUi.trackIcon(track)), track.name());
        for (EdictEffect effect : EdictEffect.values()) assertTrue(template.hasGlyph(FactionWarUi.edictIcon(effect)), effect.name());
    }

    /** Labels that never change have to fit without being cut off. */
    @Test
    void labelsFitTheirSlots() {
        Map<String, Map<String, List<String>>> labels = new LinkedHashMap<>();
        labels.put("overview", Map.of("header", List.of("header"), "nav_overview", List.of("nav_overview"), "nav_population", List.of("nav_population"),
                "nav_resources", List.of("nav_resources"), "nav_buildings", List.of("nav_buildings"),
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
        labels.put("war-map-officer", Map.of("nav_map", List.of("war_map"), "nav_score", List.of("war_score"), "nav_alliance", List.of("war_alliance"),
                "nav_edicts", List.of("war_edicts"), "nav_supply", List.of("war_supply"), "phase_note", List.of("war_phase_capital", "war_phase_scoring", "war_phase_truce", "war_phase_peace"),
                "notice", List.of("war_pick_town", "war_pick_chest", "war_fights"), "nearest", List.of("war_way_fight", "war_way_waypoint", "war_cancel"),
                "rank_regions_label", List.of("war_regions"), "fight_name_0", List.of("war_no_fights")));
        labels.put("war-region", Map.of("capture_heading", List.of("war_capture"), "region_state", List.of("war_calm", "war_open", "war_fight"), "capture_name_0", List.of("war_no_attack"),
                "command_label", List.of("war_command"), "waypoint_label", List.of("war_waypoint"), "worth_label", List.of("war_worth"),
                "way", List.of("war_way"), "overview", List.of("war_overview")));
        labels.put("war-region-officer", Map.of("supplies_label", List.of("war_supplies"), "gate_label", List.of("war_gate"), "crystals_label", List.of("war_crystals"),
                "order_command", List.of("war_order_command", "war_order_commanded"), "order_front", List.of("war_order_front"),
                "order_supply", List.of("war_order_supply"), "order_chest", List.of("war_order_chest")));
        labels.put("war-score", Map.of("titles_heading", List.of("war_titles"), "history", List.of("war_history"), "title_name_0", List.of("war_no_title"),
                "plan_heading", List.of("war_timetable_zone"), "today_label", List.of("war_today"), "total_label", List.of("war_total")));
        labels.put("war-alliance", Map.of("effort_heading", List.of("war_effort"), "effort_next", List.of("war_effort_done"), "realm_button", List.of("war_to_edicts"),
                "realm_1", List.of("war_no_edicts"), "bonus_label_0", List.of("war_chest"), "bonus_label_1", List.of("war_nodes"), "bonus_label_2", List.of("war_upgrade_cost")));
        labels.put("war-edicts", Map.of("edict_state_0", List.of("war_in_force"), "vote_0", List.of("war_vote", "war_unvote"),
                "edict_target_0", List.of("war_target_emperor", "war_target_others", "war_target_all")));
        labels.put("war-front", Map.of("upgrade_name_0", List.of("upgrade_point_value", "upgrade_crystal_capacity", "upgrade_crystal_recharge", "upgrade_repair_rate",
                "upgrade_objective_guards", "upgrade_waypoint"), "buy", List.of("war_buy", "war_maxed", "war_no_command", "war_unavailable"), "supplies_label", List.of("war_supplies"),
                "to_map", List.of("war_to_map"), "to_supply", List.of("war_to_supply"), "way", List.of("war_way")));
        labels.put("war-supply", Map.of("switch_town", List.of("war_town"), "switch_chest", List.of("war_chest"), "change", List.of("war_choose_target", "war_change_target"),
                "load_name", List.of("war_route_searching", "war_route_none", "war_not_planned", "war_too_little", "war_due"), "send", List.of("war_send"), "to_name", List.of("war_no_target")));
        labels.put("war-chest", Map.of("send", List.of("war_send_caravan"), "donate_0", List.of("war_all"), "from_name", List.of("war_chest")));
        labels.put("living-contracts", Map.of("header", List.of("living_header"), "nav_contracts", List.of("living_contracts"), "nav_wanted", List.of("living_wanted"),
                "nav_regions", List.of("living_regions"), "way_label", List.of("living_way_label"), "group_label", List.of("living_players"), "time_label", List.of("living_time"),
                "group_value", List.of("living_any"), "reward_label_0", List.of("living_xp", "living_supplies"), "do", List.of("living_take", "living_way")));
        labels.put("living-towns-officer", Map.of("nav_towns", List.of("living_towns"), "threat_label", List.of("living_town_open"), "group_label", List.of("living_town_held"),
                "time_label", List.of("living_town_left"), "reward_label_0", List.of("living_town_herones"), "do", List.of("living_town_deliver"), "post", List.of("living_town_post"),
                "reason", List.of("living_town_where")));
        labels.put("living-contracts-closed", Map.of("state", List.of("living_fetch", "living_elsewhere")));
        labels.put("living-wanted", Map.of("trait_name_0_0", List.of("living_trait_armored", "living_trait_brutal", "living_trait_swift", "living_trait_calls_archers", "living_trait_flees_once")));
        labels.put("living-contracts-empty", Map.of("empty_text", List.of("living_no_alliance", "living_no_contracts", "living_all_done", "living_no_leaders", "living_no_regions")));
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
            for (WarObjectiveUpgrade upgrade : WarObjectiveUpgrade.values()) {
                assertNotNull(file.getString("rhea.war_about_" + upgrade.name().toLowerCase(Locale.ROOT)), upgrade.name());
            }
            for (TrackEvent event : TrackEvent.values()) assertNotNull(file.getString("rhea.war_event_" + event.name().toLowerCase(Locale.ROOT)), event.name());
            for (EdictEffect effect : EdictEffect.values()) assertNotNull(file.getString("rhea.war_effect_" + effect.name().toLowerCase(Locale.ROOT)), effect.name());
            for (EdictTarget target : EdictTarget.values()) assertNotNull(file.getString("rhea.war_target_" + target.name().toLowerCase(Locale.ROOT)), target.name());
            for (WarObjectiveTier tier : WarObjectiveTier.values()) assertNotNull(file.getString("rhea.war_tier_" + tier.name().toLowerCase(Locale.ROOT)), tier.name());
            for (String phase : List.of("capital", "scoring", "truce", "peace", "undefined")) assertNotNull(file.getString("rhea.war_phase_" + phase), phase);
            for (String key : List.of("stock_today", "stock_day", "stock_days", "blocker_housing", "blocker_prerequisites", "blocker_sustain_resources", "blocker_low_happiness")) {
                assertNotNull(file.getString("rhea." + key), key);
            }
        }
    }

    /** Every key that the war window asks for by its full name. */
    @Test
    void warLabelsExist() throws IOException {
        String source = Files.readString(Path.of("src/main/java/de/erethon/factions/economy/gui/FactionWarUi.java"));
        for (String language : List.of("english", "german")) {
            YamlConfiguration file = YamlConfiguration.loadConfiguration(new File("src/main/resources/languages/" + language + ".yml"));
            Pattern.compile("tr\\((?:viewer|now), \"([a-z_]+)\"[,)]").matcher(source).results()
                    .forEach(key -> assertNotNull(file.getString("rhea.war_" + key.group(1)), language + ": " + key.group(1)));
        }
    }

    /** Players do not see the chat behind the pages, so they have to be able to read why something did not work. */
    @Test
    void warMessagesFitTheirLine() {
        Map<String, List<String>> refused = messages("error.noPermission", "error.playerIsNotInAnAlliance", "error.permitlessAlliance",
                "war.muster.noPermission", "war.muster.noRoute", "war.chest.noSendPermission");
        Map<String, List<String>> sent = messages("war.muster.noRoute", "war.muster.noDestination", "war.muster.nothingToSend", "war.muster.routeSearching",
                "war.muster.routeUnavailable", "war.chest.noSendPermission", "war.chest.noDonatePermission", "war.chest.nothingDonated", "war.chest.empty");
        sent.put("rhea.war_sent", List.of("Grenzgebiet 31", "200"));
        sent.put("rhea.war_supply_redirected", List.of("Grenzgebiet 31"));
        sent.put("rhea.war_chest_redirected", List.of("Grenzgebiet 31"));
        sent.put("war.chest.donated", List.of("Bomboklad", "250", "Waffen"));
        Map<String, List<String>> region = messages("error.noPermission", "error.regionAlreadyClaimed", "error.permitlessAlliance",
                "war.muster.noPermission", "war.muster.noRoute", "war.chest.noSendPermission");
        region.put("war.objective.claimed", List.of("Grenzgebiet 31"));
        region.put("rhea.war_supply_redirected", List.of("Grenzgebiet 31"));
        region.put("rhea.war_chest_redirected", List.of("Grenzgebiet 31"));
        region.put("rhea.war_coordinates", List.of("Grenzgebiet 31", "-1240", "-3380"));
        Map<String, List<String>> front = messages("error.noPermission");
        front.put("war.objective.upgrade.bought", List.of("Kristallkapazität", "Grenzgebiet 31"));
        front.put("error.warObjectiveNotOperator", List.of("Grenzgebiet 31"));
        front.put("error.warObjectiveUpgradeUnsupported", List.of("Wegpunkt"));
        front.put("error.warObjectiveUpgradeMaxed", List.of("Kristallkapazität"));
        front.put("error.warObjectiveDepotMissing", List.of("200 stone, 100 wood"));
        front.put("error.factionHasNotEnoughMoney", List.of("500"));
        Map<String, List<String>> effort = messages("war.effort.nothingDonated", "war.chest.noDonatePermission");
        effort.put("war.effort.donated", List.of("Bomboklad", "250", "Belagerungsgerät"));
        Map<String, List<String>> edicts = messages("war.edict.voteNotAllowed");
        edicts.put("war.edict.voteSet", List.of("Erlass der offenen Straßen"));
        edicts.put("war.edict.voteRemoved", List.of("Erlass der offenen Straßen"));
        List<String> tooLong = new ArrayList<>();
        Map.of("war-map-officer", refused, "war-region-officer", region, "war-front", front, "war-supply", sent, "war-chest", sent,
                "war-alliance-officer", effort, "war-edicts", edicts).forEach((page, messages) -> {
            RheaTemplate.Slot slot = template(page).slot("notice");
            RheaText text = new RheaText(getClass().getResourceAsStream("/rhea/templates/fonts/" + slot.fontFile()), (float) slot.fontSize(), slot.fontOversample());
            for (String language : List.of("english", "german")) {
                YamlConfiguration file = YamlConfiguration.loadConfiguration(new File("src/main/resources/languages/" + language + ".yml"));
                messages.forEach((key, values) -> {
                    String message = file.getString(key);
                    assertNotNull(message, language + ": " + key);
                    for (int i = 0; i < values.size(); i++) message = message.replace("<arg:" + i + ">", values.get(i));
                    message = message.replaceAll("<[^>]+>", "");
                    if (text.wrap(Component.text(message), slot.width()).size() > slot.height() / slot.lineAdvance()) tooLong.add(page + " " + language + ": " + message);
                });
            }
        });
        assertEquals(List.of(), tooLong);
    }

    private static Map<String, List<String>> messages(String... keys) {
        Map<String, List<String>> messages = new LinkedHashMap<>();
        for (String key : keys) messages.put(key, List.of());
        return messages;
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

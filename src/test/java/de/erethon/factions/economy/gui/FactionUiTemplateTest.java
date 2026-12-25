package de.erethon.factions.economy.gui;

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
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FactionUiTemplateTest {
    @Test
    void sharedBindingsExistOnEveryPage() {
        for (String id : List.of("overview", "population", "resources", "buildings",
                "building-detail", "site", "settings", "logistics", "chest", "effort", "front")) {
            RheaTemplate template = RheaTemplate.read(getClass().getResourceAsStream("/rhea/templates/" + id + ".json"));
            for (String slot : List.of("header", "faction", "view_title", "nav_overview", "nav_population",
                    "nav_resources", "nav_buildings", "nav_war", "refresh_label")) {
                assertNotNull(template.slot(slot), id + ": " + slot);
            }
            for (String action : List.of("go:overview", "go:population", "go:resources",
                    "go:buildings", "go:war", "refresh")) {
                assertTrue(template.actions().contains(action), id + ": " + action);
            }
        }
    }

    @Test
    void visualBindingsExistOnTheirPages() {
        RheaTemplate population = RheaTemplate.read(getClass().getResourceAsStream("/rhea/templates/population.json"));
        population.visual("housing");
        population.visual("happiness");
        RheaTemplate resources = RheaTemplate.read(getClass().getResourceAsStream("/rhea/templates/resources.json"));
        resources.visual("storage");
        resources.visual("history");
        RheaTemplate site = RheaTemplate.read(getClass().getResourceAsStream("/rhea/templates/site.json"));
        site.visual("progress");
        RheaTemplate front = RheaTemplate.read(getClass().getResourceAsStream("/rhea/templates/front.json"));
        front.visual("depot");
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

package de.erethon.factions.building;

import de.erethon.rhea.RheaTemplate;
import de.erethon.rhea.RheaText;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.TranslatableComponent;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuildingEffectTextTest {

    private static final String MILL = """
            effects:
              AddHappiness:
                displayName: ResourceProduction
                levels: {citizen: -1, noblemen: -1, patrician: -1}
              ResourceConsumption:
                displayName: ResourceProduction
                consumption: {grain: 440}
              ResourceProduction:
                displayName: Resource production
                production: {bread: 110}
            """;

    @Test
    void saysWhatTheMillDoes() throws Exception {
        assertEquals(List.of("Verbraucht 440 Getreide", "Produziert 110 Brot", "-1 % Zufriedenheit: Bürger, Patrizier, Adliger"),
                describe(MILL, "german"));
        assertEquals("Uses 440 Grain", describe(MILL, "english").getFirst());
    }

    @Test
    void groupsHappinessByValue() throws Exception {
        assertEquals(List.of("+8 % Zufriedenheit: Patrizier", "+5 % Zufriedenheit: Adliger"), describe("""
                effects:
                  AddHappiness:
                    levels: {patrician: 8, noblemen: 5, citizen: 0}
                """, "german"));
    }

    @Test
    void saysWhatChangesForOtherBuildings() throws Exception {
        assertEquals(List.of("+220 % Produktion: Stein", "-50 % Verbrauch: Getreide"), describe("""
                effects:
                  ModifyProduction:
                    production: {stone: 2.2}
                    consumption: {grain: -0.5, bread: 0}
                """, "german"));
    }

    @Test
    void keepsNamesFromAuthors() throws Exception {
        assertEquals(List.of("Mahlwerk: Produziert 110 Brot", "Hofnarr", "Heilt Mitglieder"), describe("""
                effects:
                  ResourceProduction: {displayName: Mahlwerk, production: {bread: 110}}
                  AddPolicy: {displayName: Hofnarr}
                  Regeneration: {}
                """, "german"));
    }

    @Test
    void everyEffectHasAName() {
        for (File file : new File("src/main/java/de/erethon/factions/building/effects").listFiles()) {
            String id = file.getName().replace(".java", "");
            if (id.equals("ResourceChainEffect")) continue;
            assertTrue(BuildingEffectText.NAMED.contains(id), id);
            for (String language : List.of("english", "german")) {
                assertFalse(language(language).getString("building.effect.name." + id, "").isBlank(), language + ": " + id);
            }
        }
    }

    @Test
    void millFitsOnTheSitePage() throws Exception {
        RheaTemplate template = RheaTemplate.read(getClass().getResourceAsStream("/rhea/templates/site.json"));
        assertTrue(template.actions().contains("site:effects"));
        RheaTemplate.Slot slot = template.slot("effects");
        assertEquals(2, slot.height() / slot.lineAdvance());
        RheaText text = new RheaText(getClass().getResourceAsStream("/rhea/templates/fonts/" + slot.fontFile()), (float) slot.fontSize(), slot.fontOversample());
        for (String language : List.of("english", "german")) {
            for (String line : describe(MILL, language)) {
                assertEquals(1, text.wrap(Component.text(line), slot.width()).size(), line);
            }
        }
        assertTrue(RheaTemplate.read(getClass().getResourceAsStream("/rhea/templates/site.json")).actions().contains("site:effects"));
    }

    private static List<String> describe(String yaml, String language) throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(yaml);
        List<BuildingEffectData> effects = new ArrayList<>();
        var section = config.getConfigurationSection("effects");
        for (String key : section.getKeys(false)) {
            effects.add(new BuildingEffectData(section.getConfigurationSection(key), key));
        }
        return BuildingEffectText.describe(effects).stream().map(line -> plain(line, language(language))).toList();
    }

    private static YamlConfiguration language(String name) {
        return YamlConfiguration.loadConfiguration(new File("src/main/resources/languages/" + name + ".yml"));
    }

    private static String plain(Component component, YamlConfiguration language) {
        StringBuilder result = new StringBuilder();
        if (component instanceof TranslatableComponent translatable) {
            String text = language.getString(translatable.key().substring("factions.".length()));
            assertNotNull(text, translatable.key());
            for (int i = 0; i < translatable.arguments().size(); i++) {
                text = text.replace("<arg:" + i + ">", plain(translatable.arguments().get(i).asComponent(), language));
            }
            result.append(text.replaceAll("<[^>]+>", ""));
        } else if (component instanceof TextComponent text) {
            result.append(text.content());
        }
        component.children().forEach(child -> result.append(plain(child, language)));
        return result.toString();
    }
}

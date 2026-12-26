package de.erethon.factions.web;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebTextsTest {

    private static YamlConfiguration skill(String... lines) {
        YamlConfiguration data = new YamlConfiguration();
        data.set("cooldown", 25);
        data.set("coefficients.players.damage.minecraft:advantage_magical", 0.9);
        data.set("name.de", "Bastion");
        data.set("description.de", List.of(lines));
        data.set("availablePlaceholders.0", "cooldown");
        data.set("availablePlaceholders.1", "coefficients.players.damage.minecraft:advantage_magical");
        data.set("availablePlaceholders.2", "tooltip.heal");
        return data;
    }

    @Test
    void splitsTooltipIntoTextAndFacts() {
        WebTexts.Description description = WebTexts.description(skill(
                "<!i><#757575>Wächter | Ultimative Fähigkeit", " ",
                "<!i><#C8C8BF>Errichte ein Heiligtum, das Verbündete", "<!i><#C8C8BF>heilt.", " ",
                "<!i><#C8C8BF>⌚ Abklingzeit: <arg:0> s", "<!i><#C8C8BF>Spieler <arg:1>"), "de");
        assertEquals("Errichte ein Heiligtum, das Verbündete heilt.", description.text());
        assertEquals(List.of("⌚ Abklingzeit: 25 s"), description.facts());
    }

    @Test
    void showsTheRangeOfValuesThatDependOnThePlayer() {
        WebTexts.Description description = WebTexts.description(skill("Kopf", " ", "Text.", " ",
                "Heilung: <arg:2> (25–50 <#2ECC71>✚); max. 40% deiner", "LP",
                "Tempo: <arg:2> s (5–8 ✨)", "Rückentreffer: <arg:2>× (1,6–2,2× ✨)", "Schutz: <arg:2> ⚔ / <arg:2>", "✨ (1,5–8); 1 s"), "de");
        assertEquals(List.of("Heilung: 25–50 ✚; max. 40% deiner LP", "Tempo: 5–8 s ✨", "Rückentreffer: 1,6–2,2× ✨", "Schutz: 1,5–8 ✨; 1 s"),
                description.facts());
    }

    @Test
    void leavesOutValuesThatNeedAPlayer() {
        WebTexts.Description description = WebTexts.description(skill("Kopf", " ", "Dauert 1.5 s.", " ",
                "Schaden: Kreaturen <arg:1> / Spieler <arg:1>", "Skalierung: ⚔ ×1.25",
                "Bonus: <arg:2>; Radius: 3.5 Blöcke", "Beim Wirken: <arg:2> Leben (8–32 ✚; max. 20% LP)", "Klingenspuren: 1; 15", "Boss-Kontrolle"), "de");
        assertEquals("Dauert 1,5 s.", description.text());
        assertEquals(List.of("Schaden: ⚔ ×1,25", "Radius: 3,5 Blöcke", "Beim Wirken: Leben (8–32 ✚; max. 20% LP)", "Klingenspuren: 1; 15 Boss-Kontrolle"), description.facts());
    }

    @Test
    void calculatesValuesThatSkillsAddThemselves() {
        YamlConfiguration skill = skill("Kopf", " ", "Hält <arg:3> s, ×<arg:4> Schaden, <arg:5>%.", " ", "Bonus: <arg:4> <#2ECC71>(1–8 ✨)");
        skill.set("availablePlaceholders.3", "sealSeconds");
        skill.set("sealTicks", 50);
        skill.set("availablePlaceholders.4", "bonus");
        skill.set("bonusMin", 1.5);
        skill.set("bonusMax", 2.0);
        skill.set("availablePlaceholders.5", "storedPercent");
        skill.set("storedShare", 0.4);
        assertEquals(new WebTexts.Description("Hält 2,5 s, ×1,5–2 Schaden, 40%.", List.of("Bonus: 1–8 ✨")), WebTexts.description(skill, "de"));
    }

    @Test
    void worksWithoutDescription() {
        YamlConfiguration data = new YamlConfiguration();
        assertEquals(new WebTexts.Description("", List.of()), WebTexts.description(data, "de"));
        assertEquals("Id", WebTexts.name(data, "de", "Id"));
        assertEquals("Bastion", WebTexts.name(skill(), "de", "Id"));
    }

    @Test
    void keepsColorsOfNestedParts() {
        var line = WebTexts.line(Component.text("+5 ", NamedTextColor.GREEN).append(Component.text("Kraft")).append(Component.text("!", NamedTextColor.RED)), Locale.GERMANY);
        assertEquals(3, line.size());
        assertEquals(NamedTextColor.GREEN.asHexString(), line.get(1).getAsJsonObject().get("color").getAsString());
        assertEquals(NamedTextColor.RED.asHexString(), line.get(2).getAsJsonObject().get("color").getAsString());
    }

    @Test
    void readsQueries() {
        assertTrue(RegionHttpServer.parseQuery(null).isEmpty());
        assertEquals("a b&c", RegionHttpServer.parseQuery("x&q=a%20b%26c").get("q"));
    }
}

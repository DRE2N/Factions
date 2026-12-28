package de.erethon.factions.web;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.configuration.InvalidConfigurationException;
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
    void readsTheShortTextsOfSkills() throws InvalidConfigurationException {
        YamlConfiguration skill = new YamlConfiguration();
        skill.loadFromString("""
                cooldown: 8
                energyBuildUpFromUse: 10
                range: 4.5
                stunTicks: 16
                leaps: 3
                rearMultiplier: 1.35
                bleedMin: 3.0
                bleedMax: 5.5
                sealTicks: 50
                coefficients:
                  players: {damage: {minecraft:advantage_physical: 1.3}, burn: {minecraft:advantage_physical: 2}, blast: {minecraft:advantage_magical: 2}}
                  entities: {damage: {minecraft:advantage_physical: 2.0}, burn: {minecraft:advantage_physical: 2}, blast: {minecraft:advantage_magical: 2}}
                tooltip:
                  reach: range
                  text:
                    de:
                    - Verursache {damage} Schaden und _blute_ {bleed} s. Heile dich um {heal}.
                    - "**Reaktivieren:** Bis zu {leaps}-mal {rearMultiplier:more} mehr, eine Kuppel absorbiert bis zu {absorb} Schaden, nach {sealSeconds} s."
                    - Verursache {blast} Schaden und lass das Ziel {burn} s lang brennen. Absorbiert jeden Treffer, bis zu {absorb} Schaden.
                    en:
                    - Deal {damage} damage and heal yourself for {heal}. Burn for {burn} s and strike for {damage} damage, {rearMultiplier:more} more from behind.
                  details:
                  - scaling: damage
                  - {scaling: blast, label: {de: Explosion, en: Blast}}
                  - {label: {de: Stun, en: Stun}, value: '{stunTicks:seconds} s'}
                  - {label: {de: Bonus, en: Bonus}, value: {de: '{rearMultiplier:bonus}', en: '{rearMultiplier:bonus}'}}
                  - {label: {de: Heilung, en: Heal}, value: '{heal} Leben'}
                """);
        assertEquals(new WebTexts.Description("Verursache Schaden und blute 3–5,5 s. Heile dich.\n"
                        + "Reaktivieren: Bis zu 3-mal 35 % mehr, eine Kuppel absorbiert Schaden, nach 2,5 s.\n"
                        + "Verursache 200 % ✨ Schaden und lass das Ziel brennen. Absorbiert jeden Treffer.",
                        List.of("Abklingzeit: 8 s", "Energie erhalten: 10", "Reichweite: 4,5 Blöcke", "Schaden: ⚔ ×2 Kreaturen / ×1,3 Spieler",
                                "Explosion: ✨ ×2", "Stun: 0,8 s", "Bonus: +35 %")),
                WebTexts.description(skill, "de"));
        assertEquals("Deal damage and heal yourself. Burn and strike, 35% more from behind.", WebTexts.description(skill, "en").text());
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

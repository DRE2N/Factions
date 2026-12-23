package de.erethon.factions.faction;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FactionTitlesTest {

    private YamlConfiguration defaultFile() {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(getClass().getClassLoader().getResourceAsStream("defaults/titles.yml")), StandardCharsets.UTF_8));
    }

    @Test
    void everyAllianceHasItsOwnTitles() {
        YamlConfiguration file = defaultFile();
        assertEquals(List.of(), FactionTitles.validate(file));
        FactionTitles titles = FactionTitles.load(file);
        assertEquals("Komtur", titles.leader("0", "village", Locale.GERMANY));
        assertEquals("Exarchate", titles.faction("1", "metropolis", Locale.US));
        assertEquals("Grafschaft", titles.faction("2", "town", Locale.GERMANY));
        assertEquals("Vogt", titles.officer("2", Locale.GERMAN));
    }

    @Test
    void unknownAlliancesAndGapsUseTheDefault() {
        YamlConfiguration file = defaultFile();
        file.set("alliances.2.member", null);
        FactionTitles titles = FactionTitles.load(file);
        assertEquals("Mitglied", titles.member("2", Locale.GERMANY));
        assertEquals("Leader", titles.leader("7", "city", Locale.US));
        assertEquals("Officer", FactionTitles.defaults().officer("0", Locale.US));
        assertEquals(2, FactionTitles.validate(file).size());
    }
}

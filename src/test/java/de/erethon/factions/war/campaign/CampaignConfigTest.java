package de.erethon.factions.war.campaign;

import de.erethon.factions.economy.resource.Resource;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CampaignConfigTest {

    static YamlConfiguration defaultFile() {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(CampaignConfigTest.class.getClassLoader().getResourceAsStream("defaults/campaign.yml")),
                StandardCharsets.UTF_8));
    }

    @Test
    void defaultFileIsValidAndLoads() {
        YamlConfiguration file = defaultFile();
        assertEquals(List.of(), CampaignConfig.validate(file));
        CampaignConfig config = CampaignConfig.load(file);
        assertEquals(4, config.getNodes().size());
        assertEquals(8, config.getNode("iron_mine").production().get(Resource.IRON));
        assertEquals(Map.of("weapons", 400, "armor", 300, "siege_equipment", 100, "supplies", 600), config.getGoals());
        assertEquals(3, config.getTiers().size());
        assertEquals("Armed", config.getTiers().get(1).name());
        assertEquals(500, config.getDailyTownCap());
        assertEquals(1.25, config.getLeaderFactor());
        assertEquals(30, config.getPoints(TrackEvent.RAID));
        assertEquals("Veteran", config.getTitle(WarTrack.FRONT, 700));
        assertNull(config.getTitle(WarTrack.FRONT, 99));
        assertEquals(500, config.getNextTitlePoints(WarTrack.FRONT, 100));
        assertEquals(-1, config.getNextTitlePoints(WarTrack.FRONT, 5000));
        assertTrue(config.isChronicleEnabled());
        assertEquals(DayOfWeek.SUNDAY, config.getChronicleDay());
        assertEquals(20, config.getChronicleHour());
    }

    @Test
    void palettesOnlyLockWhenANodeListsThem() {
        YamlConfiguration file = defaultFile();
        file.set("nodes.quarry.palettes", List.of("stone"));
        CampaignConfig config = CampaignConfig.load(file);
        assertTrue(config.isRegionalPalette("stone"));
        assertFalse(config.isRegionalPalette("glass"));
    }

    @Test
    void rejectsBrokenValues() {
        YamlConfiguration file = defaultFile();
        file.set("nodes.Bad Id.production.unobtainium", 5);
        file.set("effort.goals.dragons", 10);
        file.set("effort.tiers", List.of(Map.of("name", "A", "factor", 2.0), Map.of("name", "B", "factor", 1.0, "upgradeDiscount", 2.0)));
        file.set("tracks.points.kill", -1);
        file.set("tracks.points.dance", 4);
        file.set("tracks.titles.front.lots", "Hero");
        file.set("chronicle.day", "FUNDAY");
        file.set("chronicle.discordChannelId", "general");
        List<String> errors = CampaignConfig.validate(file);
        assertTrue(errors.stream().anyMatch(e -> e.contains("lower case")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.contains("unobtainium")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.contains("dragons")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.contains("larger than the tier before")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.contains("upgradeDiscount")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.contains("tracks.points.kill")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.contains("dance")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.contains("lots")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.contains("chronicle.day")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.contains("discordChannelId")), errors.toString());

        CampaignConfig lenient = CampaignConfig.load(file);
        assertEquals(1, lenient.getTiers().size());
        assertFalse(lenient.getGoals().containsKey("dragons"));
    }

    @Test
    void emptyFileFallsBackToDefaults() {
        CampaignConfig config = CampaignConfig.defaults();
        assertTrue(config.getNodes().isEmpty());
        assertEquals(500, config.getDailyTownCap());
        assertEquals(TrackEvent.KILL.defaultPoints(), config.getPoints(TrackEvent.KILL));
        assertFalse(CampaignConfig.validate(new YamlConfiguration()).isEmpty());
    }
}

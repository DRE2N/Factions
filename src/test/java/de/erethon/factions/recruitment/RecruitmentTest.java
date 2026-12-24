package de.erethon.factions.recruitment;

import de.erethon.factions.recruitment.BoardPlaces.Board;
import de.erethon.factions.recruitment.Recruitment.Request;
import org.bukkit.Location;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecruitmentTest {

    private static final UUID ANNA = UUID.nameUUIDFromBytes("anna".getBytes());
    private static final UUID BEN = UUID.nameUUIDFromBytes("ben".getBytes());

    @Test
    void survivesSaving() throws Exception {
        Recruitment saved = new Recruitment();
        saved.post("Wir bauen: \"Burgen\"\nund Brücken");
        saved.add(new Request(ANNA, "Anna", "Hallo", 1000));
        saved.decline(BEN, 2000);
        YamlConfiguration config = new YamlConfiguration();
        config.set("recruitment", saved.serialize());
        YamlConfiguration read = new YamlConfiguration();
        read.loadFromString(config.saveToString());
        Recruitment loaded = new Recruitment();
        loaded.load(read.getConfigurationSection("recruitment"));
        assertTrue(loaded.isPosted());
        assertEquals(saved.getPoster(), loaded.getPoster());
        assertEquals(List.of(new Request(ANNA, "Anna", "Hallo", 1000)), loaded.requests(1500, 1000));
        assertEquals(700, loaded.declinedFor(BEN, 2300, 1000));
    }

    @Test
    void answeredRequestsStayGoneAfterSaving() throws Exception {
        Recruitment recruitment = new Recruitment();
        recruitment.add(new Request(ANNA, "Anna", "", 0));
        YamlConfiguration config = new YamlConfiguration();
        config.set("recruitment", recruitment.serialize());
        recruitment.remove(ANNA);
        config.set("recruitment", recruitment.serialize());
        YamlConfiguration read = new YamlConfiguration();
        read.loadFromString(config.saveToString());
        Recruitment loaded = new Recruitment();
        loaded.load(read.getConfigurationSection("recruitment"));
        assertEquals(List.of(), loaded.requests(1, 100));
    }

    @Test
    void requestsAndRefusalsRunOut() {
        Recruitment recruitment = new Recruitment();
        recruitment.add(new Request(ANNA, "Anna", "", 0));
        assertTrue(recruitment.hasRequest(ANNA, 99, 100));
        assertFalse(recruitment.hasRequest(ANNA, 100, 100));
        recruitment.decline(ANNA, 100);
        assertEquals(50, recruitment.declinedFor(ANNA, 150, 100));
        assertEquals(0, recruitment.declinedFor(ANNA, 200, 100));
    }

    @Test
    void takingAPosterDownKeepsItsText() {
        Recruitment recruitment = new Recruitment();
        recruitment.setPosted(true);
        assertFalse(recruitment.isPosted());
        recruitment.post("Text");
        recruitment.setPosted(false);
        assertFalse(recruitment.isPosted());
        assertEquals("Text", recruitment.getPoster());
    }

    @Test
    void everyPosterGetsATurn() {
        assertEquals(0, RecruitmentService.turn(0, 3, 4, 0));
        assertEquals(3, RecruitmentService.turn(0, 3, 4, 20_000));
        assertEquals(-1, RecruitmentService.turn(1, 3, 4, 20_000));
        assertEquals(0, RecruitmentService.turn(0, 3, 4, 40_000));
        assertEquals(-1, RecruitmentService.turn(0, 3, 0, 20_000));
        assertEquals(2, RecruitmentService.turn(2, 3, 3, 20_000));
    }

    @Test
    void longTextsAreCutBetweenWords() {
        assertEquals("Kurz und gut", RecruitmentService.snippet("  Kurz\nund   gut "));
        String cut = RecruitmentService.snippet("Wort ".repeat(40));
        assertTrue(cut.endsWith("Wort...") && cut.length() <= 63, cut);
        assertEquals(63, RecruitmentService.snippet("x".repeat(100)).length());
    }

    @Test
    void postersHangSideBySideOnTheWall() {
        Board south = new Board("a", "w", 10, 64, 20, BlockFace.SOUTH, 3, 2);
        assertPlace(south.poster(null, 0), 9.5, 66, 21, 0); // Looking north, the first one is top left, to the west.
        assertPlace(south.poster(null, 5), 11.5, 64, 21, 0);
        Board east = new Board("b", "w", 10, 64, 20, BlockFace.EAST, 3, 1);
        assertPlace(east.poster(null, 0), 11, 64, 21.5, -90);
        assertPlace(new Board("c", "w", 10, 64, 20, BlockFace.WEST, 1, 1).poster(null, 0), 10, 64, 20.5, 90);
    }

    private static void assertPlace(Location location, double x, double y, double z, float yaw) {
        assertEquals(List.of(x, y, z, yaw), List.of(location.getX(), location.getY(), location.getZ(), location.getYaw()));
    }
}

package de.erethon.factions.building;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class BuildSitePanelTest {

    private static final double TILE_ADVANCE = 17;
    private static final double ORNAMENT_ADVANCE = 57;
    private static final double PADDING = 10;

    @Test
    void spacesAddUpToTheRequestedAdvance() throws IOException {
        Map<Character, Double> spaces = spaceAdvances();
        for (double advance : new double[]{-417.25, -160, -1, -0.25, 0, 0.5, 3.75, 22, 255.5}) {
            double sum = BuildSitePanel.space(advance).chars().mapToDouble(c -> spaces.get((char) c)).sum();
            assertEquals(advance, sum, 1e-9, "space(" + advance + ")");
        }
    }

    @Test
    void everyLineKeepsTheTilesOfThePanelInPlace() throws IOException {
        Map<Character, Double> spaces = spaceAdvances();
        BuildSitePanel.Content content = new BuildSitePanel.Content(
                Component.translatable("factions.building.buildings.saw_mill.name", BuildSitePanel.label("saw_mill")),
                Component.text("Im Bau"), BuildSitePanel.COPPER, Component.text("45 %"),
                List.of(new BuildSitePanel.Meter(.45, BuildSitePanel.COPPER),
                        new BuildSitePanel.Requirement(Component.text("Stone"), 5, 5),
                        new BuildSitePanel.Requirement(Component.text("Oak Planks"), 12, 40),
                        new BuildSitePanel.Note(BuildSitePanel.Icon.BULLET, BuildSitePanel.MUTED, Component.text("Efficiency: 80%"))),
                Component.text("Right-click: details"));
        BuildSitePanel.Rendered rendered = BuildSitePanel.render(content);
        assertEquals(0, rendered.width() % 16);
        assertTrue(rendered.width() >= 128 && rendered.width() <= 256, "width " + rendered.width());

        List<String> tiles = lines(rendered.panel());
        List<String> lines = lines(rendered.text());
        // Ornament, title, status, four rows and the hint, in both displays.
        assertEquals(8, lines.size());
        assertEquals(8, tiles.size());
        assertEquals(10 * 8 + 4, rendered.height());

        // Every line of the back display is one row of tiles, as wide as the panel.
        for (String line : tiles) {
            assertEquals(rendered.width(), advance(line, spaces), 1e-9);
        }
        // The front display starts with a line as wide as the panel, so both displays are equally wide.
        assertEquals(rendered.width(), advance(lines.getFirst(), spaces), 1e-9);
        for (String line : lines.subList(1, lines.size())) {
            String padding = BuildSitePanel.space(PADDING);
            assertTrue(line.startsWith(padding));
            assertEquals(PADDING, advance(padding, spaces), 1e-9);
        }
        // Glyphs in one display lie in one plane, so nothing may be drawn over a tile there.
        for (String line : lines) {
            assertTrue(line.chars().noneMatch(c -> c >= '\uE000' && c <= '\uE09F'), "tile in the text display");
        }
    }

    @Test
    void longNamesWidenThePanel() {
        BuildSitePanel.Rendered narrow = BuildSitePanel.render(content("Hut"));
        BuildSitePanel.Rendered wide = BuildSitePanel.render(content("A remarkably long building name for a test"));
        assertTrue(wide.width() > narrow.width());
        assertTrue(wide.width() <= 256);
    }

    @Test
    void labelsReadableIds() {
        assertEquals("Saw Mill", BuildSitePanel.label("saw_mill"));
        assertEquals("Wall", BuildSitePanel.label("WALL"));
        assertEquals("Test", BuildSitePanel.label("Test"));
    }

    @Test
    void thePanelStandsAboveEyeLevelNextToChests() {
        // The site is half a block above the floor and players look from 1.62 blocks.
        assertTrue(0.5 + BuildSite.hologramLift(true) > 1.62);
        assertEquals(0, BuildSite.hologramLift(false));
    }

    private static BuildSitePanel.Content content(String title) {
        return new BuildSitePanel.Content(Component.text(title), Component.text("Aktiv"), BuildSitePanel.SAGE, null,
                List.of(), Component.text("Hint"));
    }

    private static double advance(String glyphs, Map<Character, Double> spaces) {
        double advance = 0;
        for (char glyph : glyphs.toCharArray()) {
            if (spaces.containsKey(glyph)) {
                advance += spaces.get(glyph);
            } else if (glyph == '') {
                advance += ORNAMENT_ADVANCE;
            } else if (glyph >= '' && glyph <= '') {
                advance += TILE_ADVANCE;
            } else {
                throw new AssertionError("Unexpected glyph " + Integer.toHexString(glyph));
            }
        }
        return advance;
    }

    /** The plain text of every display line, in order. */
    private static List<String> lines(Component text) {
        StringBuilder flat = new StringBuilder();
        flatten(text, flat);
        return new ArrayList<>(List.of(flat.toString().split("\n")));
    }

    private static void flatten(Component component, StringBuilder out) {
        if (component instanceof TextComponent text) {
            out.append(text.content());
        }
        for (Component child : component.children()) {
            flatten(child, out);
        }
    }

    private static Map<Character, Double> spaceAdvances() throws IOException {
        JsonObject font = JsonParser.parseString(Files.readString(
                Path.of("src/main/pack/assets/factions/font/building_panel.json"))).getAsJsonObject();
        Map<Character, Double> advances = new HashMap<>();
        for (var provider : font.getAsJsonArray("providers")) {
            JsonObject object = provider.getAsJsonObject();
            if (object.get("type").getAsString().equals("space")) {
                for (var entry : object.getAsJsonObject("advances").entrySet()) {
                    advances.put(entry.getKey().charAt(0), entry.getValue().getAsDouble());
                }
            }
        }
        return advances;
    }
}

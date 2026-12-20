package de.erethon.factions.building;

import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.util.FLogger;
import de.erethon.rhea.RheaText;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.minecraft.locale.Language;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The painted panel that floats above a build site for players with the Erethon resource pack.
 * <p>
 * A text display only draws text, so the panel is a font: an ink sheet in the style of the Rhea
 * menus, cut into tiles of 16 x 10 pixels (see {@code Rhea/theme/panel_glyphs.py}).
 * <p>
 * The tiles and the text are two displays at the same place. Glyphs of one display all lie in the
 * same plane, and where two of them overlap the depth test cannot tell which is in front: the client
 * draws parts of either, along the triangles of the glyph quads. So the panel display holds only
 * the tiles, which never overlap, and the text display sits {@link #TEXT_LIFT} in front of it.
 * Both align their lines to the left and start with a line exactly as wide as the panel, so both
 * are as wide as the panel and their lines stay on top of each other.
 * <p>
 * The text is translated for each player when the display is sent. The panel width is chosen from
 * the English and German texts, measured with the same font as the resource pack.
 */
public final class BuildSitePanel {

    public static final Key FONT = Key.key("factions", "building_panel");
    public static final Key TITLE_FONT = Key.key("factions", "building_panel_title");
    public static final Key SMALL_FONT = Key.key("factions", "building_panel_small");

    public static final TextColor TEXT = TextColor.color(0xF1ECE2);
    public static final TextColor MUTED = TextColor.color(0x9CA7A9);
    public static final TextColor COPPER = TextColor.color(0xF0C878);
    public static final TextColor SEA = TextColor.color(0x86C4C4);
    public static final TextColor SAGE = TextColor.color(0x9CC79A);
    public static final TextColor CORAL = TextColor.color(0xE0705E);
    private static final TextColor RULE = TextColor.color(0xB9A37A);
    private static final TextColor TRACK = TextColor.color(0x3A4549);

    /** Display scale. One text pixel is 1/40 block at scale 1. */
    public static final float SCALE = 0.7f;
    /** How far the text display sits in front of the panel display, in blocks. */
    public static final float TEXT_LIFT = 0.015f;
    /** Pixels between two lines of a text display. */
    public static final int LINE_HEIGHT = 10;

    private static final int TILE = 16;
    private static final int COLUMNS = 16;
    private static final int MIN_COLUMNS = 8;
    private static final int BODY_ROWS = 8;
    private static final int PADDING = 10;
    private static final int BOTTOM_OVERHANG = 4;
    // Bitmap glyphs advance one pixel more than they are wide.
    private static final int ICON_ADVANCE = 9;
    private static final int METER_ADVANCE = 4;
    private static final int ORNAMENT_WIDTH = 56;
    private static final int ICON_GAP = 3;
    private static final int COUNT_GAP = 5;

    private static final char TOP = '';
    private static final char BODY = '';
    private static final char BOTTOM = '';
    private static final char METER_CELL = '';
    private static final char ORNAMENT = '';
    private static final char[] NEGATIVE_SPACES = {'', '', '', '', '', '', '', '', '', '', ''};
    private static final double[] NEGATIVE_ADVANCES = {256, 128, 64, 32, 16, 8, 4, 2, 1, .5, .25};
    private static final char[] POSITIVE_SPACES = {'', '', '', '', '', '', '', '', '', ''};
    private static final double[] POSITIVE_ADVANCES = {128, 64, 32, 16, 8, 4, 2, 1, .5, .25};
    private static final String STEP_BACK = String.valueOf(NEGATIVE_SPACES[8]);

    private static final Locale[] MEASURED_LOCALES = {Locale.US, Locale.GERMANY};
    // German block names are often longer than the English ones the server knows.
    private static final double CLIENT_TRANSLATION_ALLOWANCE = 1.25;
    private static final Component SEPARATOR = Component.text("  ·  ", MUTED);

    private static Fonts fonts;

    private BuildSitePanel() {
    }

    public enum Icon {
        CHECK(''), CROSS(''), BULLET('');

        private final char glyph;

        Icon(char glyph) {
            this.glyph = glyph;
        }
    }

    /** A line below the heading. */
    public sealed interface Row permits Requirement, Note, Meter {
    }

    /** Blocks the site needs: a check or cross, the count and the block name. */
    public record Requirement(@NotNull Component name, int placed, int required) implements Row {
        public boolean done() {
            return placed >= required;
        }
    }

    /** An icon and a line of text. Colours inside the text win over {@code colour}. */
    public record Note(@NotNull Icon icon, @NotNull TextColor colour, @NotNull Component text) implements Row {
    }

    /** A segmented bar across the panel. */
    public record Meter(double fraction, @NotNull TextColor colour) implements Row {
    }

    /**
     * Everything the panel shows.
     *
     * @param title  building name
     * @param status state of the site, coloured with {@code statusColour}
     * @param detail optional text after the status, for example the progress
     * @param rows   lines below the heading
     * @param hint   quiet line at the bottom
     */
    public record Content(@NotNull Component title, @NotNull Component status, @NotNull TextColor statusColour,
                          @Nullable Component detail, @NotNull List<Row> rows, @NotNull Component hint) {
    }

    /**
     * @param panel  text of the back display: the tiles of the panel
     * @param text   text of the front display: everything drawn on the panel
     * @param width  panel width in text pixels
     * @param height panel height in text pixels, measured down from the top of the first line
     */
    public record Rendered(@NotNull Component panel, @NotNull Component text, int width, int height) {
    }

    public static @NotNull Rendered render(@NotNull Content content) {
        Fonts fonts = fonts();
        double countColumn = 0;
        for (Row row : content.rows()) {
            if (row instanceof Requirement requirement) {
                countColumn = Math.max(countColumn, width(count(requirement), fonts.body));
            }
        }
        double widest = Math.max(measure(content.title(), fonts.title),
                measure(content.status(), fonts.body)
                        + (content.detail() == null ? 0 : measure(SEPARATOR, fonts.body) + measure(content.detail(), fonts.body)));
        widest = Math.max(widest, measure(content.hint(), fonts.small));
        for (Row row : content.rows()) {
            double width = switch (row) {
                case Requirement requirement -> ICON_ADVANCE + ICON_GAP + countColumn + COUNT_GAP + measure(requirement.name(), fonts.body);
                case Note note -> ICON_ADVANCE + ICON_GAP + measure(note.text(), fonts.body);
                case Meter ignored -> 0;
            };
            widest = Math.max(widest, width);
        }
        int columns = Math.clamp((int) Math.ceil((widest + 2 * PADDING) / TILE), MIN_COLUMNS, COLUMNS);
        int width = columns * TILE;

        List<Component> panel = new ArrayList<>();
        List<Component> lines = new ArrayList<>();
        // The first line of each display is exactly as wide as the panel, which fixes the width of the display.
        panel.add(tiles(TOP, columns));
        lines.add(glyphs(space((width - ORNAMENT_WIDTH) / 2.0))
                .append(Component.text(ORNAMENT, RULE).font(FONT))
                .append(glyphs(space((width - ORNAMENT_WIDTH) / 2.0 - 1))));
        int body = 0;
        panel.add(tiles(body(body++), columns));
        lines.add(line(Component.empty().font(TITLE_FONT).color(NamedTextColor.WHITE).append(content.title())));
        Component status = Component.empty().font(FONT).color(content.statusColour()).append(content.status());
        if (content.detail() != null) {
            status = status.append(SEPARATOR).append(Component.empty().color(TEXT).append(content.detail()));
        }
        panel.add(tiles(body(body++), columns));
        lines.add(line(status));
        for (Row row : content.rows()) {
            Component text = switch (row) {
                case Requirement requirement -> requirement(requirement, countColumn, fonts);
                case Note note -> Component.empty().font(FONT)
                        .append(Component.text(note.icon().glyph, note.colour()))
                        .append(Component.text(space(ICON_GAP)))
                        .append(Component.empty().color(note.colour()).append(note.text()));
                case Meter meter -> meter(meter, width);
            };
            panel.add(tiles(body(body++), columns));
            lines.add(line(text));
        }
        panel.add(tiles(BOTTOM, columns));
        lines.add(line(Component.empty().font(SMALL_FONT).color(MUTED).append(content.hint())));
        return new Rendered(join(panel), join(lines), width, lines.size() * LINE_HEIGHT + BOTTOM_OVERHANG);
    }

    private static Component join(List<Component> lines) {
        Component text = Component.empty().shadowColor(ShadowColor.none());
        for (int i = 0; i < lines.size(); i++) {
            text = text.append(i == 0 ? lines.get(i) : Component.newline().append(lines.get(i)));
        }
        return text;
    }

    private static char body(int index) {
        return (char) (BODY + COLUMNS * (index % BODY_ROWS));
    }

    private static Component line(Component text) {
        return glyphs(space(PADDING)).append(text);
    }

    /** One row of tiles, as wide as the panel: the left edge, the ink between and the right edge. */
    private static Component tiles(char row, int columns) {
        StringBuilder tiles = new StringBuilder();
        for (int column = 0; column < columns; column++) {
            int source = column == columns - 1 ? COLUMNS - 1 : column;
            tiles.append((char) (row + source)).append(STEP_BACK);
        }
        return glyphs(tiles.toString());
    }

    private static Component glyphs(String value) {
        return Component.text(value, NamedTextColor.WHITE).font(FONT);
    }

    private static Component requirement(Requirement requirement, double countColumn, Fonts fonts) {
        String count = count(requirement);
        Icon icon = requirement.done() ? Icon.CHECK : Icon.CROSS;
        return Component.empty().font(FONT)
                .append(Component.text(icon.glyph, requirement.done() ? SAGE : CORAL))
                .append(Component.text(space(ICON_GAP + countColumn - width(count, fonts.body))))
                .append(Component.text(requirement.placed(), requirement.done() ? SAGE : TEXT))
                .append(Component.text("/" + requirement.required(), MUTED))
                .append(Component.text(space(COUNT_GAP)))
                .append(Component.empty().color(TEXT).append(requirement.name()));
    }

    private static String count(Requirement requirement) {
        return requirement.placed() + "/" + requirement.required();
    }

    private static Component meter(Meter meter, int width) {
        int cells = (width - 2 * PADDING) / METER_ADVANCE;
        int filled = (int) Math.round(Math.clamp(meter.fraction(), 0, 1) * cells);
        return Component.empty().font(FONT)
                .append(Component.text(String.valueOf(METER_CELL).repeat(filled), meter.colour()))
                .append(Component.text(String.valueOf(METER_CELL).repeat(cells - filled), TRACK));
    }

    /** A readable name for an ID without a translation: {@code saw_mill} becomes {@code Saw Mill}. */
    public static @NotNull String label(@NotNull String id) {
        StringBuilder label = new StringBuilder();
        for (String part : id.split("[_\\-\\s]+")) {
            if (part.isEmpty()) {
                continue;
            }
            if (!label.isEmpty()) {
                label.append(' ');
            }
            label.append(part.substring(0, 1).toUpperCase(Locale.ROOT)).append(part.substring(1).toLowerCase(Locale.ROOT));
        }
        return label.isEmpty() ? id : label.toString();
    }

    /** Space glyphs that add up to the given advance, rounded to a quarter pixel. */
    static String space(double advance) {
        double rest = Math.round(Math.abs(advance) * 4) / 4.0;
        boolean negative = advance < 0;
        double[] advances = negative ? NEGATIVE_ADVANCES : POSITIVE_ADVANCES;
        char[] glyphs = negative ? NEGATIVE_SPACES : POSITIVE_SPACES;
        StringBuilder spaces = new StringBuilder();
        for (int i = 0; i < advances.length; i++) {
            while (rest >= advances[i]) {
                spaces.append(glyphs[i]);
                rest -= advances[i];
            }
        }
        return spaces.toString();
    }

    /* Measuring */

    // A rough estimate keeps the panel usable if the font is missing from the jar.
    private static double width(String value, @Nullable RheaText font) {
        return font == null ? value.length() * 5.5 : font.width(value, false);
    }

    /** The widest of the English and German texts, in text pixels. */
    private static double measure(Component component, @Nullable RheaText font) {
        double widest = 0;
        for (Locale locale : MEASURED_LOCALES) {
            widest = Math.max(widest, width(FDialogFactory.localize(locale, component), font, false));
        }
        return widest;
    }

    private static double width(Component component, @Nullable RheaText font, boolean bold) {
        TextDecoration.State decoration = component.decoration(TextDecoration.BOLD);
        bold = decoration == TextDecoration.State.NOT_SET ? bold : decoration == TextDecoration.State.TRUE;
        double width = switch (component) {
            case TextComponent text -> width(text.content(), font) + (bold ? text.content().length() : 0);
            case TranslatableComponent translatable -> clientText(translatable, font, bold);
            default -> 0;
        };
        for (Component child : component.children()) {
            width += width(child, font, bold);
        }
        return width;
    }

    // Keys the server cannot translate are left to the client: vanilla names, or the fallback.
    private static double clientText(TranslatableComponent translatable, @Nullable RheaText font, boolean bold) {
        Language language = Language.getInstance();
        String fallback = translatable.fallback();
        String value = language.has(translatable.key()) ? language.getOrDefault(translatable.key())
                : fallback != null ? fallback : translatable.key();
        double width = width(value, font) + (bold ? value.length() : 0);
        return language.has(translatable.key()) ? width * CLIENT_TRANSLATION_ALLOWANCE : width;
    }

    private static Fonts fonts() {
        if (fonts == null) {
            fonts = new Fonts(font("building-panel/body.ttf", 10), font("building-panel/title.ttf", 12), font("building-panel/body.ttf", 8));
        }
        return fonts;
    }

    private static @Nullable RheaText font(String path, float size) {
        try {
            InputStream resource = BuildSitePanel.class.getClassLoader().getResourceAsStream(path);
            if (resource == null) {
                FLogger.ERROR.log("The building panel font " + path + " is missing from the plugin jar. Panel widths are estimated.");
                return null;
            }
            return new RheaText(resource, size, 4);
        } catch (IllegalArgumentException e) {
            FLogger.ERROR.log("Cannot read the building panel font " + path + ": " + e.getMessage());
            return null;
        }
    }

    private record Fonts(@Nullable RheaText body, @Nullable RheaText title, @Nullable RheaText small) {
    }
}

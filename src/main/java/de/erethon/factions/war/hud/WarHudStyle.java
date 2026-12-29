package de.erethon.factions.war.hud;

import de.erethon.factions.alliance.Alliance;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/** Puts the glyphs of the font factions:war_hud together. The sizes are those of tools/war_hud_art.py. */
public final class WarHudStyle {

    static final Key FONT = Key.key("factions", "war_hud");
    public static final TextColor TEXT = TextColor.color(0xE8E1CF);
    public static final TextColor MUTED = TextColor.color(0x8C9A92);
    public static final TextColor GATE = TextColor.color(0xD8AE6C);
    public static final TextColor REPAIR = TextColor.color(0x9CC79A);
    public static final TextColor BAD = TextColor.color(0xE0705E);

    private static final ShadowColor SHADOW = ShadowColor.shadowColor(0xC00E1117);
    private static final char SPACE = '\uE600', BACK = '\uE610';
    private static final String FRAME = "\uE640\uE641", MARKS = "\uE644\uE645";
    private static final char FILL = '\uE650';
    private static final char CREST = '\uE670';
    private static final int FRAME_WIDTH = 72, FILL_LEFT = 6, FILL_WIDTH = 60, WIDEST_PIECE = 5;
    private static final int GAP = 10;

    private WarHudStyle() {
    }

    /** All bars next to each other, each with its icon in front. */
    static @NotNull Component meters(@NotNull List<SiegeMeter> meters) {
        TextComponent.Builder line = Component.text().font(FONT);
        for (int i = 0; i < meters.size(); i++) {
            SiegeMeter meter = meters.get(i);
            if (i > 0) {
                line.append(space(GAP));
            }
            line.append(Component.text(String.valueOf(meter.icon().glyph()), meter.share() <= 0 && meter.icon() != WarIcon.FLAG ? BAD : TEXT).shadowColor(ShadowColor.none()));
            line.append(space(1));
            line.append(bar(meter.share(), meter.color()));
            line.append(Component.text(" " + meter.percent() + " %", TEXT).shadowColor(SHADOW));
        }
        return line.build();
    }

    private static Component bar(double share, TextColor color) {
        int pixels = share <= 0 ? 0 : Math.clamp((int) Math.round(share * FILL_WIDTH), 1, FILL_WIDTH);
        TextComponent.Builder bar = Component.text().shadowColor(ShadowColor.none());
        tiles(bar, FRAME);
        bar.append(space(FILL_LEFT - FRAME_WIDTH));
        int left = pixels;
        for (int bit = WIDEST_PIECE; bit >= 0; bit--) {
            while (left >= 1 << bit) {
                bar.append(Component.text(String.valueOf((char) (FILL + bit)), color)).append(space(-1));
                left -= 1 << bit;
            }
        }
        bar.append(space(-FILL_LEFT - pixels));
        tiles(bar, MARKS);
        return bar.build();
    }

    private static void tiles(TextComponent.Builder bar, String tiles) {
        for (char tile : tiles.toCharArray()) {
            // The client leaves a pixel after every glyph
            bar.append(Component.text(String.valueOf(tile), NamedTextColor.WHITE)).append(space(-1));
        }
    }

    static @NotNull Component space(int pixels) {
        StringBuilder text = new StringBuilder();
        int left = Math.abs(pixels);
        for (int bit = 8; bit >= 0; bit--) {
            while (left >= 1 << bit) {
                text.append((char) ((pixels < 0 ? BACK : SPACE) + bit));
                left -= 1 << bit;
            }
        }
        return Component.text(text.toString());
    }

    /** A line of text with its icon. Colours in the text stay. */
    static @NotNull Component line(@NotNull WarIcon icon, @NotNull Component text) {
        return Component.text().font(FONT).color(TEXT)
                .append(icon(icon)).append(Component.text(" ")).append(text).build().shadowColor(SHADOW);
    }

    static @NotNull Component icon(@NotNull WarIcon icon) {
        return Component.text(String.valueOf(icon.glyph()), TEXT);
    }

    /** A shield that is painted in the colour of the alliance, for places that only allow a few colours. */
    static @NotNull Component crest(@NotNull Alliance alliance) {
        NamedTextColor nearest = NamedTextColor.nearestTo(alliance.getColor());
        int index = COLORS.indexOf(nearest);
        return Component.text(String.valueOf((char) (CREST + Math.max(0, index))), NamedTextColor.WHITE);
    }

    private static final List<NamedTextColor> COLORS = List.of(NamedTextColor.BLACK, NamedTextColor.DARK_BLUE, NamedTextColor.DARK_GREEN,
            NamedTextColor.DARK_AQUA, NamedTextColor.DARK_RED, NamedTextColor.DARK_PURPLE, NamedTextColor.GOLD, NamedTextColor.GRAY,
            NamedTextColor.DARK_GRAY, NamedTextColor.BLUE, NamedTextColor.GREEN, NamedTextColor.AQUA, NamedTextColor.RED,
            NamedTextColor.LIGHT_PURPLE, NamedTextColor.YELLOW, NamedTextColor.WHITE);
}

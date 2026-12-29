package de.erethon.factions.player;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.Locale;

/**
 * The PvP enter/leave title. With the Erethon pack it is a painted emblem and Alegreya text
 * between two brush flourishes; without the pack the translated plain-text title is used.
 */
public final class RegionTitle {

    // Hecate sets this after the merged resource pack has loaded.
    private static final String PACK_LOADED_MARKER = "erethon_skill_vfx_loaded";
    private static final Key FONT = Key.key("factions", "region_title");
    private static final String BLADES = "";
    private static final String SHIELD = "";
    private static final String FLOURISH_LEFT = "";
    private static final String FLOURISH_RIGHT = "";
    private static final TextColor PVP = TextColor.color(0xE0705E);
    private static final TextColor SAFE = TextColor.color(0x9CC79A);
    private static final TextColor WARNING = TextColor.color(0xE8A15A);
    private static final TextColor TEXT = TextColor.color(0xEDE6D6);
    private static final TextColor RULE = TextColor.color(0xB9A37A);
    private static final ShadowColor SHADOW = ShadowColor.shadowColor(0xC00E1117);
    private static final Title.Times TIMES = Title.Times.times(Duration.ofMillis(250), Duration.ofMillis(1800), Duration.ofMillis(700));

    private static final Title.Times ANNOUNCEMENT = Title.Times.times(Duration.ofMillis(300), Duration.ofMillis(3500), Duration.ofMillis(900));

    private RegionTitle() {
    }

    static void enteredPvP(Player player) {
        show(player, BLADES, PVP, german(player) ? "Kampfgebiet" : "Open to battle",
                german(player) ? "PvP aktiviert" : "PvP enabled", "factions.region.enteredPvP");
    }

    static void enteredSafe(Player player) {
        show(player, SHIELD, SAFE, german(player) ? "Geschützte Lande" : "Sheltered lands",
                german(player) ? "PvP deaktiviert" : "PvP disabled", "factions.region.enteredSafe");
    }

    static void cannotLeave(Player player) {
        show(player, BLADES, WARNING, german(player) ? "Noch im Kampf" : "Still in combat",
                german(player) ? "Du kannst die Region im Kampf nicht verlassen" : "You cannot leave while fighting",
                "factions.region.cannotLeavePvP");
    }

    private static void show(Player player, String emblem, TextColor colour, String heading, String detail, String fallbackKey) {
        if (!player.hasMetadata(PACK_LOADED_MARKER)) {
            player.showTitle(Title.title(Component.empty(), Component.translatable(fallbackKey), Title.DEFAULT_TIMES));
            return;
        }
        // The subtitle line holds both: the heading with its emblem, then the quieter detail.
        Component line = Component.empty().font(FONT).shadowColor(SHADOW)
                .append(Component.text(FLOURISH_LEFT + " ", RULE))
                .append(Component.text(emblem + " ", colour))
                .append(Component.text(heading, TEXT))
                .append(Component.text("  ·  " + detail, colour))
                .append(Component.text(" " + FLOURISH_RIGHT, RULE));
        player.showTitle(Title.title(Component.empty(), line, TIMES));
    }

    /** A big event of the war. The colours of the detail stay if it has some. */
    public static void announce(Player player, boolean battle, TextColor colour, Component heading, Component detail) {
        if (!painted(player)) {
            player.showTitle(Title.title(heading.colorIfAbsent(colour), detail, Title.DEFAULT_TIMES));
            return;
        }
        Component line = Component.empty().font(FONT).shadowColor(SHADOW)
                .append(Component.text(FLOURISH_LEFT + " ", RULE))
                .append(Component.text((battle ? BLADES : SHIELD) + " ", soften(colour)))
                .append(heading.colorIfAbsent(TEXT))
                .append(Component.text("  \u00b7  ", RULE)).append(detail.colorIfAbsent(soften(colour)))
                .append(Component.text(" " + FLOURISH_RIGHT, RULE));
        player.showTitle(Title.title(Component.empty(), line, ANNOUNCEMENT));
    }

    /** Whether the painted variants can be shown to this player. */
    public static boolean painted(Player player) {
        return player.hasMetadata(PACK_LOADED_MARKER);
    }

    /**
     * The region name shown at the top of the screen: the name between two brush flourishes
     * tinted in the owning alliance's colour, with the level range set quietly in front.
     */
    public static Component regionBanner(String name, TextColor allianceColour, String levelRange) {
        TextColor tint = allianceColour == null ? RULE : soften(allianceColour);
        Component banner = Component.empty().font(FONT).shadowColor(SHADOW);
        if (levelRange != null) {
            banner = banner.append(Component.text(levelRange + "  ", RULE));
        }
        return banner
                .append(Component.text(FLOURISH_LEFT + " ", tint))
                .append(Component.text(name, TEXT))
                .append(Component.text(" " + FLOURISH_RIGHT, tint));
    }

    // Blends a saturated chat colour halfway towards the parchment rule colour.
    private static TextColor soften(TextColor colour) {
        return TextColor.color(
                (colour.red() + RULE.red()) / 2,
                (colour.green() + RULE.green()) / 2,
                (colour.blue() + RULE.blue()) / 2);
    }

    private static boolean german(Player player) {
        return player.locale().getLanguage().equals(Locale.GERMAN.getLanguage());
    }
}

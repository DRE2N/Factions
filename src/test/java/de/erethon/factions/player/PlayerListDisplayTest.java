package de.erethon.factions.player;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerListDisplayTest {

    @Test
    void theBarIsAlwaysFull() {
        assertArrayEquals(new int[]{100, 50, 50}, PlayerListDisplay.split(new int[]{2, 1, 1}, 200));
        for (int width : new int[]{1, 199, 234}) assertEquals(width, Arrays.stream(PlayerListDisplay.split(new int[]{35, 20, 28}, width)).sum());
        assertArrayEquals(new int[]{0, 0, 0}, PlayerListDisplay.split(new int[]{0, 0, 0}, 200));
    }

    @Test
    void piecesAddUp() {
        for (int width : new int[]{0, 1, 63, 64, 127, 210}) {
            assertEquals(width, PlayerListDisplay.pieces(width).chars().filter(piece -> piece != '\uE610').map(piece -> 1 << piece - '\uE652').sum());
        }
    }

    @Test
    void onlyASoleLeaderWearsTheCrown() {
        assertTrue(war(1240, 980, true).contains("\uE632"));
        assertFalse(war(980, 980, true).contains("\uE632"));
        assertFalse(war(0, 0, true).contains("\uE632"));
    }

    @Test
    void withoutTheFontsThereAreOnlyPlainLetters() {
        String text = war(1240, 980, false);
        assertTrue(text.contains("Bund  1,240  +35"), text);
        assertTrue(text.chars().noneMatch(letter -> letter >= 0xE600 && letter < 0xE700));
    }

    @Test
    void enemiesInTheRegionAreShown() {
        PlayerListDisplay.Danger danger = new PlayerListDisplay.Danger(Component.text("besetzt"), NamedTextColor.RED, 82, "Orks", "Thokk Schädelspalter", 0);
        String plain = text(PlayerListDisplay.danger(danger, false)), painted = text(PlayerListDisplay.danger(danger, true));
        assertEquals("besetzt 82 %  Orks\nThokk Schädelspalter", plain);
        assertTrue(painted.contains("\uE633") && painted.contains("\uE634"));
        assertFalse(painted.contains("\uE635"));
    }

    private static String text(List<Component> lines) {
        return String.join("\n", lines.stream().map(PlainTextComponentSerializer.plainText()::serialize).toList());
    }

    private static String war(int red, int green, boolean painted) {
        List<PlayerListDisplay.Side> sides = List.of(new PlayerListDisplay.Side("Bund", NamedTextColor.RED, red, 35),
                new PlayerListDisplay.Side("Konföderation", NamedTextColor.GREEN, green, 20));
        return PlainTextComponentSerializer.plainText().serialize(PlayerListDisplay.war(Component.text("Combat"), sides, null, Locale.ENGLISH, painted));
    }
}

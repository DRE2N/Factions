package de.erethon.factions.home;

import de.erethon.factions.player.FPlayer;
import de.erethon.factions.player.RegionTitle;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * The small line below the minimap that shows how long a player is still rested and how much extra experience waits.
 * With the Erethon pack it starts with a painted flame, without it with a word.
 */
public final class RestedIndicator {

    // The flame of the dead lands' warmth display.
    private static final Key FLAME_FONT = Key.key("factions", "warmth");
    private static final Key FONT = Key.key("aergia", "hud");
    private static final String FLAME = "\uE310";
    private static final TextColor TEXT = TextColor.color(0xE8E1CF);
    private static final TextColor MUTED = TextColor.color(0x8C9A92);

    private RestedIndicator() {
    }

    /** @return exactly {@link Component#empty()} if there is nothing to show, so that the line stays free */
    public static @NotNull Component line(@NotNull HomeService service, @NotNull Player player, @NotNull FPlayer fPlayer) {
        long minutes = service.isActive(fPlayer) ? Math.max(1, (fPlayer.getRestedUntil() - System.currentTimeMillis()) / 60_000) : 0;
        long experience = service.boostedExperience(fPlayer);
        if (minutes == 0 && experience == 0) return Component.empty();
        boolean painted = RegionTitle.painted(player);
        Component line = painted
                ? Component.empty().font(FONT).append(Component.text(FLAME, NamedTextColor.WHITE).font(FLAME_FONT))
                : Component.text(player.locale().getLanguage().equals("de") ? "Ausgeruht" : "Rested", NamedTextColor.GOLD);
        if (minutes > 0) line = line.append(Component.text(" " + minutes + " min", TEXT));
        if (experience > 0) line = line.append(Component.text(" +" + experience + " XP", MUTED));
        return line;
    }
}

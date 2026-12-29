package de.erethon.factions.war.hud;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.jetbrains.annotations.NotNull;

/**
 * One bar of a siege.
 *
 * @param name  what it is about, for players without the painted icons
 * @param share from 0 to 1
 */
public record SiegeMeter(@NotNull WarIcon icon, @NotNull Component name, double share, @NotNull TextColor color) {

    public int percent() {
        return (int) Math.ceil(Math.clamp(share, 0, 1) * 100);
    }
}

package de.erethon.factions.war.structure;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.jetbrains.annotations.NotNull;

/** Blocks in the colors of an alliance. */
final class AllianceBlocks {

    private AllianceBlocks() {
    }

    static @NotNull Material concrete(@NotNull TextColor color) {
        return switch (NamedTextColor.nearestTo(color).toString()) {
            case "black" -> Material.BLACK_CONCRETE;
            case "dark_blue", "blue" -> Material.BLUE_CONCRETE;
            case "dark_green" -> Material.GREEN_CONCRETE;
            case "dark_aqua" -> Material.CYAN_CONCRETE;
            case "dark_red", "red" -> Material.RED_CONCRETE;
            case "dark_purple" -> Material.PURPLE_CONCRETE;
            case "gold" -> Material.ORANGE_CONCRETE;
            case "gray" -> Material.LIGHT_GRAY_CONCRETE;
            case "dark_gray" -> Material.GRAY_CONCRETE;
            case "green" -> Material.LIME_CONCRETE;
            case "aqua" -> Material.LIGHT_BLUE_CONCRETE;
            case "light_purple" -> Material.MAGENTA_CONCRETE;
            case "yellow" -> Material.YELLOW_CONCRETE;
            default -> Material.WHITE_CONCRETE;
        };
    }
}

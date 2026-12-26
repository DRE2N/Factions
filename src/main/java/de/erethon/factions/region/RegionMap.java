package de.erethon.factions.region;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.function.BiConsumer;

/** The map that shows the regions to a player. The plugin that draws it registers it as a Bukkit service. */
public interface RegionMap {

    /**
     * Opens the map, or closes it if it is open and there is no region to show.
     *
     * @param region what to show first, null for the surroundings of the player
     */
    void show(@NotNull Player player, @Nullable Region region);

    /**
     * Opens the map to choose one of some regions with a click.
     *
     * @param title what the region is chosen for
     * @param current what is chosen right now, null if nothing is
     * @param chosen is called at most once, with the map still open. Anything may have changed since it was opened
     * @return false if the map can not be shown to the player right now
     */
    default boolean choose(@NotNull Player player, @NotNull Component title, @NotNull Collection<? extends Region> choices,
                           @Nullable Region current, @NotNull BiConsumer<Player, Region> chosen) {
        return false;
    }

    /**
     * Shows a player the way to a place in the world they are in.
     *
     * @return false if there is no way to show it right now
     */
    default boolean navigate(@NotNull Player player, int x, int z, @NotNull Component name) {
        return false;
    }

    /**
     * Takes the map and the minimap away from a player who is somewhere they do not show, such as in a dungeon. Lasts
     * until it is given back or the player leaves the server.
     */
    default void setHidden(@NotNull Player player, boolean hidden) {
    }
}

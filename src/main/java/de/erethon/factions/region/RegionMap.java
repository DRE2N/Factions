package de.erethon.factions.region;

import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** The map that shows the regions to a player. The plugin that draws it registers it as a Bukkit service. */
public interface RegionMap {

    /**
     * Opens the map, or closes it if it is open and there is no region to show.
     *
     * @param region what to show first, null for the surroundings of the player
     */
    void show(@NotNull Player player, @Nullable Region region);
}

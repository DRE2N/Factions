package de.erethon.factions.war;

import de.erethon.factions.Factions;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionMode;
import de.erethon.questsxl.livingworld.respawn.WaypointTravel;
import org.bukkit.Location;
import org.jetbrains.annotations.NotNull;

/** Keeps the paid travel between waypoints from being a way out of a fight or a shortcut into one. */
public final class WarTravelBlocker {

    private static boolean registered;

    private WarTravelBlocker() {
    }

    /** Safe to call again after a reload. */
    public static void register(@NotNull Factions plugin) {
        if (registered) {
            return;
        }
        registered = true;
        WaypointTravel.registerBlocker((player, from, to) ->
                isContested(plugin, from) || isContested(plugin, to) ? FMessage.PROTECTION_NO_WAYPOINT_TRAVEL.message() : null);
    }

    private static boolean isContested(@NotNull Factions plugin, @NotNull Location location) {
        Region region = plugin.getRegionManager().getRegionByLocation(location);
        return region != null && region.getMode() == RegionMode.PVP;
    }
}

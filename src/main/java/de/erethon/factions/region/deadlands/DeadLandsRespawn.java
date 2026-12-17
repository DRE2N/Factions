package de.erethon.factions.region.deadlands;

import de.erethon.questsxl.QuestsXL;
import de.erethon.questsxl.livingworld.respawn.RespawnPoint;
import de.erethon.questsxl.player.QPlayer;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** Kept apart so that the Dead Lands also work on a server without QuestsXL. */
final class DeadLandsRespawn {

    private DeadLandsRespawn() {}

    static @Nullable Location find(@NotNull Player player) {
        QPlayer qPlayer = QuestsXL.get().getDatabaseManager().getCurrentPlayer(player);
        if (qPlayer == null) {
            return null;
        }
        RespawnPoint point = QuestsXL.get().getRespawnPointManager().getBestRespawnPoint(qPlayer, player.getLocation());
        if (point == null) {
            return null;
        }
        qPlayer.getExplorer().setLastRespawnPoint(point.getId());
        point.setLastUsed();
        return point.getLocation();
    }
}

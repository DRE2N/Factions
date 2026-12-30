package de.erethon.factions.util;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

import java.util.UUID;
import java.util.function.Consumer;

/** Does something regularly for every online player. Each player has their own turn, so that not all of the work falls into the same tick. */
public final class PlayerTimer {

    private PlayerTimer() {
    }

    /** @param period the ticks between two turns of a player */
    public static @NotNull BukkitTask start(@NotNull Plugin plugin, long delay, int period, @NotNull Consumer<Player> action) {
        int[] ticks = {0};
        return Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            int tick = ticks[0] = (ticks[0] + 1) % period;
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (turn(player.getUniqueId(), period) == tick) {
                    action.accept(player);
                }
            }
        }, delay, 1);
    }

    static int turn(@NotNull UUID player, int period) {
        return Math.floorMod(player.hashCode(), period);
    }
}

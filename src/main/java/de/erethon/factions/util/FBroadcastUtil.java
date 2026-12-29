package de.erethon.factions.util;

import de.erethon.factions.Factions;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.war.hud.WarIcon;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.function.Predicate;

/**
 * @author Fyreum
 */
public class FBroadcastUtil {

    public static void broadcastIf(@NotNull FMessage message, @NotNull Predicate<FPlayer> filter) {
        broadcastIf(message.message(), filter);
    }

    public static void broadcastIf(@NotNull FMessage message, @NotNull Predicate<FPlayer> filter, @NotNull String... args) {
        broadcastIf(message.message(args), filter);
    }

    public static void broadcastIf(@NotNull FMessage message, @NotNull Predicate<FPlayer> filter, @NotNull Component... args) {
        broadcastIf(message.message(args), filter);
    }

    public static void broadcastIf(@NotNull Component message, @NotNull Predicate<FPlayer> filter) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!filter.test(Factions.get().getFPlayerCache().getByPlayer(player))) {
                continue;
            }
            player.sendMessage(message);
        }
    }

    /** Shows it at the top of the screen of everybody who takes part in the war. */
    public static void broadcastWar(@NotNull WarIcon icon, @NotNull Component message) {
        FLogger.WAR.log(message);
        Factions.get().getWarHud().noticeAll(null, icon, message);
    }

    public static void broadcastWar(@NotNull WarIcon icon, @NotNull FMessage message, String... args) {
        broadcastWar(icon, message.message(args));
    }

    public static void broadcastWar(@NotNull WarIcon icon, @NotNull FMessage message, Component... args) {
        broadcastWar(icon, message.message(args));
    }
}

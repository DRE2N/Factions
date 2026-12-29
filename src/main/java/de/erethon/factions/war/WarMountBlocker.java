package de.erethon.factions.war;

import de.erethon.factions.Factions;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionType;
import de.erethon.hecate.Hecate;
import de.erethon.hecate.mastery.MasteryConfig;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** Keeps mastery mounts, wind steps and glides out of war regions during war nights. */
public final class WarMountBlocker {

    private WarMountBlocker() {
    }

    public static void register(@NotNull Factions plugin) {
        if (!Bukkit.getPluginManager().isPluginEnabled("Hecate") || Hecate.getInstance().getMasteryManager() == null) {
            return;
        }
        Hecate.getInstance().getMasteryManager().registerMovementBlocker((player, effect) -> check(plugin, player, effect));
    }

    private static @Nullable Component check(@NotNull Factions plugin, @NotNull Player player, @NotNull MasteryConfig.Effect effect) {
        switch (effect) {
            case NONE, KEEN_EYE, WARDED, DEADWALKER -> {
                return null; // These do not move anyone.
            }
            default -> {
            }
        }
        if (plugin.getCurrentWarPhase() == null || !plugin.getCurrentWarPhase().isAllowCapture() || plugin.getWar() == null) {
            return null;
        }
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayerIfCached(player);
        Region region = fPlayer == null ? null : fPlayer.getCurrentRegion();
        if (region == null) {
            return null;
        }
        // Nobody gets around in the floating city without gliding
        if (region.getType() == RegionType.CAPITAL && effect != MasteryConfig.Effect.MOUNT) {
            return null;
        }
        for (RegionalWarTracker tracker : plugin.getWar().getRegionsAtWar()) {
            if (tracker.getRegion() == region) {
                boolean german = player.locale().getLanguage().equals("de");
                return Component.text(switch (effect) {
                    case MOUNT -> german ? "In umkämpften Regionen sind keine Reittiere erlaubt." : "Mounts are not allowed in contested regions.";
                    case WIND_STEP -> german ? "In umkämpften Regionen trägt dich der Wind nicht." : "The wind does not carry you in contested regions.";
                    case GRAPPLE, GRAPPLE_SWING, SKY_HOOK -> german ? "In umkämpften Regionen hält kein Enterhaken." : "No grappling hook holds in contested regions.";
                    default -> german ? "In umkämpften Regionen kannst du nicht gleiten." : "You cannot glide in contested regions.";
                });
            }
        }
        return null;
    }
}

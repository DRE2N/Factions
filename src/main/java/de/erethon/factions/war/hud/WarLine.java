package de.erethon.factions.war.hud;

import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.player.RegionTitle;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.war.WarPhase;
import de.erethon.factions.war.WarPhaseManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.TimeUnit;

/** The line below the minimap during a war night, and in the hour before it: the phase, what is left of it and the scores. */
public final class WarLine {

    private static final long NOTICE_BEFORE = TimeUnit.HOURS.toMillis(1);
    /** From here on every second counts. */
    private static final long SECONDS_BELOW = TimeUnit.MINUTES.toMillis(10);

    private WarLine() {
    }

    /** @return exactly {@link Component#empty()} if there is nothing to show, so that the line stays free */
    public static @NotNull Component line(@NotNull Factions plugin, @NotNull Player player, @NotNull FPlayer fPlayer) {
        WarPhaseManager phases = plugin.getWar() == null ? null : plugin.getWar().getPhaseManager();
        if (fPlayer.getWarAlliance() == null || phases == null) {
            return Component.empty();
        }
        WarPhase phase = plugin.getCurrentWarPhase();
        long left = phases.getMillisUntilNextPhase();
        boolean german = player.locale().getLanguage().equals("de");
        boolean painted = RegionTitle.painted(player);
        if (phase.isAllowCapture()) {
            TextComponent.Builder line = start(painted, WarIcon.SWORDS, phase.getDisplayName().plain(player.locale()));
            if (left >= 0) {
                line.append(Component.text(" " + time(left, german), WarHudStyle.MUTED));
            }
            if (plugin.getWar() != null && plugin.getWar().getScore() != null) {
                for (Alliance alliance : plugin.getAllianceCache()) {
                    line.append(Component.text("  "));
                    line.append(painted ? WarHudStyle.crest(alliance) : Component.text(alliance.getDisplayShortName() + " ", alliance.getColor()));
                    line.append(Component.text(String.valueOf(plugin.getWar().getScore().getTotalScore(alliance)), WarHudStyle.TEXT));
                }
            }
            return line.build();
        }
        WarPhase next = left < 0 || left > NOTICE_BEFORE ? null : phases.getNextWarPhase();
        if (next != null && next.isAllowCapture()) {
            return start(painted, WarIcon.SWORDS, next.getDisplayName().plain(player.locale()))
                    .append(Component.text(" in " + time(left, german), WarHudStyle.MUTED)).build();
        }
        return fPlayer.getCurrentRegion() instanceof WarRegion ? start(painted, WarIcon.SHIELD, phase.getDisplayName().plain(player.locale())).build() : Component.empty();
    }

    private static TextComponent.Builder start(boolean painted, WarIcon icon, String text) {
        TextComponent.Builder line = Component.text();
        if (painted) {
            line.font(WarHudStyle.FONT).append(WarHudStyle.icon(icon));
        }
        TextColor color = WarHudStyle.TEXT;
        return line.append(Component.text((painted ? " " : "") + text, color));
    }

    static @NotNull String time(long millis, boolean german) {
        long seconds = Math.max(0, millis / 1000);
        if (millis < SECONDS_BELOW) {
            return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
        }
        long minutes = Math.ceilDiv(seconds, 60);
        return minutes < 60 ? minutes + " min" : minutes / 60 + (german ? " Std " : " h ") + minutes % 60 + " min";
    }
}

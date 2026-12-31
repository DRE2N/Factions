package de.erethon.factions.war;

import net.kyori.adventure.text.format.TextColor;
import org.bukkit.entity.Player;
import org.bukkit.Bukkit;
import de.erethon.factions.player.RegionTitle;
import de.erethon.factions.war.hud.WarIcon;
import de.erethon.aergia.util.TickUtil;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.poll.polls.CapturedRegionsPoll;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionCache;
import de.erethon.factions.region.RegionType;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.util.FBroadcastUtil;
import de.erethon.factions.util.FLogger;
import de.erethon.factions.war.structure.WarStructure;
import net.kyori.adventure.text.Component;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * @author Fyreum
 */
public enum WarPhase {

    CAPITAL(FMessage.WAR_PHASE_CAPITAL_DISPLAY_NAME, FMessage.WAR_PHASE_CAPITAL_ANNOUNCEMENT, true, true, false, true, true),
    TRUCE(FMessage.WAR_PHASE_TRUCE_DISPLAY_NAME, FMessage.WAR_PHASE_TRUCE_ANNOUNCEMENT, true, false, true, false, false),
    SCORING(FMessage.WAR_PHASE_SCORING_DISPLAY_NAME, FMessage.WAR_PHASE_SCORING_ANNOUNCEMENT, true, true, false, true, false),
    PEACE(FMessage.WAR_PHASE_PEACE_DISPLAY_NAME, FMessage.WAR_PHASE_PEACE_ANNOUNCEMENT, false, false, false, false, false),
    UNDEFINED(FMessage.WAR_PHASE_UNDEFINED_DISPLAY_NAME, FMessage.WAR_PHASE_UNDEFINED_ANNOUNCEMENT, false, false, false, false, false); // do not use as an actual phase

    private final Factions plugin = Factions.get();
    private final FMessage displayName, announcementMessage;
    private static final AtomicBoolean LEGACY_NAME_REPORTED = new AtomicBoolean();
    private static final TextColor BATTLE = TextColor.color(0xE0705E), TRUCE_COLOR = TextColor.color(0xE8A15A), CALM = TextColor.color(0x9CC79A);

    private final boolean allowPvP;
    private final boolean allowCapture;
    private final boolean allowRuinBuilding;
    private final boolean influencingScoring;
    private final boolean openCapital;

    WarPhase(@NotNull FMessage displayName, @NotNull FMessage announcementMessage, boolean allowPvP, boolean allowCapture,
             boolean allowRuinBuilding, boolean influencingScoring, boolean openCapital) {
        this.displayName = displayName;
        this.announcementMessage = announcementMessage;
        this.allowPvP = allowPvP;
        this.allowCapture = allowCapture;
        this.allowRuinBuilding = allowRuinBuilding;
        this.influencingScoring = influencingScoring;
        this.openCapital = openCapital;
    }

    public void onChangeTo(WarPhase nextPhase) {
        if (isInfluencingScoring() && !nextPhase.isInfluencingScoring()) {
            // scoring: true -> false
            onScoringClose();
        }
        if (isOpenCapital() && !nextPhase.isOpenCapital()) {
            onWarEnd();
        }
    }

    // Called after the SCORING or CAPITAL phase has ended
    private void onScoringClose() {
        if (plugin.getWar() == null || plugin.getWar().getScore() == null) {
            return;
        }
        if (this == CAPITAL) {
            FLogger.WAR.log("Awarding capital victory points from current score...");
            plugin.getWar().getScore().awardVictoryPoints(plugin.getFConfig().getWarCapitalVictoryPointPool(), 0);
        } else {
            FLogger.WAR.log("Awarding daily victory points from current score...");
            plugin.getWar().getScore().awardVictoryPoints(plugin.getFConfig().getWarDailyVictoryPointPool(), plugin.getFConfig().getWarDailyWinnerBonus());
        }
    }

    // Called after the CAPITAL phase has ended
    private void onWarEnd() {
        // Remove every occupied region that is not a fortress
        for (RegionCache cache : plugin.getRegionManager()) {
            for (Region region : cache) {
                if (!(region instanceof WarRegion warRegion)) {
                    continue;
                }
                warRegion.getStructures(WarStructure.class).values().forEach(WarStructure::restore);
                if (region.getType() != RegionType.WAR_ZONE) {
                    continue;
                }
                warRegion.getRegionalWarTracker().clearCycleState();

                if (!region.hasAlliance() || warRegion.getRegionalWarTracker().getTier() == WarObjectiveTier.FORTRESS) {
                    continue;
                }
                if (region.hasAlliance()) {
                    region.getAlliance().removeTemporaryRegion(region);
                }
            }
        }
        // Get the overall war winning alliance.
        List<Alliance> ranked = plugin.getAllianceCache().ranked();
        if (ranked.isEmpty()) {
            return;
        }
        Alliance winner = ranked.get(0);
        // Open alliance polls & store new WarHistory entry
        Map<Integer, Double> scores = new HashMap<>(plugin.getAllianceCache().getSize());
        for (Alliance alliance : plugin.getAllianceCache()) {
            scores.put(alliance.getId(), alliance.getWarScore());
        }
        for (Alliance alliance : plugin.getAllianceCache()) {
            alliance.setCurrentEmperor(false);
            alliance.setWarScore(0);
            if (alliance.getTemporaryRegions().size() > plugin.getFConfig().getWarMaximumOccupiedRegions()) {
                alliance.addPoll(new CapturedRegionsPoll(alliance), TickUtil.DAY);
            }
        }
        plugin.getWarHistory().storeEntry(System.currentTimeMillis(), scores);
        plugin.getWarCampaign().endSeason();

        winner.setCurrentEmperor(true);
        plugin.getEdictService().beginReign(winner);
        if (plugin.getWinnersQuarter() != null) {
            plugin.getWinnersQuarter().newWinner(winner);
        }
        for (Alliance current : ranked) {
            FBroadcastUtil.broadcastWar(WarIcon.STAR, FMessage.WAR_END_RANKING, current.getColoredLongName(), Component.text(Math.round(scores.getOrDefault(current.getId(), 0.0))));
        }
        FLogger.WAR.log(FMessage.WAR_END_WINNER.message(winner.getColoredLongName()));
        for (Player player : Bukkit.getOnlinePlayers()) {
            RegionTitle.announce(player, true, winner.getColor(), winner.getColoredLongName(), Component.translatable("factions.war.hud.won"));
        }
    }

    /**
     * Parses a phase name from the war schedule. Accepts the legacy name "regular" as {@link #TRUCE}.
     */
    public static @NotNull WarPhase parse(String name) {
        if (name == null) {
            throw new IllegalArgumentException("War phase name is missing");
        }
        if (name.equalsIgnoreCase("regular")) {
            if (LEGACY_NAME_REPORTED.compareAndSet(false, true)) { // It is in the schedule once for each day
                FLogger.WARN.log("War schedule uses legacy phase 'regular', treating it as 'truce'. Please update schedule.yml.");
            }
            return TRUCE;
        }
        return valueOf(name.toUpperCase());
    }

    public void announce() {
        FLogger.WAR.log(announcementMessage.message());
        for (Player player : Bukkit.getOnlinePlayers()) {
            RegionTitle.announce(player, allowCapture, allowCapture ? BATTLE : allowPvP ? TRUCE_COLOR : CALM, displayName.message(), announcementMessage.message());
        }
    }

    /* Getters */

    public boolean isAllowPvP() {
        return allowPvP;
    }

    public boolean isAllowCapture() {
        return allowCapture;
    }

    public boolean isAllowRuinBuilding() {
        return allowRuinBuilding;
    }

    public boolean isOpenCapital() {
        return openCapital;
    }

    public boolean isInfluencingScoring() {
        return influencingScoring;
    }

    public @NotNull FMessage getDisplayName() {
        return displayName;
    }

    public @NotNull FMessage getAnnouncementMessage() {
        return announcementMessage;
    }

}

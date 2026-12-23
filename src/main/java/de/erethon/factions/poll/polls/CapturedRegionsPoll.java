package de.erethon.factions.poll.polls;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.poll.AlliancePoll;
import de.erethon.factions.poll.PollScope;
import de.erethon.factions.region.Region;
import de.erethon.factions.util.FLogger;
import net.kyori.adventure.text.Component;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.util.NumberConversions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * @author Fyreum
 */
public class CapturedRegionsPoll extends AlliancePoll<Region> {

    public CapturedRegionsPoll(@NotNull Alliance alliance) {
        super(FMessage.GENERAL_WAR_ZONES.getMessage(), alliance, PollScope.ADMIN, alliance.getTemporaryRegions());
    }

    public CapturedRegionsPoll(@NotNull ConfigurationSection config) throws IllegalArgumentException {
        super(config);
    }

    @Override
    public int getVotingWeight(@NotNull FPlayer fPlayer) {
        return fPlayer.getFaction().getMembers().size();
    }

    @Override
    protected @NotNull Component displayName(@NotNull Region subject, @NotNull Player player) {
        return subject.name();
    }

    @Override
    protected @NotNull Component description(@NotNull Region subject, @NotNull Player player) {
        return Component.text(subject.getType().getName(), subject.getType().getColor());
    }

    @Override
    protected @NotNull Object subjectToId(@NotNull Region subject) {
        return subject.getId();
    }

    @Override
    protected @Nullable Region idToSubject(@NotNull Object id) {
        return plugin.getRegionManager().getRegionById(NumberConversions.toInt(id));
    }

    @Override
    protected void onResult(@NotNull List<PollEntry> results) {
        // Polls close on an async timer; giving up a region changes the world and saves.
        if (!Bukkit.isPrimaryThread()) {
            Bukkit.getScheduler().runTask(plugin, () -> onResult(results));
            return;
        }
        int max = plugin.getFConfig().getWarMaximumOccupiedRegions();
        for (PollEntry entry : results.subList(Math.min(max, results.size()), results.size())) {
            FLogger.WAR.log("Alliance '" + alliance.getId() + "' loses occupied region '" + entry.getSubject().getId() + "' due to poll results.");
            alliance.removeTemporaryRegion(entry.getSubject());
        }
    }
}

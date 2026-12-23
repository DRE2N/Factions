package de.erethon.factions.war.edict;

import de.erethon.factions.economy.gui.FactionEconomyUi;
import org.bukkit.entity.Player;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.poll.AlliancePoll;
import de.erethon.factions.poll.Poll;
import de.erethon.factions.poll.PollScope;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The emperor's members choose the edicts of their reign. One vote per player; the edicts with the
 * most votes win, ties go to the edict listed first in war/edicts.yml.
 */
public class EdictPoll extends AlliancePoll<String> {

    public static final String NAME = "edicts";

    public EdictPoll(@NotNull Alliance alliance) {
        super(NAME, alliance, PollScope.MEMBER,
                Factions.get().getEdictConfig().getVotable().stream().map(Edict::id).toList(),
                Comparator.comparingInt(EdictPoll::order));
    }

    public EdictPoll(@NotNull ConfigurationSection config) throws IllegalArgumentException {
        super(config);
    }

    private static int order(String id) {
        List<String> ids = new ArrayList<>(Factions.get().getEdictConfig().getEdicts().keySet());
        int index = ids.indexOf(id);
        return index < 0 ? Integer.MAX_VALUE : index;
    }

    @Override
    public int getVotingWeight(@NotNull FPlayer fPlayer) {
        return 1;
    }

    /** Edicts are voted on in the war section of the ledger, where their effects are explained. */
    @Override
    public void show(@NotNull Player player) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        if (fPlayer.hasFaction()) {
            FactionEconomyUi.get().war().showEdicts(player, fPlayer.getFaction(), 0, 0);
        } else {
            super.show(player);
        }
    }

    @Override
    protected @NotNull Component displayName(@NotNull String subject, @NotNull Player player) {
        Edict edict = plugin.getEdictConfig().getEdict(subject);
        return Component.text(edict == null ? subject : edict.name(german(player)));
    }

    @Override
    protected @Nullable Component description(@NotNull String subject, @NotNull Player player) {
        Edict edict = plugin.getEdictConfig().getEdict(subject);
        return edict == null ? null : Component.text(edict.description(german(player)));
    }

    private static boolean german(Player player) {
        return player.locale().getLanguage().equals("de");
    }

    @Override
    protected @NotNull Object subjectToId(@NotNull String subject) {
        return subject;
    }

    @Override
    protected @Nullable String idToSubject(@NotNull Object id) {
        String key = String.valueOf(id);
        return Factions.get().getEdictConfig().getEdict(key) == null ? null : key;
    }

    @Override
    protected void onResult(@NotNull List<PollEntry> results) {
        List<String> chosen = winners(new ArrayList<>(results), plugin.getEdictConfig().getEdictsPerReign());
        // Polls close on an async timer; enacting broadcasts and saves, so it runs on the main thread.
        if (Bukkit.isPrimaryThread()) {
            plugin.getEdictService().enact(alliance, chosen);
        } else {
            Bukkit.getScheduler().runTask(plugin, () -> plugin.getEdictService().enact(alliance, chosen));
        }
    }

    /** Most votes first; ties by file order. */
    private List<String> winners(List<Poll<String>.PollEntry> entries, int count) {
        entries.sort(Comparator.<Poll<String>.PollEntry>comparingInt(entry -> -entry.getTotalWeight())
                .thenComparingInt(entry -> order(entry.getSubject())));
        return entries.stream().limit(count).map(entry -> entry.getSubject()).toList();
    }

    /** Current tally per edict id, for the war ledger. */
    public int getVotes(@NotNull String id) {
        for (PollEntry entry : getEntries()) {
            if (entry.getSubject().equals(id)) {
                return entry.getTotalWeight();
            }
        }
        return 0;
    }
}

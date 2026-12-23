package de.erethon.factions.poll;

import de.erethon.factions.dialog.FDialogFactory;
import net.kyori.adventure.text.format.NamedTextColor;
import de.erethon.aergia.util.TickUtil;
import de.erethon.factions.Factions;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.util.FLogger;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

/**
 * @author Fyreum
 */
public abstract class Poll<V> {

    public static final long DEFAULT_DURATION = TickUtil.HOUR;

    protected final Factions plugin = Factions.get();
    protected final String name;
    protected final PollScope scope;
    protected final TreeSet<PollEntry> entries;
    protected boolean open = false;
    protected long closeTime;
    protected BukkitTask closeTask = null;

    public Poll(@NotNull String name, @NotNull PollScope scope, @NotNull Collection<V> entries) {
        this(name, scope, entries, null);
    }

    public Poll(@NotNull String name, @NotNull PollScope scope, @NotNull Collection<V> entries, @Nullable Comparator<V> comparator) {
        assert !name.contains(" ") : "Illegal name found: whitespaces are not allowed";
        this.name = name;
        this.scope = scope;
        Comparator<PollEntry> comp = comparator == null ? Comparator.naturalOrder() : (o1, o2) -> {
            int weightCompare = Integer.compare(o1.getTotalWeight(), o2.getTotalWeight());
            return weightCompare == 0 ? comparator.compare(o1.getSubject(), o2.getSubject()) : weightCompare;
        };
        this.entries = new TreeSet<>(comp);
        for (V subject : entries) {
            this.entries.add(new PollEntry(subject));
        }
    }

    public Poll(@NotNull ConfigurationSection config) throws IllegalArgumentException {
        this.name = config.getString("name");
        this.scope = PollScope.valueOf(config.getString("scope"));
        this.open = config.getBoolean("open");
        this.closeTime = config.getLong("closeTime");
        this.entries = new TreeSet<>();

        ConfigurationSection entriesSection = config.getConfigurationSection("entries");
        if (entriesSection != null) {
            for (String key : entriesSection.getKeys(false)) {
                V subject = idToSubject(key);
                if (subject == null) {
                    FLogger.ERROR.log("Unknown subject in poll '" + name + "' found: " + key);
                    continue;
                }
                PollEntry entry = new PollEntry(subject);
                ConfigurationSection votesSection = entriesSection.getConfigurationSection(key);
                if (votesSection != null) {
                    for (String uuidString : votesSection.getKeys(false)) {
                        UUID uuid = UUID.fromString(uuidString);
                        int weight = votesSection.getInt(uuidString);
                        entry.addVote(uuid, weight);
                    }
                }
                entries.add(entry);
            }
        }
    }

    public void openPoll() {
        openPoll(DEFAULT_DURATION);
    }

    public void openPoll(long duration) {
        open = true;

        if (duration > 0) {
            // duration is in ticks (the scheduler unit); closeTime is a wall-clock timestamp.
            closeTime = System.currentTimeMillis() + duration * 50;
            closeTask = Bukkit.getScheduler().runTaskLaterAsynchronously(plugin, this::closePoll, duration);
        }
    }

    public void closePoll() {
        open = false;
        closeTime = System.currentTimeMillis();
        if (closeTask != null) {
            closeTask.cancel();
            closeTask = null;
        }
        onResult(ranking());
    }

    /** The subjects with the most votes first. The set itself keeps the order from before the votes. */
    public @NotNull List<PollEntry> ranking() {
        List<PollEntry> ranking = new ArrayList<>(entries);
        ranking.sort(Comparator.comparingInt(PollEntry::getTotalWeight).reversed());
        return ranking;
    }

    /**
     * Toggles a player's vote for a subject, for menus where a player may choose several.
     *
     * @return true if the player now votes for the subject, false if the vote was removed or not allowed
     */
    public boolean toggleVote(@NotNull FPlayer fPlayer, @NotNull V subject) {
        if (!open || !canParticipate(fPlayer)) {
            return false;
        }
        for (PollEntry entry : entries) {
            if (!entry.getSubject().equals(subject)) {
                continue;
            }
            if (entry.containsVote(fPlayer.getUniqueId())) {
                entry.removeVote(fPlayer.getUniqueId());
                return false;
            }
            entry.addVote(fPlayer.getUniqueId(), getVotingWeight(fPlayer));
            return true;
        }
        return false;
    }

    /**
     * Moves the player's one vote to a subject, or takes it back if it is already there.
     */
    public void vote(@NotNull FPlayer fPlayer, @NotNull V subject) {
        if (!open || !canParticipate(fPlayer)) {
            return;
        }
        UUID uuid = fPlayer.getUniqueId();
        for (PollEntry entry : entries) {
            if (entry.getSubject().equals(subject) && !entry.containsVote(uuid)) {
                entry.addVote(uuid, getVotingWeight(fPlayer));
            } else {
                entry.removeVote(uuid);
            }
        }
    }

    /**
     * Shows the poll with its current votes.
     */
    public void show(@NotNull Player player) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        boolean voting = open && canParticipate(fPlayer);
        List<FDialogFactory.Button> buttons = new ArrayList<>();
        for (PollEntry entry : entries) {
            V subject = entry.getSubject();
            Component label = displayName(subject, player).append(Component.text("  " + entry.getTotalWeight()));
            if (entry.containsVote(player.getUniqueId())) {
                label = Component.text().append(label).color(NamedTextColor.GOLD).build();
            }
            buttons.add(FDialogFactory.button(label, description(subject, player), !voting ? null : clicked -> {
                vote(plugin.getFPlayerCache().getByPlayer(clicked), subject);
                show(clicked);
            }));
        }
        FDialogFactory.showMultiAction(player, Component.translatable("factions.poll.title", Component.text(name)),
                List.of(Component.translatable(voting ? "factions.poll.vote" : open ? "factions.poll.watch" : "factions.poll.closed")),
                buttons, this::show);
    }

    /* Serialization */

    public @NotNull Map<String, Object> serialize() {
        Map<String, Object> serialized = new HashMap<>();
        serialized.put("type", getClass().getSimpleName());
        serialized.put("name", name);
        serialized.put("scope", scope.name());
        serialized.put("open", open);
        serialized.put("closeTime", closeTime);
        Map<String, Object> serializedEntries = new HashMap<>(entries.size());
        for (PollEntry entry : entries) {
            Map<String, Object> serializedVotes = new HashMap<>(entry.votes.size());
            for (UUID uuid : entry.votes.keySet()) {
                serializedVotes.put(uuid.toString(), entry.votes.get(uuid));
            }
            serializedEntries.put(String.valueOf(subjectToId(entry.getSubject())), serializedVotes);
        }
        serialized.put("entries", serializedEntries);
        return serialized;
    }

    /* Abstracts */

    protected abstract @NotNull Component displayName(@NotNull V subject, @NotNull Player player);

    /** Shown when the player points at the subject. */
    protected @Nullable Component description(@NotNull V subject, @NotNull Player player) {
        return null;
    }

    protected abstract @NotNull Object subjectToId(@NotNull V subject);

    protected abstract @Nullable V idToSubject(@NotNull Object id);

    /**
     * Called when the poll closes, possibly on an async timer.
     *
     * @param results the subjects with the most votes first
     */
    protected abstract void onResult(@NotNull List<PollEntry> results);

    public abstract boolean canParticipate(@NotNull FPlayer fPlayer);

    /* Getters */

    public boolean hasParticipated(@NotNull FPlayer fPlayer) {
        for (PollEntry entry : entries) {
            if (entry.containsVote(fPlayer.getUniqueId())) {
                return true;
            }
        }
        return false;
    }

    public int getVotingWeight(@NotNull FPlayer fPlayer) {
        return 1;
    }

    public @NotNull String getName() {
        return name;
    }

    public @NotNull PollScope getScope() {
        return scope;
    }

    public @NotNull TreeSet<PollEntry> getEntries() {
        return entries;
    }

    public boolean isOpen() {
        return open;
    }

    public long getCloseTime() {
        return closeTime;
    }

    public @Nullable BukkitTask getCloseTask() {
        return closeTask;
    }

    /* Sub classes */

    public class PollEntry implements Comparable<PollEntry> {

        private final V subject;
        private final Map<UUID, Integer> votes = new HashMap<>();
        private int totalWeight = 0;

        public PollEntry(V subject) {
            this.subject = subject;
        }

        public V getSubject() {
            return subject;
        }

        public @NotNull Map<UUID, Integer> getVotes() {
            return new HashMap<>(votes);
        }

        public void addVote(@NotNull UUID uuid, int weight) {
            Integer previous = votes.put(uuid, weight);
            totalWeight += weight - (previous == null ? 0 : previous);
        }

        public void removeVote(@NotNull UUID uuid) {
            Integer weight = votes.remove(uuid);
            if (weight == null) {
                return;
            }
            totalWeight -= weight;
        }

        /* Getters */

        public boolean containsVote(@NotNull UUID uuid) {
            return votes.containsKey(uuid);
        }

        public int getTotalWeight() {
            return totalWeight;
        }

        @Override
        public int compareTo(PollEntry other) {
            int weight = Integer.compare(totalWeight, other.totalWeight);
            // Tie-break by subject id so entries with equal weight are not merged by the TreeSet.
            return weight != 0 ? weight : String.valueOf(subjectToId(subject)).compareTo(String.valueOf(subjectToId(other.subject)));
        }
    }

}

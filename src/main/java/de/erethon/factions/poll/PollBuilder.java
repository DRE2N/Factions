package de.erethon.factions.poll;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import de.erethon.factions.player.FPlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * @author Fyreum
 */
public class PollBuilder<V> {

    private String name;
    private PollScope scope;
    private Collection<V> subjects;
    private Function<V, Component> displayName;
    private Comparator<V> comparator;
    private Function<FPlayer, Integer> votingWeight;
    private Predicate<FPlayer> canParticipate;
    private Consumer<List<Poll<V>.PollEntry>> onResult;
    private Function<V, Object> subjectToId;
    private Function<Object, V> idToSubject;

    public @NotNull PollBuilder<V> name(@NotNull String name) {
        this.name = name;
        return this;
    }

    public @NotNull PollBuilder<V> scope(@NotNull PollScope scope) {
        this.scope = scope;
        return this;
    }

    public @NotNull PollBuilder<V> subjects(@NotNull Collection<V> subjects) {
        this.subjects = subjects;
        return this;
    }

    public @NotNull PollBuilder<V> displayName(@NotNull Function<V, Component> displayName) {
        this.displayName = displayName;
        return this;
    }

    public @NotNull PollBuilder<V> comparator(@NotNull Comparator<V> comparator) {
        this.comparator = comparator;
        return this;
    }

    public @NotNull PollBuilder<V> votingWeight(@NotNull Function<FPlayer, Integer> votingWeight) {
        this.votingWeight = votingWeight;
        return this;
    }

    public @NotNull PollBuilder<V> canParticipate(@NotNull Predicate<FPlayer> canParticipate) {
        this.canParticipate = canParticipate;
        return this;
    }

    public @NotNull PollBuilder<V> onResult(@NotNull Consumer<List<Poll<V>.PollEntry>> onResult) {
        this.onResult = onResult;
        return this;
    }

    public @NotNull PollBuilder<V> subjectToId(@NotNull Function<V, Object> subjectToId) {
        this.subjectToId = subjectToId;
        return this;
    }

    public @NotNull PollBuilder<V> idToSubject(@NotNull Function<Object, V> idToSubject) {
        this.idToSubject = idToSubject;
        return this;
    }

    public @NotNull Poll<V> build() {
        return new Poll<>(name, scope, subjects, comparator) {
            @Override
            public int getVotingWeight(@NotNull FPlayer fPlayer) {
                return votingWeight.apply(fPlayer);
            }

            @Override
            public boolean canParticipate(@NotNull FPlayer fPlayer) {
                return canParticipate == null || canParticipate.test(fPlayer);
            }

            @Override
            protected @NotNull Component displayName(@NotNull V subject, @NotNull Player player) {
                return displayName.apply(subject);
            }

            @Override
            protected @NotNull Object subjectToId(@NotNull V subject) {
                return subjectToId.apply(subject);
            }

            @Override
            protected @Nullable V idToSubject(@NotNull Object id) {
                return idToSubject.apply(id);
            }

            @Override
            protected void onResult(@NotNull List<Poll<V>.PollEntry> results) {
                if (onResult != null) onResult.accept(results);
            }
        };
    }

}
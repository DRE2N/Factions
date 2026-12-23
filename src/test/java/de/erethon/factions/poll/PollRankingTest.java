package de.erethon.factions.poll;

import de.erethon.factions.player.FPlayer;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PollRankingTest {

    private final List<String> result = new ArrayList<>();

    private final Poll<String> poll = new Poll<>("test", PollScope.ADMIN, List.of("a", "b", "c", "d")) {
        @Override
        protected @NotNull Component displayName(@NotNull String subject, @NotNull Player player) {
            return Component.text(subject);
        }

        @Override
        protected @NotNull Object subjectToId(@NotNull String subject) {
            return subject;
        }

        @Override
        protected String idToSubject(@NotNull Object id) {
            return id.toString();
        }

        @Override
        protected void onResult(@NotNull List<PollEntry> results) {
            results.forEach(entry -> result.add(entry.getSubject()));
        }

        @Override
        public boolean canParticipate(@NotNull FPlayer fPlayer) {
            return true;
        }
    };

    private void vote(String subject, int weight) {
        poll.getEntries().stream().filter(entry -> entry.getSubject().equals(subject)).findFirst().orElseThrow()
                .addVote(UUID.randomUUID(), weight);
    }

    @Test
    void mostVotesComeFirstEvenIfTheyWereCastLater() {
        vote("b", 2);
        vote("d", 9);
        vote("c", 3);
        vote("c", 4);
        poll.closePoll();
        assertEquals(List.of("d", "c", "b", "a"), result);
    }

    @Test
    void tiesKeepTheirOrder() {
        vote("c", 1);
        poll.closePoll();
        assertEquals(List.of("c", "a", "b", "d"), result);
    }
}

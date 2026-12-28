package de.erethon.factions.region.living;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** One contract that players of all alliances have at the same time, so that they meet there. */
public final class Hotspot {

    private static final String PREFIX = "hotspot-";

    private final Contract contract;
    private final long startsAt;
    private final long endsAt;
    private final Set<UUID> coming = new HashSet<>();

    /** @param startsAt when it begins. Until then everyone has time to get there */
    Hotspot(@NotNull Contract contract, long startsAt, long endsAt) {
        this.contract = contract.withId(PREFIX + startsAt);
        this.startsAt = startsAt;
        this.endsAt = endsAt;
    }

    public static boolean is(@NotNull Contract contract) {
        return contract.id().startsWith(PREFIX);
    }

    public @NotNull Contract contract() {
        return contract;
    }

    boolean isOver(long now) {
        return now >= endsAt;
    }

    public boolean hasBegun(long now) {
        return now >= startsAt;
    }

    /** Minutes until it begins, then until it ends, at least 1. */
    public long minutesLeft(long now) {
        return Math.max(1, Math.ceilDiv((hasBegun(now) ? endsAt : startsAt) - now, 60_000L));
    }

    void join(@NotNull Player player) {
        coming.add(player.getUniqueId());
    }

    /** How many players are on their way or there already. */
    public long coming() {
        return coming.stream().filter(id -> Bukkit.getPlayer(id) != null).count();
    }
}

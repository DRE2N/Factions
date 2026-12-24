package de.erethon.factions.recruitment;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A faction's poster and the players who asked to join it. Saved with the faction. */
public final class Recruitment {

    /** Someone who wants to join, with the name they had when they asked. */
    public record Request(@NotNull UUID player, @NotNull String name, @NotNull String message, long time) {
    }

    private @Nullable String poster;
    private boolean posted;
    private final Map<UUID, Request> requests = new LinkedHashMap<>();
    private final Map<UUID, Long> declined = new LinkedHashMap<>();

    /** The text on the poster, also while the poster is taken down. */
    public @Nullable String getPoster() {
        return poster;
    }

    public boolean isPosted() {
        return posted && poster != null;
    }

    public void post(@NotNull String text) {
        poster = text;
        posted = true;
    }

    public void setPosted(boolean posted) {
        this.posted = posted;
    }

    public void add(@NotNull Request request) {
        requests.put(request.player(), request);
    }

    public @Nullable Request remove(@NotNull UUID player) {
        return requests.remove(player);
    }

    /** Turns a player down, so that they cannot ask again right away. */
    public void decline(@NotNull UUID player, long now) {
        requests.remove(player);
        declined.put(player, now);
    }

    /** Requests that are not too old, the oldest first. */
    public @NotNull List<Request> requests(long now, long lifetime) {
        requests.values().removeIf(request -> request.time() + lifetime <= now);
        return List.copyOf(requests.values());
    }

    public boolean hasRequest(@NotNull UUID player, long now, long lifetime) {
        return requests(now, lifetime).stream().anyMatch(request -> request.player().equals(player));
    }

    /** How long a player still has to wait after being turned down. */
    public long declinedFor(@NotNull UUID player, long now, long wait) {
        declined.values().removeIf(time -> time + wait <= now);
        Long time = declined.get(player);
        return time == null ? 0 : time + wait - now;
    }

    public void load(@Nullable ConfigurationSection section) {
        if (section == null) return;
        poster = section.getString("poster");
        posted = section.getBoolean("posted");
        ConfigurationSection asked = section.getConfigurationSection("requests");
        if (asked != null) {
            for (String id : asked.getKeys(false)) {
                add(new Request(UUID.fromString(id), asked.getString(id + ".name", id), asked.getString(id + ".message", ""), asked.getLong(id + ".time")));
            }
        }
        ConfigurationSection refused = section.getConfigurationSection("declined");
        if (refused != null) {
            for (String id : refused.getKeys(false)) declined.put(UUID.fromString(id), refused.getLong(id));
        }
    }

    public @NotNull ConfigurationSection serialize() {
        ConfigurationSection section = new MemoryConfiguration();
        section.set("poster", poster);
        section.set("posted", posted);
        for (Request request : requests.values()) {
            String path = "requests." + request.player() + ".";
            section.set(path + "name", request.name());
            section.set(path + "message", request.message());
            section.set(path + "time", request.time());
        }
        declined.forEach((player, time) -> section.set("declined." + player, time));
        return section;
    }
}

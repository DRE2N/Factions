package de.erethon.factions.alliance;

import de.erethon.factions.Factions;
import de.erethon.factions.util.FLogger;
import de.erethon.hecate.Hecate;
import org.bukkit.Bukkit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Active players per alliance over the window of {@link PopulationConfig#getActiveDays()}.
 * <p>
 * Read asynchronously from the saved player states (saved on logout and on changes) and, where
 * Hecate is present, confirmed with its last-seen time. Refreshed every ten minutes; a new choice
 * counts immediately through {@link #moved(Alliance, Alliance)}.
 */
public final class AlliancePopulation {

    private static final Pattern ALLIANCE = Pattern.compile("(?m)^alliance: (-?\\d+)\\s*$");
    private static final long REFRESH_TICKS = 20L * 60 * 10;

    private final Factions plugin;
    private volatile Map<Integer, Integer> counts = Map.of();

    public AlliancePopulation(@NotNull Factions plugin) {
        this.plugin = plugin;
    }

    public void start() {
        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::refresh, 20L * 30, REFRESH_TICKS);
    }

    /** Runs off the main thread: queries Postgres and, if present, Hecate. */
    public void refresh() {
        try {
            long since = System.currentTimeMillis() - plugin.getPopulationConfig().getActiveWindowMillis();
            Map<UUID, String> states = plugin.getDatabaseManager().loadPlayerStatesSince(Instant.ofEpochMilli(since));
            Hecate hecate = Bukkit.getPluginManager().isPluginEnabled("Hecate") ? Hecate.getInstance() : null;
            Map<Integer, Integer> fresh = new HashMap<>();
            for (Alliance alliance : plugin.getAllianceCache()) {
                fresh.put(alliance.getId(), 0);
            }
            for (Map.Entry<UUID, String> entry : states.entrySet()) {
                int id = allianceId(entry.getValue());
                if (!fresh.containsKey(id)) {
                    continue;
                }
                // A save can also come from loading an offline player; Hecate knows when they were really online.
                if (hecate != null && hecate.getDatabaseManager().getLastSeen(entry.getKey()) < since) {
                    continue;
                }
                fresh.merge(id, 1, Integer::sum);
            }
            counts = Map.copyOf(fresh);
        } catch (Exception e) {
            FLogger.ERROR.log("Could not count active alliance members: " + e.getMessage());
        }
    }

    /** @return the alliance id stored in a saved player state, or -1 */
    static int allianceId(@Nullable String state) {
        if (state == null) {
            return -1;
        }
        Matcher matcher = ALLIANCE.matcher(state);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : -1;
    }

    /** Counts a choice right away instead of waiting for the next refresh. */
    public void moved(@Nullable Alliance from, @NotNull Alliance to) {
        Map<Integer, Integer> copy = new HashMap<>(counts);
        if (from != null && copy.getOrDefault(from.getId(), 0) > 0) {
            copy.merge(from.getId(), -1, Integer::sum);
        }
        copy.merge(to.getId(), 1, Integer::sum);
        counts = Map.copyOf(copy);
    }

    /** Active players per alliance id; every loaded alliance is present once the first refresh ran. */
    public @NotNull Map<Integer, Integer> getCounts() {
        if (counts.isEmpty()) {
            Map<Integer, Integer> empty = new HashMap<>();
            for (Alliance alliance : plugin.getAllianceCache()) {
                empty.put(alliance.getId(), 0);
            }
            return empty;
        }
        return counts;
    }

    public int getActive(@NotNull Alliance alliance) {
        return getCounts().getOrDefault(alliance.getId(), 0);
    }

    public int getTotal() {
        return getCounts().values().stream().mapToInt(Integer::intValue).sum();
    }

    /** @return share of active players in 0..1 */
    public double getShare(@NotNull Alliance alliance) {
        int total = getTotal();
        return total == 0 ? 0 : getActive(alliance) / (double) total;
    }

    /** @return the alliance that grants the recruit bonus, or null if none stands out */
    public @Nullable Alliance getSmallest() {
        int id = plugin.getPopulationConfig().smallest(getCounts());
        return id < 0 ? null : plugin.getAllianceCache().getById(id);
    }

    public boolean isDominant(@NotNull Alliance alliance) {
        return plugin.getPopulationConfig().isDominant(getCounts(), alliance.getId());
    }
}

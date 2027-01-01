package de.erethon.factions.region;

import de.erethon.factions.Factions;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.scheduler.BukkitRunnable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Sets what many regions are for at once, from a table with the columns {@code region_id}, {@code type},
 * {@code proposed_role}, {@code proposed_levels} and {@code provisional}. Claimed regions are never changed.
 */
public final class RegionLayout {

    private static final String UNDO = "region_layout";
    /** Replacing a region reads its file again. */
    private static final int REGIONS_PER_TICK = 4;

    /** What is set for a region. The levels are -1 without a limit. */
    public record Setup(boolean claimable, @NotNull RegionMode mode, int minLevel, int maxLevel) {

        static @NotNull Setup of(@NotNull Region region) {
            return region instanceof PvERegion pve
                    ? new Setup(region.isClaimable(), region.getMode(), pve.getLowerLevelBound(), pve.getUpperLevelBound())
                    : new Setup(region.isClaimable(), region.getMode(), -1, -1);
        }

        private @NotNull String serialize() {
            return claimable + ";" + mode.name() + ";" + minLevel + ";" + maxLevel;
        }

        private static @NotNull Setup deserialize(@NotNull String text) {
            String[] parts = text.split(";");
            return new Setup(Boolean.parseBoolean(parts[0]), RegionMode.valueOf(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));
        }
    }

    /** Why a region stays as it is. */
    public enum Untouched {
        OWNED, PROVISIONAL, ROLE, NO_LAND, UNKNOWN, TYPE, BROKEN, SAME
    }

    /**
     * @param changes   the new setup by region id
     * @param roles     how many regions change for which role
     * @param untouched what is not changed and why
     */
    public record Plan(@NotNull Map<Integer, Setup> changes, @NotNull Map<String, Integer> roles, @NotNull Map<Untouched, List<String>> untouched) {

        private void keep(@NotNull Untouched reason, @NotNull String region) {
            untouched.computeIfAbsent(reason, key -> new ArrayList<>()).add(region);
        }
    }

    private final Factions plugin;
    private boolean running;

    public RegionLayout(@NotNull Factions plugin) {
        this.plugin = plugin;
    }

    public boolean isRunning() {
        return running;
    }

    /**
     * @param provisional whether to include rows that are marked as provisional
     * @throws IllegalArgumentException if a column is missing
     */
    public @NotNull Plan plan(@NotNull List<String> lines, boolean provisional) {
        Plan plan = new Plan(new LinkedHashMap<>(), new LinkedHashMap<>(), new LinkedHashMap<>());
        List<String> header = lines.isEmpty() ? List.of() : split(lines.getFirst().replace("\uFEFF", ""));
        Map<String, Integer> columns = new HashMap<>();
        for (String column : List.of("region_id", "type", "proposed_role", "proposed_levels", "provisional")) {
            int index = header.indexOf(column);
            if (index == -1) {
                throw new IllegalArgumentException(column);
            }
            columns.put(column, index);
        }
        for (String line : lines.subList(1, lines.size())) {
            if (line.isBlank()) {
                continue;
            }
            List<String> cells = split(line);
            Map<String, String> row = new HashMap<>();
            columns.forEach((column, index) -> row.put(column, index < cells.size() ? cells.get(index).trim() : ""));
            read(plan, row, provisional);
        }
        return plan;
    }

    private void read(Plan plan, Map<String, String> row, boolean provisional) {
        String id = row.get("region_id");
        Region region;
        try {
            region = plugin.getRegionManager().getRegionById(Integer.parseInt(id));
        } catch (NumberFormatException e) {
            plan.keep(Untouched.BROKEN, id);
            return;
        }
        if (region == null) {
            plan.keep(Untouched.UNKNOWN, id);
            return;
        }
        String role = row.get("proposed_role").toLowerCase(Locale.ROOT), name = id + " " + region.getName();
        if (role.equals("war") || role.equals("safe_zone") || role.equals("dead_lands")) {
            plan.keep(Untouched.ROLE, name);
            return;
        }
        if (role.equals("empty")) {
            plan.keep(Untouched.NO_LAND, name);
            return;
        }
        Setup current = Setup.of(region);
        Setup setup = switch (role) {
            case "pve" -> pve(row.get("proposed_levels"));
            case "claimable" -> new Setup(true, current.mode(), -1, -1);
            case "alliance_city" -> new Setup(false, current.mode(), current.minLevel(), current.maxLevel());
            default -> null;
        };
        if (setup == null) {
            plan.keep(Untouched.BROKEN, name);
        } else if (!region.getType().name().equalsIgnoreCase(row.get("type"))) {
            plan.keep(Untouched.TYPE, name);
        } else if (isClaimed(region)) {
            plan.keep(Untouched.OWNED, name + " (" + (region.getOwner() == null ? region.getUnreadableOwner() : region.getOwner().getName()) + ")");
        } else if (!provisional && isSet(row.get("provisional"))) {
            plan.keep(Untouched.PROVISIONAL, name);
        } else if (setup.equals(current)) {
            plan.keep(Untouched.SAME, name);
        } else {
            plan.changes().put(region.getId(), setup);
            plan.roles().merge(role, 1, Integer::sum);
        }
    }

    private static boolean isClaimed(Region region) {
        return region.isOwned() || region.getUnreadableOwner() != null;
    }

    private static boolean isSet(String flag) {
        return !flag.isEmpty() && !flag.equalsIgnoreCase("no") && !flag.equalsIgnoreCase("false");
    }

    private static @Nullable Setup pve(String levels) {
        String[] bounds = levels.split("-");
        try {
            int min = Integer.parseInt(bounds[0].trim()), max = Integer.parseInt(bounds[bounds.length - 1].trim());
            return bounds.length > 2 || min < 1 || max < min ? null : new Setup(false, RegionMode.PVE, min, max);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static List<String> split(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (char c : line.toCharArray()) {
            if (c == '"') {
                quoted = !quoted;
            } else if (c == ',' && !quoted) {
                cells.add(cell.toString());
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        cells.add(cell.toString());
        return cells;
    }

    /** Keeps what the regions were before, in place of what was kept for the last layout. */
    public void apply(@NotNull Map<Integer, Setup> changes, @NotNull Consumer<Collection<String>> done) {
        YamlConfiguration before = new YamlConfiguration();
        for (int id : changes.keySet()) {
            Region region = plugin.getRegionManager().getRegionById(id);
            if (region != null) {
                before.set("regions." + id, Setup.of(region).serialize());
            }
        }
        plugin.getDatabaseManager().saveNamedState(UNDO, before);
        set(changes, done);
    }

    /** Brings back what the last layout has changed. The callback gets null if there is nothing to bring back. */
    public void undo(@NotNull Consumer<@Nullable Collection<String>> done) {
        running = true;
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
            Map<Integer, Setup> before = new LinkedHashMap<>();
            try {
                ConfigurationSection regions = plugin.getDatabaseManager()
                        .loadNamedState(UNDO, new File(plugin.getDataFolder(), UNDO + ".yml")).getConfigurationSection("regions");
                if (regions != null) {
                    regions.getKeys(false).forEach(id -> before.put(Integer.parseInt(id), Setup.deserialize(regions.getString(id, ""))));
                }
            } finally {
                plugin.getServer().getScheduler().runTask(plugin, () -> {
                    running = false;
                    if (before.isEmpty()) {
                        done.accept(null);
                        return;
                    }
                    plugin.getDatabaseManager().saveNamedState(UNDO, new YamlConfiguration());
                    set(before, done);
                });
            }
        });
    }

    /** The callback gets the regions that were claimed in the meantime. */
    private void set(Map<Integer, Setup> setups, Consumer<Collection<String>> done) {
        running = true;
        Deque<Map.Entry<Integer, Setup>> left = new ArrayDeque<>(setups.entrySet());
        List<String> claimed = new ArrayList<>();
        new BukkitRunnable() {
            @Override
            public void run() {
                for (int i = 0; i < REGIONS_PER_TICK && !left.isEmpty(); i++) {
                    Map.Entry<Integer, Setup> next = left.poll();
                    Region region = plugin.getRegionManager().getRegionById(next.getKey());
                    if (region == null) {
                        continue;
                    }
                    if (isClaimed(region)) {
                        claimed.add(region.getId() + " " + region.getName());
                    } else {
                        set(region, next.getValue());
                    }
                }
                if (left.isEmpty()) {
                    cancel();
                    running = false;
                    done.accept(claimed);
                }
            }
        }.runTaskTimer(plugin, 1, 1);
    }

    private static void set(Region region, Setup setup) {
        region.setMode(setup.mode());
        region.setClaimable(setup.claimable());
        if (region.getRegionCache().reloadRegionClass(region) instanceof PvERegion pve) {
            pve.setMinMaxLevel(setup.minLevel(), setup.maxLevel());
            pve.saveData();
        }
    }
}

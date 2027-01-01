package de.erethon.factions.buildpalette;

import de.erethon.factions.Factions;
import de.erethon.factions.util.FLogger;
import de.erethon.factions.util.FUtil;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Loads the palettes from {@code plugins/Factions/palettes} and remembers how many free stacks
 * each member has taken today. The daily counter is saved to {@code palette_usage.yml}.
 */
public class BuildPaletteManager {

    private final File folder;
    private final File usageFile;
    private final Map<String, BuildPalette> palettes = new LinkedHashMap<>();
    private final Map<UUID, Map<String, Integer>> usedToday = new HashMap<>();
    private LocalDate usageDate = LocalDate.now(FUtil.ZONE_ID);

    public BuildPaletteManager(@NotNull File folder, @NotNull File usageFile) {
        this.folder = folder;
        this.usageFile = usageFile;
    }

    public void load() {
        palettes.clear();
        File[] files = folder.listFiles((dir, name) -> name.endsWith(".yml") || name.endsWith(".yaml"));
        if (files == null) {
            return;
        }
        Arrays.sort(files, Comparator.comparing(File::getName));
        for (File file : files) {
            String id = file.getName().replaceFirst("\\.ya?ml$", "");
            try {
                palettes.put(id, BuildPalette.load(id, YamlConfiguration.loadConfiguration(file)));
            } catch (Exception e) {
                FLogger.ERROR.log("Failed to load build palette " + file.getName() + ": " + e.getMessage());
            }
        }
        FLogger.INFO.log("Loaded " + palettes.size() + " build palettes.");
        loadUsage();
        if (Factions.get() != null) Factions.get().applyDepotPrices();
    }

    public @NotNull Collection<BuildPalette> getPalettes() {
        return palettes.values();
    }

    public @Nullable BuildPalette getPalette(@NotNull String id) {
        return palettes.get(id);
    }

    public int getUsedToday(@NotNull UUID player, @NotNull BuildPalette palette) {
        rollOver();
        return usedToday.getOrDefault(player, Map.of()).getOrDefault(palette.id(), 0);
    }

    public int getFreeStacksLeft(@NotNull UUID player, @NotNull BuildPalette palette) {
        return Math.max(0, palette.dailyFreeStacks() - getUsedToday(player, palette));
    }

    public void recordFreeStack(@NotNull UUID player, @NotNull BuildPalette palette) {
        rollOver();
        usedToday.computeIfAbsent(player, k -> new HashMap<>()).merge(palette.id(), 1, Integer::sum);
    }

    private void rollOver() {
        LocalDate today = LocalDate.now(FUtil.ZONE_ID);
        if (!today.equals(usageDate)) {
            usageDate = today;
            usedToday.clear();
        }
    }

    private void loadUsage() {
        usedToday.clear();
        if (!usageFile.exists()) {
            return;
        }
        YamlConfiguration config = YamlConfiguration.loadConfiguration(usageFile);
        if (!LocalDate.now(FUtil.ZONE_ID).toString().equals(config.getString("date"))) {
            return;
        }
        var players = config.getConfigurationSection("players");
        if (players == null) {
            return;
        }
        for (String key : players.getKeys(false)) {
            try {
                UUID uuid = UUID.fromString(key);
                var section = players.getConfigurationSection(key);
                if (section == null) continue;
                Map<String, Integer> counts = new HashMap<>();
                for (String palette : section.getKeys(false)) {
                    counts.put(palette, section.getInt(palette));
                }
                usedToday.put(uuid, counts);
            } catch (IllegalArgumentException ignored) {
                // Skip broken player keys.
            }
        }
    }

    public void saveUsage() {
        rollOver();
        YamlConfiguration config = new YamlConfiguration();
        config.set("date", usageDate.toString());
        for (Map.Entry<UUID, Map<String, Integer>> entry : usedToday.entrySet()) {
            for (Map.Entry<String, Integer> count : entry.getValue().entrySet()) {
                config.set("players." + entry.getKey() + "." + count.getKey(), count.getValue());
            }
        }
        try {
            config.save(usageFile);
        } catch (IOException e) {
            FLogger.ERROR.log("Failed to save build palette usage: " + e.getMessage());
        }
    }

    public @NotNull File getFolder() {
        return folder;
    }

    /** Palette IDs, for tab completion. */
    public @NotNull java.util.List<String> getIds() {
        return new ArrayList<>(palettes.keySet());
    }

    public static @NotNull BuildPaletteManager get() {
        return Factions.get().getBuildPaletteManager();
    }
}

package de.erethon.factions.faction;

import de.erethon.factions.Factions;
import de.erethon.factions.economy.EconomyRules;
import de.erethon.factions.region.Region;
import de.erethon.factions.util.FLogger;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Remembers the land of towns that were disbanded for inactivity. Former members get the first claim for a while,
 * the buildings stay as ruins anyone can renovate, and unclaimed ruins eventually return to their original terrain.
 */
public final class TownRuins {

    public record Ruin(int regionId, @NotNull String townName, @NotNull Set<UUID> formerMembers, long disbandedAt) {
    }

    private final Factions plugin;
    private final File file;
    private final Map<Integer, Ruin> ruins = new HashMap<>();

    public TownRuins(@NotNull Factions plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "ruins.yml");
        load();
    }

    /** Called while a town disbands for inactivity, before its members and land are released. */
    public void record(@NotNull Faction faction) {
        Set<UUID> members = new HashSet<>();
        faction.getMembers().forEach(members::add);
        long now = System.currentTimeMillis();
        for (Region region : faction.getRegions()) {
            ruins.put(region.getId(), new Ruin(region.getId(), faction.getName(), members, now));
        }
        save();
    }

    public @Nullable Ruin get(@NotNull Region region) {
        return ruins.get(region.getId());
    }

    /** Whether a player may take this land: during protection only former members of the old town may. */
    public boolean mayClaim(@NotNull Region region, @NotNull Set<UUID> claimers) {
        Ruin ruin = ruins.get(region.getId());
        if (ruin == null || !inProtection(ruin)) return true;
        for (UUID claimer : claimers) {
            if (ruin.formerMembers().contains(claimer)) return true;
        }
        return false;
    }

    public boolean mayClaim(@NotNull Region region, @NotNull Faction claimer) {
        Set<UUID> members = new HashSet<>();
        claimer.getMembers().forEach(members::add);
        return mayClaim(region, members);
    }

    public long protectionLeftMillis(@NotNull Region region) {
        Ruin ruin = ruins.get(region.getId());
        if (ruin == null) return 0;
        return Math.max(0, ruin.disbandedAt() + rules().protectionDays() * 86_400_000L - System.currentTimeMillis());
    }

    /** Someone claimed the land: the ruins are theirs to renovate and must not be renatured. */
    public void claimed(@NotNull Region region) {
        // Also without a ruin on record: the sweep forgets a ruin once its renaturation has started
        if (plugin.getRenaturationService() != null) {
            plugin.getRenaturationService().pauseRenaturation(region);
        }
        if (ruins.remove(region.getId()) == null) return;
        save();
    }

    /** Returns unclaimed ruins older than the ruin period to their original terrain. Runs once per hour. */
    public void sweep() {
        EconomyRules.Disbanding rules = rules();
        long now = System.currentTimeMillis();
        List<Integer> expired = new ArrayList<>();
        for (Ruin ruin : ruins.values()) {
            if (now - ruin.disbandedAt() < rules.ruinDays() * 86_400_000L) continue;
            Region region = plugin.getRegionManager().getRegionById(ruin.regionId());
            if (region != null && region.getOwner() == null && rules.renature() && plugin.getRenaturationService() != null) {
                plugin.getRenaturationService().startRenaturation(region);
                FLogger.REGION.log("Ruins of " + ruin.townName() + " in region " + ruin.regionId() + " are returning to nature.");
            }
            expired.add(ruin.regionId());
        }
        if (expired.isEmpty()) return;
        expired.forEach(ruins::remove);
        save();
    }

    public void startTask() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::sweep, 20L * 60, 20L * 60 * 60);
    }

    private boolean inProtection(@NotNull Ruin ruin) {
        return System.currentTimeMillis() - ruin.disbandedAt() < rules().protectionDays() * 86_400_000L;
    }

    private @NotNull EconomyRules.Disbanding rules() {
        return plugin.getEconomyRules().disbanding();
    }

    private void load() {
        if (!file.exists()) return;
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        for (String key : config.getKeys(false)) {
            ConfigurationSection section = config.getConfigurationSection(key);
            if (section == null) continue;
            try {
                Set<UUID> members = new HashSet<>();
                section.getStringList("formerMembers").forEach(id -> members.add(UUID.fromString(id)));
                int regionId = Integer.parseInt(key);
                ruins.put(regionId, new Ruin(regionId, section.getString("town", "?"), members, section.getLong("disbandedAt")));
            } catch (IllegalArgumentException e) {
                FLogger.ERROR.log("Skipping broken ruins entry " + key + ": " + e.getMessage());
            }
        }
    }

    private void save() {
        YamlConfiguration config = new YamlConfiguration();
        for (Ruin ruin : ruins.values()) {
            String key = String.valueOf(ruin.regionId());
            config.set(key + ".town", ruin.townName());
            config.set(key + ".formerMembers", ruin.formerMembers().stream().map(UUID::toString).toList());
            config.set(key + ".disbandedAt", ruin.disbandedAt());
        }
        try {
            config.save(file);
        } catch (IOException e) {
            FLogger.ERROR.log("Could not save ruins.yml: " + e.getMessage());
        }
    }
}

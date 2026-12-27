package de.erethon.factions.region.living;

import de.erethon.factions.region.living.SiteFinder.Kind;
import de.erethon.factions.util.FLogger;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** The places in the regions where something can happen. Only the accepted ones are used. */
public final class SiteStore {

    public enum Status { PROPOSED, ACCEPTED, REJECTED }

    public record Site(int id, int region, @NotNull String world, int x, int y, int z, @NotNull Kind kind, @NotNull Status status) {

        @NotNull Site with(@NotNull Status status) {
            return new Site(id, region, world, x, y, z, kind, status);
        }

        @NotNull Site at(int y) {
            return new Site(id, region, world, x, y, z, kind, status);
        }
    }

    private final File file;
    private final Map<Integer, Site> sites = new TreeMap<>();
    private int next = 1;

    public SiteStore(@NotNull File file) {
        this.file = file;
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        for (String key : config.getKeys(false)) {
            ConfigurationSection section = config.getConfigurationSection(key);
            if (section == null) continue;
            try {
                int id = Integer.parseInt(key);
                sites.put(id, new Site(id, section.getInt("region"), section.getString("world", ""), section.getInt("x"), section.getInt("y"), section.getInt("z"),
                        Kind.valueOf(section.getString("kind", "")), Status.valueOf(section.getString("status", ""))));
                next = Math.max(next, id + 1);
            } catch (IllegalArgumentException e) {
                FLogger.ERROR.log(file + ": " + key + " is not a valid site");
            }
        }
    }

    public @NotNull Collection<Site> all() {
        return sites.values();
    }

    public @NotNull List<Site> of(int region) {
        return sites.values().stream().filter(site -> site.region() == region).toList();
    }

    public @NotNull List<Site> accepted(int region) {
        return sites.values().stream().filter(site -> site.region() == region && site.status() == Status.ACCEPTED).toList();
    }

    public @Nullable Site get(int id) {
        return sites.get(id);
    }

    public @NotNull Site add(int region, @NotNull String world, int x, int y, int z, @NotNull Kind kind, @NotNull Status status) {
        Site site = new Site(next++, region, world, x, y, z, kind, status);
        sites.put(site.id(), site);
        return site;
    }

    public void replace(@NotNull Site site) {
        sites.put(site.id(), site);
    }

    /** Forgets the proposals of a region, to look for new ones. */
    public void dropProposals(int region) {
        sites.values().removeIf(site -> site.region() == region && site.status() == Status.PROPOSED);
    }

    public void save() {
        YamlConfiguration config = new YamlConfiguration();
        for (Site site : sites.values()) {
            ConfigurationSection section = config.createSection(String.valueOf(site.id()));
            section.set("region", site.region());
            section.set("world", site.world());
            section.set("x", site.x());
            section.set("y", site.y());
            section.set("z", site.z());
            section.set("kind", site.kind().name());
            section.set("status", site.status().name());
        }
        try {
            config.save(file);
        } catch (IOException e) {
            FLogger.ERROR.log("Could not save " + file + ": " + e.getMessage());
        }
    }
}

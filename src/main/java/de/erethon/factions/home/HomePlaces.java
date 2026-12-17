package de.erethon.factions.home;

import de.erethon.factions.util.FLogger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/** Where the inns are and where residents stand, in inns and in towns. Saved in {@code home/places.yml}. */
public final class HomePlaces {

    public record Spot(@NotNull String world, double x, double y, double z, float yaw) {
        public static @NotNull Spot of(@NotNull Location location) {
            return new Spot(location.getWorld().getName(), location.getX(), location.getY(), location.getZ(), location.getYaw());
        }

        public @Nullable Location location() {
            World loaded = Bukkit.getWorld(world);
            return loaded == null ? null : new Location(loaded, x, y, z, yaw, 0);
        }

        double distanceSquared(@NotNull Location location) {
            if (!location.getWorld().getName().equals(world)) return Double.MAX_VALUE;
            double dx = location.getX() - x, dy = location.getY() - y, dz = location.getZ() - z;
            return dx * dx + dy * dy + dz * dz;
        }

        private void save(ConfigurationSection section) {
            section.set("world", world);
            section.set("x", x);
            section.set("y", y);
            section.set("z", z);
            section.set("yaw", yaw);
        }

        private static Spot load(ConfigurationSection section) {
            return new Spot(section.getString("world", ""), section.getDouble("x"), section.getDouble("y"), section.getDouble("z"), (float) section.getDouble("yaw"));
        }
    }

    public record Inn(@NotNull String id, @NotNull Spot center, int radius, @NotNull Map<String, Spot> residents) {
    }

    private final File file;
    private final Map<String, Inn> inns = new TreeMap<>();
    private final Map<Integer, Map<String, Spot>> towns = new TreeMap<>();

    public HomePlaces(@NotNull File file) {
        this.file = file;
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection innSection = config.getConfigurationSection("inns");
        if (innSection != null) {
            for (String id : innSection.getKeys(false)) {
                ConfigurationSection section = innSection.getConfigurationSection(id);
                if (section != null && section.isConfigurationSection("center")) {
                    inns.put(id, new Inn(id, Spot.load(section.getConfigurationSection("center")), section.getInt("radius", 12),
                            spots(section.getConfigurationSection("residents"))));
                }
            }
        }
        ConfigurationSection townSection = config.getConfigurationSection("towns");
        if (townSection != null) {
            for (String id : townSection.getKeys(false)) {
                towns.put(Integer.parseInt(id), spots(townSection.getConfigurationSection(id)));
            }
        }
    }

    private static Map<String, Spot> spots(ConfigurationSection section) {
        Map<String, Spot> spots = new LinkedHashMap<>();
        if (section != null) {
            for (String id : section.getKeys(false)) {
                if (section.isConfigurationSection(id)) spots.put(id, Spot.load(section.getConfigurationSection(id)));
            }
        }
        return spots;
    }

    public @NotNull Map<String, Inn> inns() {
        return inns;
    }

    public @Nullable Inn innAt(@NotNull Location location) {
        for (Inn inn : inns.values()) {
            if (inn.center().distanceSquared(location) <= inn.radius() * inn.radius()) return inn;
        }
        return null;
    }

    public void setInn(@NotNull String id, @NotNull Location center, int radius) {
        Inn old = inns.get(id);
        inns.put(id, new Inn(id, Spot.of(center), radius, old == null ? new LinkedHashMap<>() : old.residents()));
        save();
    }

    public boolean removeInn(@NotNull String id) {
        boolean removed = inns.remove(id) != null;
        if (removed) save();
        return removed;
    }

    /** Places a resident in an inn, or takes them away with null. */
    public void setInnResident(@NotNull Inn inn, @NotNull String resident, @Nullable Location location) {
        if (location == null) {
            inn.residents().remove(resident);
        } else {
            inn.residents().put(resident, Spot.of(location));
        }
        save();
    }

    public @NotNull Map<Integer, Map<String, Spot>> towns() {
        return towns;
    }

    public @NotNull Map<String, Spot> town(int faction) {
        return towns.getOrDefault(faction, Map.of());
    }

    public void setTownResident(int faction, @NotNull String resident, @NotNull Location location) {
        towns.computeIfAbsent(faction, id -> new LinkedHashMap<>()).put(resident, Spot.of(location));
        save();
    }

    public boolean removeTownResident(int faction, @NotNull String resident) {
        Map<String, Spot> town = towns.get(faction);
        if (town == null || town.remove(resident) == null) return false;
        if (town.isEmpty()) towns.remove(faction);
        save();
        return true;
    }

    public void removeTown(int faction) {
        if (towns.remove(faction) != null) save();
    }

    private void save() {
        YamlConfiguration config = new YamlConfiguration();
        for (Inn inn : inns.values()) {
            ConfigurationSection section = config.createSection("inns." + inn.id());
            inn.center().save(section.createSection("center"));
            section.set("radius", inn.radius());
            inn.residents().forEach((id, spot) -> spot.save(section.createSection("residents." + id)));
        }
        towns.forEach((faction, residents) -> residents.forEach((id, spot) -> spot.save(config.createSection("towns." + faction + "." + id))));
        try {
            config.save(file);
        } catch (IOException e) {
            FLogger.ERROR.log("Could not save home/places.yml: " + e.getMessage());
        }
    }
}

package de.erethon.factions.war.entities.caravans;

import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.region.RoadMap;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * A caravan on the road as it is in the database.
 *
 * @param nodes its way, empty for caravans from before routes were planned automatically. Those have to start again
 */
record SavedCaravan(int startRegion, int endRegion, @NotNull List<RoadMap.Point> nodes, int currentNodeIndex, int supplies,
                    @NotNull Map<Resource, Integer> cargo, int senderFaction) {

    static @NotNull List<SavedCaravan> readAll(@NotNull ConfigurationSection config) {
        List<SavedCaravan> caravans = new ArrayList<>();
        ConfigurationSection active = config.getConfigurationSection("active");
        if (active == null) {
            return caravans;
        }
        for (String key : active.getKeys(false)) {
            ConfigurationSection section = active.getConfigurationSection(key);
            if (section != null) {
                caravans.add(read(section));
            }
        }
        return caravans;
    }

    private static SavedCaravan read(ConfigurationSection section) {
        Map<Resource, Integer> cargo = new EnumMap<>(Resource.class);
        ConfigurationSection stored = section.getConfigurationSection("cargo");
        if (stored != null) {
            for (String id : stored.getKeys(false)) {
                Resource resource = Resource.getById(id);
                if (resource != null) {
                    cargo.put(resource, stored.getInt(id));
                }
            }
        }
        List<RoadMap.Point> nodes = parseNodes(section.getString("nodes"));
        int index = nodes.isEmpty() ? 0 : Math.clamp(section.getInt("currentNodeIndex", 0), 0, nodes.size() - 1);
        return new SavedCaravan(section.getInt("startRegion", -1), section.getInt("endRegion", -1), nodes, index,
                section.getInt("supplies", 0), cargo, section.getInt("senderFaction", -1));
    }

    void write(@NotNull ConfigurationSection section) {
        section.set("startRegion", startRegion);
        section.set("endRegion", endRegion);
        section.set("nodes", String.join(";", nodes.stream().map(node -> node.x() + "," + node.z() + (node.road() ? ",road" : "")).toList()));
        section.set("currentNodeIndex", currentNodeIndex);
        section.set("supplies", supplies);
        section.set("senderFaction", senderFaction);
        cargo.forEach((resource, amount) -> section.set("cargo." + resource.getId(), amount));
    }

    private static List<RoadMap.Point> parseNodes(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<RoadMap.Point> nodes = new ArrayList<>();
        try {
            for (String node : raw.split(";")) {
                String[] parts = node.split(",");
                nodes.add(new RoadMap.Point(Integer.parseInt(parts[0].trim()), Integer.parseInt(parts[1].trim()), parts.length > 2));
            }
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
            return List.of();
        }
        return nodes;
    }
}

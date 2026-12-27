package de.erethon.factions.region.living;

import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * A group of enemies that can take over a region.
 *
 * @param enemies  mobs that fight at close range
 * @param archers  mobs that shoot, or more of the others if there are none
 * @param leaders  mobs a named leader can be
 * @param names    first names of leaders
 * @param epithets what they are called after it, such as "the Red"
 */
public record Theme(@NotNull String id, @NotNull LocalText name, int minLevel, int maxLevel, @NotNull List<String> enemies, @NotNull List<String> archers,
                    @NotNull List<String> leaders, @NotNull List<String> names, @NotNull List<LocalText> epithets) {

    static @NotNull Theme load(@NotNull String id, @NotNull ConfigurationSection config) {
        List<LocalText> epithets = new ArrayList<>();
        for (var entry : config.getMapList("epithets")) {
            Object en = entry.get("en");
            Object de = entry.get("de");
            if (en != null) epithets.add(new LocalText(en.toString(), de == null ? en.toString() : de.toString()));
        }
        int from = Math.max(1, config.getInt("minLevel", 1));
        return new Theme(id, LocalText.read(config.getConfigurationSection("name"), id), from, Math.max(from, config.getInt("maxLevel", 100)),
                List.copyOf(config.getStringList("enemies")), List.copyOf(config.getStringList("archers")), List.copyOf(config.getStringList("leaders")),
                List.copyOf(config.getStringList("names")), List.copyOf(epithets));
    }

    static void validate(@NotNull String id, @NotNull ConfigurationSection config, @NotNull List<String> problems) {
        String path = "themes." + id;
        if (!id.matches("[a-z][a-z0-9_-]{0,47}")) problems.add(path + " may only use small letters, digits, '_' and '-'.");
        LocalText.validate(config.getConfigurationSection("name"), path + ".name", problems);
        for (String key : List.of("enemies", "leaders", "names")) {
            if (config.getStringList(key).isEmpty()) problems.add(path + "." + key + " needs at least one entry.");
        }
        if (config.getMapList("epithets").isEmpty()) problems.add(path + ".epithets needs at least one entry.");
        for (var entry : config.getMapList("epithets")) {
            if (!(entry.get("en") instanceof String) || !(entry.get("de") instanceof String)) problems.add(path + ".epithets need a text in en and de.");
        }
        LivingConfig.integer(config, "minLevel", 1, 100, path + ".", problems);
        LivingConfig.integer(config, "maxLevel", 1, 100, path + ".", problems);
        if (config.getInt("minLevel") > config.getInt("maxLevel")) problems.add(path + " needs a maxLevel that is not below minLevel.");
    }

    public boolean fits(int level) {
        return level >= minLevel && level <= maxLevel;
    }

    /** How far a level is outside of what these enemies are made for. */
    int distance(int level) {
        return level < minLevel ? minLevel - level : Math.max(0, level - maxLevel);
    }

    static @NotNull String pick(@NotNull List<String> from, @NotNull Random random) {
        return from.get(random.nextInt(from.size()));
    }

    @NotNull String enemy(@NotNull Random random) {
        return pick(enemies, random);
    }

    @NotNull String archer(@NotNull Random random) {
        return pick(archers.isEmpty() ? enemies : archers, random);
    }
}

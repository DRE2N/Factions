package de.erethon.factions.region.living;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;

/**
 * One entry on the boards of an alliance. Everyone in it has the same ones for a day.
 *
 * @param minLevel the levels of the region, both 0 if it does not matter
 * @param region  where to go
 * @param recipe  the incident that waits there, empty for deliveries
 * @param site    the id of the place in the region
 * @param board   the board a delivery goes to, else empty
 * @param foreign whether the region belongs to another alliance
 * @param players how many it is made for
 */
public record Contract(@NotNull String id, int minLevel, int maxLevel, @NotNull Task task, int region, @NotNull String recipe, int site, @NotNull String board, boolean foreign,
                       int players, boolean solo, int minutes, @NotNull LocalText name, @NotNull LocalText reason) {

    public enum Task {
        HUNT, ESCORT, RESCUE, SCOUT, REPAIR, RECOVER, DEFEND, DELIVER;

        public @NotNull Component displayName() {
            return Component.translatable("factions.living.task." + name().toLowerCase(Locale.ROOT), NamedTextColor.GOLD);
        }
    }

    /** Whether someone of a level can do it without stronger company. */
    public boolean isInReach(int level, int reach) {
        return level + reach >= minLevel;
    }

    @NotNull Contract withId(@NotNull String id) {
        return new Contract(id, minLevel, maxLevel, task, region, recipe, site, board, foreign, players, solo, minutes, name, reason);
    }

    static @NotNull Contract load(@NotNull String id, @NotNull ConfigurationSection config) {
        return new Contract(id, config.getInt("minLevel"), config.getInt("maxLevel"), Task.valueOf(config.getString("task", "HUNT")), config.getInt("region"), config.getString("recipe", ""),
                config.getInt("site"), config.getString("board", ""), config.getBoolean("foreign"), config.getInt("players", 1), config.getBoolean("solo"), config.getInt("minutes", 10),
                LocalText.read(config.getConfigurationSection("name"), id), LocalText.read(config.getConfigurationSection("reason"), ""));
    }

    void save(@NotNull ConfigurationSection config) {
        config.set("minLevel", minLevel);
        config.set("maxLevel", maxLevel);
        config.set("task", task.name());
        config.set("region", region);
        config.set("recipe", recipe);
        config.set("site", site);
        config.set("board", board);
        config.set("foreign", foreign);
        config.set("players", players);
        config.set("solo", solo);
        config.set("minutes", minutes);
        config.set("name.en", name.en());
        config.set("name.de", name.de());
        config.set("reason.en", reason.en());
        config.set("reason.de", reason.de());
    }
}

package de.erethon.factions.recruitment;

import de.erethon.factions.util.FLogger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.Map;
import java.util.TreeMap;

/** Where the faction boards hang. Saved in {@code recruitment/boards.yml}. */
public final class BoardPlaces {

    /**
     * Posters on a wall, each one block wide and two high.
     *
     * @param x    block in the middle of the lowest posters, in their lower half
     * @param face side of the wall the posters hang on
     */
    public record Board(@NotNull String id, @NotNull String world, int x, int y, int z, @NotNull BlockFace face, int columns, int rows) {

        public int size() {
            return columns * rows;
        }

        public @Nullable World loadedWorld() {
            return Bukkit.getWorld(world);
        }

        /** Where the bottom centre of a poster touches the wall, looking away from it. Posters count from the top left. */
        public @NotNull Location poster(@Nullable World world, int slot) {
            int normalX = face.getModX();
            int normalZ = face.getModZ();
            int column = slot % columns - (columns - 1) / 2;
            int row = rows - 1 - slot / columns;
            float yaw = (float) Math.toDegrees(Math.atan2(-normalX, normalZ));
            return new Location(world, x + 0.5 + normalX * 0.5 + normalZ * column, y + row * 2, z + 0.5 + normalZ * 0.5 - normalX * column, yaw, 0);
        }
    }

    private final File file;
    private final Map<String, Board> boards = new TreeMap<>();

    public BoardPlaces(@NotNull File file) {
        this.file = file;
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        for (String id : config.getKeys(false)) {
            ConfigurationSection section = config.getConfigurationSection(id);
            if (section == null) continue;
            try {
                boards.put(id, new Board(id, section.getString("world", ""), section.getInt("x"), section.getInt("y"), section.getInt("z"),
                        BlockFace.valueOf(section.getString("face", "")), Math.max(1, section.getInt("columns")), Math.max(1, section.getInt("rows"))));
            } catch (IllegalArgumentException e) {
                FLogger.ERROR.log("recruitment/boards.yml: " + id + " has no valid face");
            }
        }
    }

    public @NotNull Collection<Board> all() {
        return boards.values();
    }

    public @NotNull Board set(@NotNull String id, @NotNull Block block, @NotNull BlockFace face, int columns, int rows) {
        Board board = new Board(id, block.getWorld().getName(), block.getX(), block.getY(), block.getZ(), face, columns, rows);
        boards.put(id, board);
        save();
        return board;
    }

    public boolean remove(@NotNull String id) {
        boolean removed = boards.remove(id) != null;
        if (removed) save();
        return removed;
    }

    private void save() {
        YamlConfiguration config = new YamlConfiguration();
        for (Board board : boards.values()) {
            ConfigurationSection section = config.createSection(board.id());
            section.set("world", board.world());
            section.set("x", board.x());
            section.set("y", board.y());
            section.set("z", board.z());
            section.set("face", board.face().name());
            section.set("columns", board.columns());
            section.set("rows", board.rows());
        }
        try {
            config.save(file);
        } catch (IOException e) {
            FLogger.ERROR.log("Could not save recruitment/boards.yml: " + e.getMessage());
        }
    }
}

package de.erethon.factions.war;

import com.fastasyncworldedit.core.FaweAPI;
import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.clipboard.io.BuiltInClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardWriter;
import com.sk89q.worldedit.function.operation.ForwardExtentCopy;
import com.sk89q.worldedit.function.operation.Operations;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.session.ClipboardHolder;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.util.FLogger;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * A plot in the capital that the alliance holding the imperial title may build in. When another alliance wins a
 * season, the old build is archived as a schematic and the plot is reset from the base schematic (if one is set).
 */
public final class WinnersQuarter {

    public enum Builders {
        /** Every member of the emperor's alliance. */
        MEMBERS,
        /** Only leaders and officers of the alliance's towns. */
        LEADERS
    }

    /**
     * @param baseSchematic file name in plugins/Factions/quarter/ that the plot is reset to for a new winner, saved with its
     *                      origin at the plot's lowest corner; blank keeps the old build in place
     */
    public record Settings(boolean enabled, @NotNull String world, @NotNull BlockVector3 min, @NotNull BlockVector3 max,
                           @NotNull Builders builders, @NotNull String baseSchematic) {

        public static @NotNull Settings disabled() {
            return new Settings(false, "world", BlockVector3.ZERO, BlockVector3.ZERO, Builders.MEMBERS, "");
        }

        public boolean contains(@NotNull Block block) {
            return enabled && block.getWorld().getName().equals(world)
                    && block.getX() >= min.x() && block.getX() <= max.x()
                    && block.getY() >= min.y() && block.getY() <= max.y()
                    && block.getZ() >= min.z() && block.getZ() <= max.z();
        }

        public static @NotNull Settings load(@NotNull ConfigurationSection config) {
            BlockVector3 a = vector(config.getConfigurationSection("pos1"));
            BlockVector3 b = vector(config.getConfigurationSection("pos2"));
            return new Settings(config.getBoolean("enabled", false), config.getString("world", "world"), a.getMinimum(b), a.getMaximum(b),
                    builders(config.getString("builders", "MEMBERS")), config.getString("baseSchematic", ""));
        }

        public static @NotNull List<String> validate(@NotNull ConfigurationSection config) {
            List<String> problems = new ArrayList<>();
            if (config.getString("world", "").isBlank()) problems.add("world is missing.");
            for (String pos : List.of("pos1", "pos2")) {
                ConfigurationSection section = config.getConfigurationSection(pos);
                if (section == null) {
                    problems.add(pos + " is missing (x, y, z).");
                    continue;
                }
                for (String axis : List.of("x", "y", "z")) {
                    if (!section.isInt(axis)) problems.add(pos + "." + axis + " must be a whole number.");
                }
            }
            if (problems.isEmpty()) {
                BlockVector3 size = vector(config.getConfigurationSection("pos2")).subtract(vector(config.getConfigurationSection("pos1"))).abs().add(1, 1, 1);
                if ((long) size.x() * size.y() * size.z() > 4_000_000L) {
                    problems.add("The plot is " + size.x() + "×" + size.y() + "×" + size.z() + " blocks; keep it under 4 million blocks so archiving stays fast.");
                }
            }
            if (builders(config.getString("builders", "MEMBERS")) == null) problems.add("builders must be MEMBERS or LEADERS.");
            String base = config.getString("baseSchematic", "");
            if (base.contains("/") || base.contains("\\") || base.contains("..")) problems.add("baseSchematic must be a plain file name in plugins/Factions/quarter/.");
            return problems;
        }

        private static @NotNull BlockVector3 vector(@Nullable ConfigurationSection section) {
            return section == null ? BlockVector3.ZERO : BlockVector3.at(section.getInt("x"), section.getInt("y"), section.getInt("z"));
        }

        private static Builders builders(@Nullable String name) {
            try {
                return Builders.valueOf(String.valueOf(name).toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    private final Factions plugin;
    private final File folder;
    private final File stateFile;
    private Settings settings = Settings.disabled();
    private int ownerId = -1;

    public WinnersQuarter(@NotNull Factions plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "quarter");
        this.stateFile = new File(folder, "state.yml");
        folder.mkdirs();
        ownerId = YamlConfiguration.loadConfiguration(stateFile).getInt("owner", -1);
    }

    public void setSettings(@NotNull Settings settings) {
        if (settings.builders() == null) {
            settings = new Settings(settings.enabled(), settings.world(), settings.min(), settings.max(), Builders.MEMBERS, settings.baseSchematic());
        }
        this.settings = settings;
    }

    public @NotNull Settings getSettings() {
        return settings;
    }

    public boolean contains(@NotNull Block block) {
        return settings.contains(block);
    }

    /** Whether the player may change blocks in the quarter. */
    public boolean mayBuild(@NotNull FPlayer player) {
        Alliance alliance = player.getAlliance();
        if (alliance == null || !alliance.isCurrentEmperor()) return false;
        if (settings.builders() == Builders.MEMBERS) return true;
        Faction faction = player.getFaction();
        return faction != null && faction.isPrivileged(player);
    }

    /** Called when a season ends. A new winner gets a fresh plot; the old build goes to the archive. */
    public void newWinner(@NotNull Alliance winner) {
        if (!settings.enabled() || winner.getId() == ownerId) return;
        Alliance previous = ownerId < 0 ? null : plugin.getAllianceCache().getById(ownerId);
        String previousName = previous == null ? "unowned" : previous.getName();
        ownerId = winner.getId();
        saveState();
        World world = Bukkit.getWorld(settings.world());
        if (world == null) {
            FLogger.WAR.log("Winner's quarter world " + settings.world() + " is not loaded; the plot was not archived.");
            return;
        }
        Settings current = settings;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            String stamp = new SimpleDateFormat("yyyy-MM-dd").format(new Date());
            File archive = new File(folder, "archive/" + stamp + "-" + previousName.replaceAll("[^A-Za-z0-9_-]", "_") + ".schem");
            if (archive(current, archive) && !current.baseSchematic().isBlank()) {
                reset(current, new File(folder, current.baseSchematic()));
            }
        });
    }

    private boolean archive(@NotNull Settings current, @NotNull File file) {
        file.getParentFile().mkdirs();
        CuboidRegion region = new CuboidRegion(FaweAPI.getWorld(current.world()), current.min(), current.max());
        BlockArrayClipboard clipboard = new BlockArrayClipboard(region);
        try (EditSession session = WorldEdit.getInstance().newEditSessionBuilder().world(FaweAPI.getWorld(current.world())).build()) {
            ForwardExtentCopy copy = new ForwardExtentCopy(session, region, clipboard, region.getMinimumPoint());
            copy.setCopyingEntities(false);
            Operations.complete(copy);
            try (ClipboardWriter writer = BuiltInClipboardFormat.SPONGE_V3_SCHEMATIC.getWriter(new FileOutputStream(file))) {
                writer.write(clipboard);
            }
            FLogger.WAR.log("Archived the winner's quarter to " + file.getName());
            return true;
        } catch (Exception e) {
            FLogger.ERROR.log("Could not archive the winner's quarter; the plot was not reset: " + e.getMessage());
            return false;
        }
    }

    private void reset(@NotNull Settings current, @NotNull File base) {
        if (!base.exists()) {
            FLogger.ERROR.log("Base schematic " + base.getName() + " for the winner's quarter does not exist; the plot was not reset.");
            return;
        }
        try {
            Clipboard clipboard = ClipboardFormats.findByFile(base).load(base);
            try (EditSession session = WorldEdit.getInstance().newEditSessionBuilder().world(FaweAPI.getWorld(current.world())).build()) {
                Operations.complete(new ClipboardHolder(clipboard).createPaste(session).to(current.min()).ignoreAirBlocks(false).build());
            }
            FLogger.WAR.log("Reset the winner's quarter from " + base.getName());
        } catch (Exception e) {
            FLogger.ERROR.log("Could not reset the winner's quarter: " + e.getMessage());
        }
    }

    private void saveState() {
        YamlConfiguration state = new YamlConfiguration();
        state.set("owner", ownerId);
        try {
            state.save(stateFile);
        } catch (IOException e) {
            FLogger.ERROR.log("Could not save quarter/state.yml: " + e.getMessage());
        }
    }
}

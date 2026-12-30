package de.erethon.factions.command;

import de.erethon.factions.Factions;
import de.erethon.factions.blocklog.BlockLogManager;
import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.command.logic.FCommandCache;
import de.erethon.factions.region.Region;
import de.erethon.factions.util.FLogger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;

import java.util.List;

/**
 * Command to show block log statistics.
 *
 * @author Malfrador
 */
public class BlockLogStatsCommand extends FCommand {

    public BlockLogStatsCommand() {
        setCommand("stats");
        setAliases("statistics");
        setMinMaxArgs(1, 99);
        setConsoleCommand(true);
        setPermission("factions.admin.blocklog.stats");
        setFUsage("/" + BlockLogCommand.LABEL + " " + getCommand() + " <region>");
        setDescription("Show block log statistics for a region");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        Region region = getRegion(args[1]);

        Factions plugin = Factions.getInstance();
        BlockLogManager blockLog = plugin.getBlockLogManager();
        sender.sendMessage(Component.text("Counting block changes...", NamedTextColor.YELLOW));
        // Takes seconds for a region with a lot of history.
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Component result;
            try {
                long count = blockLog.getBlockLogDAO().countRegionChanges(region.getId());
                result = Component.text("=== Block Log Stats: " + region.getName() + " ===", NamedTextColor.GOLD)
                        .appendNewline().append(Component.text("Total logged changes: " + count, NamedTextColor.YELLOW))
                        .appendNewline().append(Component.text("Unique block states (palette): " + blockLog.getPalette().size(), NamedTextColor.YELLOW));
            } catch (RuntimeException e) {
                FLogger.ERROR.log("Could not count the block changes of region " + region.getId() + ": " + e.getMessage());
                result = Component.text("Error counting block changes: " + e.getMessage(), NamedTextColor.RED);
            }
            Component message = result;
            Bukkit.getScheduler().runTask(plugin, () -> sender.sendMessage(message));
        });
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, String[] args) {
        if (args.length == 2) {
            return getTabRegions(args[1]);
        }
        return null;
    }
}


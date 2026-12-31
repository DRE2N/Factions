package de.erethon.factions.command;

import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.data.FMessage;
import org.bukkit.command.CommandSender;

import java.util.List;
import java.util.Set;

/**
 * @author Fyreum
 */
public class ReloadCommand extends FCommand {

    private final Set<String> parts = Set.of("all", "caches", "configs", "messages");

    public ReloadCommand() {
        setCommand("reload");
        setAliases("rl");
        setMinMaxArgs(1, 1);
        setConsoleCommand(true);
        setPermissionFromName();
        setFUsage(getCommand() + " [part]");
        setDescription("Lädt Teile des Plugins neu");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        String part = args[1].toLowerCase();
        assure(parts.contains(part));

        switch (part) {
            case "all" -> {
                sender.sendMessage(FMessage.CMD_RELOAD_ALL_START.message());
                long start = System.currentTimeMillis();

                plugin.onDisable();
                plugin.loadCore();

                long end = System.currentTimeMillis();
                sender.sendMessage(FMessage.CMD_RELOAD_ALL_END.message(String.valueOf(end - start)));
            }
            case "caches" -> {
                // Whoever is paying gets what it is for before everything is replaced
                plugin.getPayments().finish(10_000);
                // A regular save that is still running would write the old state over the new one later
                plugin.getPendingSaves().finish();
                plugin.getDatabaseManager().awaitFiles();
                plugin.initializeCaches();
                plugin.loadCaches();
                sender.sendMessage(FMessage.CMD_RELOAD_CACHES.message());
            }
            case "configs" -> {
                plugin.loadFLogger();
                plugin.loadConfigs();
                sender.sendMessage(FMessage.CMD_RELOAD_CONFIGS.message());
            }
            case "messages" -> {
                plugin.loadFMessages();
                sender.sendMessage(FMessage.CMD_RELOAD_MESSAGES.message());
            }
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, String[] args) {
        if (args.length == 2) {
            return getTabList(parts, args[1]);
        }
        return null;
    }
}

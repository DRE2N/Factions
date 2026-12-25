package de.erethon.factions.command;

import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.faction.FactionMenus;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Opens the searchable list of all factions. */
public class ListCommand extends FCommand {

    public ListCommand() {
        setCommand("list");
        setAliases("ls", "all");
        setMinMaxArgs(0, 1);
        setPlayerCommand(true);
        setPermissionFromName();
        setFUsage(getCommand() + " ([search])");
        setDescription("Zeigt alle Fraktionen an");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        FactionMenus.ListState state = FactionMenus.ListState.DEFAULT;
        if (args.length == 2) {
            state = new FactionMenus.ListState(args[1].strip(), null, FactionMenus.Status.ALL, FactionMenus.Sort.NAME, 0);
        }
        FactionMenus.get().showList((Player) sender, state);
    }
}

package de.erethon.factions.command;

import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.home.HomeDialogs;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Opens the window about resting, comfort and residents. */
public class HearthCommand extends FCommand {

    public HearthCommand() {
        setCommand("hearth");
        setMinMaxArgs(0, 0);
        setRegisterSeparately(true);
        setPermissionFromName();
        setFUsage(getCommand());
        setDescription("Shows how rested you are and who lives in your town");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        HomeDialogs.showHearth((Player) sender);
    }
}

package de.erethon.factions.command;

import de.erethon.factions.Factions;
import de.erethon.factions.command.logic.FCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/**
 * Opens the world-boss timetable dialog.
 */
public class TimetableCommand extends FCommand {

    public TimetableCommand() {
        setCommand("timetable");
        setAliases("metas");
        setMinMaxArgs(0, 0);
        setRegisterSeparately(true);
        setPermissionFromName();
        setFUsage(getCommand());
        setDescription("Shows the world boss timetable");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        Factions.get().getMetaScheduler().showTimetable((Player) sender);
    }
}

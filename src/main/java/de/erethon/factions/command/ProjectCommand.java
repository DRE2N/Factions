package de.erethon.factions.command;

import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.economy.project.ProjectDialogs;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Shows the projects of the towns of an alliance. Leaders and deputies start new ones here. */
public class ProjectCommand extends FCommand {

    public ProjectCommand() {
        setCommand("project");
        setAliases("projekt", "projects");
        setPermissionFromName();
        setPlayerCommand(true);
        setFUsage("project");
        setDescription("Zeigt die Projekte der Städte");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        ProjectDialogs.showAll((Player) sender);
    }
}

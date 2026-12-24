package de.erethon.factions.command;

import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.recruitment.RecruitmentDialogs;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Shows who asked to join the faction. */
public class RequestsCommand extends FCommand {

    public RequestsCommand() {
        setCommand("requests");
        setAliases("anfragen");
        setMinMaxArgs(0, 0);
        setPermissionFromName();
        setFUsage(getCommand());
        setDescription("Zeigt die Beitrittsanfragen an die Fraktion");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        RecruitmentDialogs.showRequests((Player) sender);
    }
}

package de.erethon.factions.command;

import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.recruitment.RecruitmentDialogs;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Opens the editor for the faction's poster on the faction boards. */
public class PosterCommand extends FCommand {

    public PosterCommand() {
        setCommand("poster");
        setMinMaxArgs(0, 0);
        setPermissionFromName();
        setFUsage(getCommand());
        setDescription("Bearbeitet den Aushang der Fraktion an den Anschlagtafeln");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        RecruitmentDialogs.showEditor((Player) sender);
    }
}

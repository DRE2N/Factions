package de.erethon.factions.command;

import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.command.logic.FCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * Without an argument, opens the alliance chooser for switching later on. With an alliance argument it
 * joins directly; the tutorial NPCs use this for the first choice. Both apply the same rules
 * (cooldown after an oath, recruit bonus).
 *
 * @author Fyreum
 */
public class AllianceChooseCommand extends FCommand {

    public AllianceChooseCommand() {
        setCommand("choose");
        setAliases("c");
        setMinMaxArgs(0, 1);
        setPermissionFromName();
        setFUsage(AllianceCommand.LABEL + " " + getCommand() + " (alliance)");
        setDescription("Wählt eine Allianz aus");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        assureSenderIsAPlayer(sender);
        Player player = (Player) sender;
        if (args.length < 2) {
            plugin.getAllianceChoice().showChooser(player);
            return;
        }
        Alliance alliance = getAlliance(args[1]);
        plugin.getAllianceChoice().choose(player, alliance);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, String[] args) {
        if (args.length == 2) {
            return getTabAlliances(args[1]);
        }
        return null;
    }
}

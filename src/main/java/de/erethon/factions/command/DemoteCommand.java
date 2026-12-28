package de.erethon.factions.command;

import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import org.bukkit.command.CommandSender;

import java.util.List;

/**
 * Demotes a mod to a normal member of their faction. Only the faction admin may do this.
 */
public class DemoteCommand extends FCommand {

    public DemoteCommand() {
        setCommand("demote");
        setMinMaxArgs(1, 1);
        setConsoleCommand(true);
        setPermissionFromName();
        setFUsage(getCommand() + " [player]");
        setDescription("Degradiert einen Moderator zum normalen Fraktionsmitglied");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        FPlayer fTarget = getFPlayerInFaction(args[1]);
        Faction faction = fTarget.getFaction();
        assureSenderHasAdminPerms(sender, faction);
        assure(!faction.isAdmin(fTarget) && faction.isMod(fTarget), FMessage.ERROR_TARGET_IS_NOT_MOD, fTarget.getLastName(), faction.getName());
        OfficerCommand.setMod(sender, faction, fTarget, false);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, String[] args) {
        return args.length == 2 ? getTabManagedMembers(sender, (faction, uuid) -> !faction.isAdmin(uuid) && faction.isMod(uuid), args[1]) : null;
    }
}

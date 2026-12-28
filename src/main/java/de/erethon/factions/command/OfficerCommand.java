package de.erethon.factions.command;

import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Promotes a member to a mod of their faction, or demotes them if they already are one. Only the faction admin may do this.
 */
public class OfficerCommand extends FCommand {

    public OfficerCommand() {
        setCommand("officer");
        setMinMaxArgs(1, 1);
        setConsoleCommand(true);
        setPermissionFromName();
        setFUsage(getCommand() + " [player]");
        setDescription("Befördert ein Fraktionsmitglied zum Moderator oder degradiert es wieder");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        FPlayer fTarget = getFPlayerInFaction(args[1]);
        Faction faction = fTarget.getFaction();
        assureSenderHasAdminPerms(sender, faction);
        assure(!faction.isAdmin(fTarget), FMessage.ERROR_TARGET_IS_ALREADY_ADMIN, fTarget.getLastName(), faction.getName());
        setMod(sender, faction, fTarget, !faction.isMod(fTarget));
    }

    /** Changes the rank and tells the faction, and the sender if they are not part of it. */
    static void setMod(@NotNull CommandSender sender, @NotNull Faction faction, @NotNull FPlayer fTarget, boolean mod) {
        if (mod) {
            faction.addMod(fTarget);
        } else {
            faction.removeMod(fTarget);
        }
        fTarget.updateDisplayNames();
        faction.sendMessage((mod ? FMessage.FACTION_INFO_NEW_MOD : FMessage.FACTION_INFO_MOD_DEMOTED).message(sender.getName(), fTarget.getLastName()));
        if (!(sender instanceof Player player) || !faction.isMember(player.getUniqueId())) {
            sender.sendMessage((mod ? FMessage.CMD_OFFICER_SUCCESS : FMessage.CMD_DEMOTE_SUCCESS).message(fTarget.getLastName(), faction.getName()));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, String[] args) {
        return args.length == 2 ? getTabManagedMembers(sender, (faction, uuid) -> !faction.isAdmin(uuid), args[1]) : null;
    }
}

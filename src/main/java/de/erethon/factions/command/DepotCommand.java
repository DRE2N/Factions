package de.erethon.factions.command;

import de.erethon.factions.buildpalette.BuildersDepotGUI;
import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.player.FPlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Opens the builder's depot, where members take building blocks from the town storage. */
public class DepotCommand extends FCommand {

    public DepotCommand() {
        setCommand("depot");
        setAliases("palette", "blocks");
        setPermissionFromName();
        setPlayerCommand(true);
        setFUsage("depot");
        setDescription("Takes building blocks from the town storage");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        FPlayer fPlayer = getFPlayer(sender);
        assurePlayerHasFaction(fPlayer);
        new BuildersDepotGUI((Player) sender, fPlayer.getFaction()).open();
    }
}

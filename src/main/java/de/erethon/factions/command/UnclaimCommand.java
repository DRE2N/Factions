package de.erethon.factions.command;

import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionClaims;
import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;

/**
 * @author Fyreum
 */
public class UnclaimCommand extends FCommand {

    public UnclaimCommand() {
        setCommand("unclaim");
        setMinMaxArgs(0, 1);
        setPermissionFromName();
        setFUsage(getCommand() + " ([region])");
        setDescription("Entfernt eine beanspruchte Region");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        FPlayer fPlayer = getFPlayerRaw(sender);
        getFaction(fPlayer);
        Region region = args.length == 2 ? getRegion(args[1]) : getRegion(fPlayer);
        Component problem = RegionClaims.getUnclaimProblem(fPlayer, region);
        if (problem != null) {
            sender.sendMessage(problem);
            return;
        }
        RegionClaims.unclaim(fPlayer, region);
    }
}

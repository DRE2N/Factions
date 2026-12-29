package de.erethon.factions.command;

import de.erethon.factions.war.hud.WarIcon;
import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionClaims;
import de.erethon.factions.region.WarRegion;
import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;

/**
 * @author Fyreum
 */
public class ClaimCommand extends FCommand {

    public ClaimCommand() {
        setCommand("claim");
        setMinMaxArgs(0, 1);
        setPermissionFromName();
        setFUsage(getCommand() + " ([region])");
        setDescription("Beansprucht eine Region");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        FPlayer fPlayer = getFPlayerRaw(sender);
        getFaction(fPlayer);
        Region region = args.length == 2 ? getRegion(args[1]) : getRegion(fPlayer);
        Component problem = RegionClaims.getClaimProblem(fPlayer, region);
        if (problem != null) {
            sender.sendMessage(problem);
            return;
        }
        RegionClaims.claim(fPlayer, region);
        if (region instanceof WarRegion) {
            plugin.getWarHud().answer(sender, WarIcon.FLAG, FMessage.WAR_OBJECTIVE_CLAIMED.message(region.getName()));
        }
    }
}

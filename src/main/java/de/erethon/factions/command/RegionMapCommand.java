package de.erethon.factions.command;

import de.erethon.bedrock.chat.MessageUtil;
import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionMap;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * Opens the map of the world, if the plugin that draws it is there.
 *
 * @author Malfrador
 */
public class RegionMapCommand extends FCommand {

    public RegionMapCommand() {
        setCommand("map");
        setAliases("m");
        setMinMaxArgs(0, 1);
        setConsoleCommand(false);
        setPermissionFromName();
        setFUsage(getCommand() + " [<region>]");
        setDescription("Zeigt die Karte aller Regionen");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        Player player = (Player) sender;
        boolean german = player.locale().getLanguage().equals("de");
        RegionMap map = Bukkit.getServicesManager().load(RegionMap.class);
        if (map == null) {
            MessageUtil.sendMessage(sender, german ? "&cDie Karte ist gerade nicht verfügbar." : "&cThe map is not available right now.");
            return;
        }
        boolean here = args.length < 2 || args[1].equalsIgnoreCase("here");
        Region region = here ? null : getRegionByIdOrName(args[1]);
        if (!here && region == null) {
            MessageUtil.sendMessage(sender, (german ? "&cRegion nicht gefunden: " : "&cRegion not found: ") + args[1]);
            return;
        }
        map.show(player, region);
    }

    private Region getRegionByIdOrName(String target) {
        try {
            return plugin.getRegionManager().getRegionById(Integer.parseInt(target));
        } catch (NumberFormatException ignored) {
            return plugin.getRegionManager().getRegionByName(target);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, String[] args) {
        return args.length == 2 ? getTabRegions(args[1]) : null;
    }
}

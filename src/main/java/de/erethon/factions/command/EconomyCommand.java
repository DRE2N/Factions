package de.erethon.factions.command;

import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.economy.gui.FactionEconomyUi;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public class EconomyCommand extends FCommand {

    public EconomyCommand() {
        setCommand("economy");
        setAliases("eco");
        setPermission("factions.economy");
        setMinMaxArgs(0, 1);
        setPlayerCommand(true);
        setFUsage("economy [full|war|front|chest|charter]");
        setDescription("Opens the faction ledger");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        Player player = (Player) sender;
        FPlayer fPlayer = getFPlayer(player);
        Faction faction = getFaction(fPlayer);
        if (args.length > 1 && args[1].equalsIgnoreCase("war")) {
            FactionEconomyUi.get().war().showLogistics(player, faction, 0, 0);
        } else if (args.length > 1 && args[1].equalsIgnoreCase("front")) {
            FactionEconomyUi.get().war().showFront(player, faction, 0, null);
        } else if (args.length > 1 && args[1].equalsIgnoreCase("chest")) {
            FactionEconomyUi.get().war().showChest(player, faction, 0, 0);
        } else if (args.length > 1 && args[1].equalsIgnoreCase("charter")) {
            de.erethon.factions.economy.gui.CharterDialog.show(player, faction);
        } else if (args.length > 1 && args[1].equalsIgnoreCase("full")) {
            FactionEconomyUi.get().showOverview(player, faction);
        } else if (plugin.getEconomyRules().memberView() && !faction.isPrivileged(fPlayer)) {
            de.erethon.factions.economy.gui.MemberEconomyDialog.show(player, faction);
        } else {
            FactionEconomyUi.get().showOverview(player, faction);
        }
    }
}

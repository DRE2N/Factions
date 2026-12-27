package de.erethon.factions.command;

import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.region.living.LivingDialogs;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Shows the contracts of the day from anywhere. */
public class ContractsCommand extends FCommand {

    public ContractsCommand() {
        setCommand("contracts");
        setAliases("auftraege", "aufträge");
        setMinMaxArgs(0, 0);
        setRegisterSeparately(true);
        setPermissionFromName();
        setFUsage(getCommand());
        setDescription("Zeigt die Aufträge des Tages");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        LivingDialogs.showContracts((Player) sender, null);
    }
}

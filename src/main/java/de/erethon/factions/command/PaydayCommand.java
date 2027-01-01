package de.erethon.factions.command;

import de.erethon.bedrock.chat.MessageUtil;
import de.erethon.factions.command.logic.FCommand;
import org.bukkit.command.CommandSender;

public class PaydayCommand extends FCommand {

    public PaydayCommand() {
        setCommand("payday");
        setDescription("Payday command for debugging mostly.");
        setUsage("/f payday");
        setAliases("pd");
        setConsoleCommand(true);
        setPermissionFromName();
    }
    @Override
    public void onExecute(CommandSender sender, String[] args) {
        if (plugin.getTaxManager().isRunning()) {
            MessageUtil.sendMessage(sender, "A payday is still running.");
            return;
        }
        MessageUtil.sendMessage(sender, "Payday time.");
        plugin.getTaxManager().taxFactions();
    }
}

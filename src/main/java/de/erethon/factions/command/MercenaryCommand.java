package de.erethon.factions.command;

import de.erethon.factions.Factions;
import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.war.landsturm.Mercenaries;
import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/**
 * Opens the mercenary contract dialog.
 */
public class MercenaryCommand extends FCommand {

    public MercenaryCommand() {
        setCommand("mercenary");
        setAliases("merc");
        setMinMaxArgs(0, 0);
        setRegisterSeparately(true);
        setPermissionFromName();
        setFUsage(getCommand());
        setDescription("Shows mercenary contracts for outnumbered alliances");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        Mercenaries mercenaries = Factions.get().getMercenaries();
        if (mercenaries == null || !mercenaries.isEnabled()) {
            sender.sendMessage(Component.translatable("factions.mercenary.disabled"));
            return;
        }
        mercenaries.showOffers((Player) sender);
    }
}

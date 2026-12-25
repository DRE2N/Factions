package de.erethon.factions.command;

import de.erethon.bedrock.chat.MessageUtil;
import de.erethon.bedrock.misc.JavaUtil;
import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.economy.FEconomy;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.faction.FactionMenus;
import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * @author Fyreum
 */
public class ShowCommand extends FCommand {

    public ShowCommand() {
        setCommand("show");
        setAliases("who", "info", "f");
        setMinMaxArgs(0, 1);
        setConsoleCommand(true);
        setPermissionFromName();
        setFUsage(getCommand() + " ([faction|player])");
        setDescription("Zeigt Informationen der Fraktion an");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        if (sender instanceof Player player) {
            if (args.length < 2 && getFPlayer(player).getFaction() == null) {
                // Without a faction of their own, players most likely look for one.
                FactionMenus.get().showList(player, FactionMenus.ListState.DEFAULT);
                return;
            }
            FactionMenus.get().showProfile(player, args.length == 2 ? getFaction(args[1]) : getFaction(getFPlayer(player)));
            return;
        }
        // The console has no windows and no faction of its own.
        assure(args.length == 2, FMessage.ERROR_SENDER_IS_NO_PLAYER);
        Faction faction = getFaction(args[1]);
        sender.sendMessage(Component.empty());
        MessageUtil.sendCenteredMessage(sender, FMessage.CMD_SHOW_HEADER.message(faction.getName(true)));
        MessageUtil.sendCenteredMessage(sender, FMessage.CMD_SHOW_SEPARATOR.message());
        sender.sendMessage(FMessage.CMD_SHOW_SHORT_NAME.message(faction.getDisplayShortName()));
        sender.sendMessage(FMessage.CMD_SHOW_LONG_NAME.message(faction.getDisplayLongName()));
        sender.sendMessage(FMessage.CMD_SHOW_DESCRIPTION.message(faction.getDisplayDescription()));
        sender.sendMessage(FMessage.CMD_SHOW_ALLIANCE.message(faction.getAlliance().getColoredName()));
        sender.sendMessage(FMessage.CMD_SHOW_LEVEL.message(plugin.getFactionTitles().faction(faction, locale(sender))));
        sender.sendMessage(FMessage.CMD_SHOW_MONEY.message(faction.getFAccount().getFormatted(faction.getFAccount().getBalance(FEconomy.TAX_CURRENCY)),
                faction.hasCurrentTaxDebt() ? " (" + faction.getFAccount().getFormatted(faction.getCurrentTaxDebt()) + ")" : ""));
        sender.sendMessage(FMessage.CMD_SHOW_CORE_REGION.message(Component.text(faction.getCoreRegion().getName())));
        sender.sendMessage(FMessage.CMD_SHOW_ADMIN.message(getDisplayName(faction, faction.getAdmin(), locale(sender))));
        sender.sendMessage(FMessage.CMD_SHOW_MEMBERS.message(faction.getMembers().size() + "/" + faction.getMaxMembers(), getMembersString(faction, locale(sender))));
    }

    private static Locale locale(CommandSender sender) {
        return sender instanceof Player player ? player.locale() : Locale.US;
    }

    private String getMembersString(Faction faction, Locale locale) {
        return JavaUtil.toString(faction.getMembers().stream().map(uuid -> getDisplayName(faction, uuid, locale)).toList());
    }


    private String getDisplayName(Faction faction, UUID uuid, Locale locale) {
        return (faction.isAdmin(uuid) || faction.isMod(uuid) ? plugin.getFactionTitles().rank(faction, uuid, locale) + " " : "") + plugin.getFPlayerCache().getLastKnownName(uuid);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, String[] args) {
        if (args.length == 2) {
            return getTabFactions(args[1]);
        }
        return null;
    }
}

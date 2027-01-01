package de.erethon.factions.command;

import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.faction.Faction;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * @author Fyreum
 */
public class AuthoriseCommand extends FCommand {

    public AuthoriseCommand() {
        setCommand("authorise");
        setMinMaxArgs(0, 2);
        setConsoleCommand(true);
        setPermissionFromName();
        setFUsage(getCommand() + " ([faction]) ([owner])");
        setDescription("Erlaubt einer Fraktion der eigenen Allianz, auf dem Gebiet der Fraktion zu bauen, oder nimmt es zurück");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        Faction owner = args.length == 3 ? getFaction(args[2]) : getFaction(getFPlayer(sender));
        if (args.length == 1) {
            list(sender, owner);
            return;
        }
        Faction builder = getFaction(args[1]);
        assure(builder != owner, FMessage.ERROR_CANNOT_AUTHORISE_SELF);
        assureSenderHasAdminPerms(sender, owner);
        if (!owner.isAuthorisedBuilder(builder)) {
            assureSameAlliance(owner, builder);
        }
        boolean added = owner.toggleAuthorisedBuilder(builder);
        if (!(sender instanceof Player) || getFPlayer(sender).getFaction() != owner) { // The faction is told anyway
            sender.sendMessage((added ? FMessage.CMD_AUTHORISE_ADDED : FMessage.CMD_AUTHORISE_REMOVED).message(builder.getDisplayShortName(), owner.getDisplayShortName()));
        }
    }

    private void list(CommandSender sender, Faction owner) {
        if (owner.getAuthorisedBuilders().isEmpty()) {
            sender.sendMessage(FMessage.CMD_AUTHORISE_LIST_EMPTY.message());
            return;
        }
        List<Component> names = owner.getAuthorisedBuilders().stream().sorted(Comparator.comparing(Faction::getName)).<Component>map(builder ->
                Component.text(builder.getName())
                        .hoverEvent(HoverEvent.showText(FMessage.CMD_AUTHORISE_LIST_REMOVE.message()))
                        .clickEvent(ClickEvent.suggestCommand("/f authorise " + builder.getName()))).toList();
        sender.sendMessage(FMessage.CMD_AUTHORISE_LIST.message(Component.join(JoinConfiguration.commas(true), names)));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, String[] args) {
        if (args.length == 3) {
            return getTabFactions(sender, args[2]);
        }
        if (args.length != 2) {
            return null;
        }
        Faction own = sender instanceof Player ? getFPlayer(sender).getFaction() : null;
        if (own == null) {
            return getTabFactions(args[1]);
        }
        List<Faction> builders = plugin.getFactionCache().getCache().values().stream().filter(faction -> faction != own
                && (Objects.equals(faction.getAlliance(), own.getAlliance()) || own.isAuthorisedBuilder(faction))).toList();
        return getTabList(builders, Faction::getName, args[1]);
    }
}

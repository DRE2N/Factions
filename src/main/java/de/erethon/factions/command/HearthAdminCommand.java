package de.erethon.factions.command;

import de.erethon.bedrock.chat.MessageUtil;
import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.home.HomePlaces;
import de.erethon.factions.home.HomePlaces.Inn;
import de.erethon.factions.home.HomePlaces.Spot;
import de.erethon.factions.home.HomeService;
import de.erethon.factions.player.FPlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** Sets up inns and the residents waiting in them. */
public class HearthAdminCommand extends FCommand {

    private static final List<String> ACTIONS = List.of("list", "inn", "removeinn", "place", "remove", "rescue", "forget");

    public HearthAdminCommand() {
        setCommand("hearthadmin");
        setMinMaxArgs(0, 3);
        setRegisterSeparately(true);
        setPermissionFromName();
        setFUsage(getCommand() + " [" + String.join("|", ACTIONS) + "] [...]");
        setDescription("Richtet Gasthäuser und ihre Bewohner ein");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        Player player = (Player) sender;
        HomeService service = plugin.getHomeService();
        HomePlaces places = service.getPlaces();
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "list";
        String id = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
        switch (action) {
            case "inn" -> {
                int radius = args.length > 3 ? radius(args[3]) : 12;
                if (!id.matches("[a-z0-9_]+") || radius < 2 || radius > 64) {
                    MessageUtil.sendMessage(sender, "<red>/hearthadmin inn <gray>ID [Radius von 2 bis 64]");
                    return;
                }
                places.setInn(id, player.getLocation(), radius);
                MessageUtil.sendMessage(sender, "<green>Das Gasthaus <gold>" + id + "</gold> reicht jetzt " + radius
                        + " Blöcke um dich herum. Zum Rasten braucht es noch ein brennendes Feuer.");
            }
            case "removeinn" -> MessageUtil.sendMessage(sender, places.removeInn(id) ? "<green>Gasthaus entfernt." : "<red>Dieses Gasthaus gibt es nicht.");
            case "place", "remove" -> {
                Inn inn = places.innAt(player.getLocation());
                if (inn == null) {
                    MessageUtil.sendMessage(sender, "<red>Hier ist kein Gasthaus.");
                } else if (action.equals("remove")) {
                    places.setInnResident(inn, id, null);
                    MessageUtil.sendMessage(sender, "<green><gold>" + id + "</gold> steht nicht mehr in " + inn.id() + ".");
                } else if (isResident(sender, service, id)) {
                    places.setInnResident(inn, id, player.getLocation());
                    MessageUtil.sendMessage(sender, "<green><gold>" + id + "</gold> steht jetzt hier. Nur wer den Bewohner gerettet hat, sieht ihn.");
                }
            }
            case "rescue", "forget" -> {
                if (!isResident(sender, service, id)) return;
                FPlayer target = args.length > 3 ? getFPlayer(args[3]) : getFPlayer(sender);
                boolean changed = action.equals("rescue") ? service.rescue(target, id) : target.removeRescuedResident(id);
                MessageUtil.sendMessage(sender, changed ? "<green>Erledigt für " + target.getLastName() + "."
                        : "<yellow>Bei " + target.getLastName() + " hat sich nichts geändert.");
            }
            default -> {
                MessageUtil.sendMessage(sender, "<gold>Gasthäuser: <gray>" + places.inns().size());
                for (Inn inn : places.inns().values()) {
                    MessageUtil.sendMessage(sender, "<yellow>" + inn.id() + "<gray>: " + describe(inn.center()) + ", Radius " + inn.radius()
                            + ", Bewohner: " + (inn.residents().isEmpty() ? "keine" : String.join(", ", inn.residents().keySet())));
                }
                MessageUtil.sendMessage(sender, "<gold>Städte mit Bewohnern: <gray>" + places.towns().size());
                places.towns().forEach((faction, residents) -> residents.forEach((resident, spot) ->
                        MessageUtil.sendMessage(sender, "<gray>Fraktion " + faction + ": <yellow>" + resident + "<gray>, " + describe(spot))));
                MessageUtil.sendMessage(sender, "<gold>Alle Bewohner: <gray>" + String.join(", ", service.getConfig().residents().keySet()));
            }
        }
    }

    private static boolean isResident(CommandSender sender, HomeService service, String id) {
        boolean known = service.getConfig().residents().containsKey(id);
        if (!known) {
            MessageUtil.sendMessage(sender, "<red>Diesen Bewohner gibt es nicht. Es gibt: <gray>" + String.join(", ", service.getConfig().residents().keySet()));
        }
        return known;
    }

    private static String describe(Spot spot) {
        return (int) Math.floor(spot.x()) + " " + (int) Math.floor(spot.y()) + " " + (int) Math.floor(spot.z());
    }

    private static int radius(String number) {
        try {
            return Integer.parseInt(number);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, String[] args) {
        HomeService service = plugin.getHomeService();
        Stream<String> options;
        if (args.length == 2) {
            options = ACTIONS.stream();
        } else if (args.length == 3) {
            options = switch (args[1].toLowerCase(Locale.ROOT)) {
                case "inn", "removeinn" -> service.getPlaces().inns().keySet().stream();
                case "place", "remove", "rescue", "forget" -> service.getConfig().residents().keySet().stream();
                default -> Stream.empty();
            };
        } else {
            return null;
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.filter(option -> option.startsWith(typed)).toList();
    }
}

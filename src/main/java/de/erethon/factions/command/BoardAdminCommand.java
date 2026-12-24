package de.erethon.factions.command;

import de.erethon.bedrock.chat.MessageUtil;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.recruitment.BoardPlaces;
import de.erethon.factions.recruitment.BoardPlaces.Board;
import de.erethon.factions.recruitment.RecruitmentService;
import org.bukkit.FluidCollisionMode;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** Hangs up the boards with the posters of the factions. */
public class BoardAdminCommand extends FCommand {

    private static final List<String> ACTIONS = List.of("list", "place", "remove");
    private static final int MAX_COLUMNS = 15;
    private static final int MAX_ROWS = 4;

    public BoardAdminCommand() {
        setCommand("boardadmin");
        setMinMaxArgs(0, 4);
        setRegisterSeparately(true);
        setPermissionFromName();
        setFUsage(getCommand() + " [" + String.join("|", ACTIONS) + "] [ID] [Spalten] [Reihen]");
        setDescription("Richtet die Anschlagtafeln der Fraktionen ein");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        RecruitmentService service = plugin.getRecruitmentService();
        BoardPlaces places = service.getPlaces();
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "list";
        String id = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
        switch (action) {
            case "place" -> {
                int columns = args.length > 3 ? number(args[3]) : 3;
                int rows = args.length > 4 ? number(args[4]) : 1;
                if (!id.matches("[a-z0-9_]+") || columns < 1 || columns > MAX_COLUMNS || rows < 1 || rows > MAX_ROWS) {
                    MessageUtil.sendMessage(sender, "<red>/boardadmin place <gray>ID [Spalten bis " + MAX_COLUMNS + "] [Reihen bis " + MAX_ROWS + "]");
                    return;
                }
                RayTraceResult hit = ((Player) sender).rayTraceBlocks(8, FluidCollisionMode.NEVER);
                if (hit == null || hit.getHitBlock() == null || hit.getHitBlockFace() == null || hit.getHitBlockFace().getModY() != 0) {
                    MessageUtil.sendMessage(sender, "<red>Schau die Wand an, an der die Aushänge hängen sollen: den Block unten in der Mitte.");
                    return;
                }
                Board board = places.set(id, hit.getHitBlock(), hit.getHitBlockFace(), columns, rows);
                service.refresh();
                MessageUtil.sendMessage(sender, "<green>Die Tafel <gold>" + id + "</gold> hängt. Sie ist " + columns + " Blöcke breit und " + rows * 2
                        + " hoch.");
                Alliance alliance = service.alliance(board);
                MessageUtil.sendMessage(sender, alliance == null
                        ? "<yellow>Die Region hier gehört zu keiner Allianz. Bis sie eine hat, bleibt die Tafel leer: /f region alliance"
                        : "<gray>Sie zeigt nur Fraktionen von <gold>" + alliance.getName() + "</gold>.");
            }
            case "remove" -> {
                boolean removed = places.remove(id);
                service.refresh();
                MessageUtil.sendMessage(sender, removed ? "<green>Tafel entfernt." : "<red>Diese Tafel gibt es nicht.");
            }
            default -> {
                MessageUtil.sendMessage(sender, "<gold>Anschlagtafeln: <gray>" + places.all().size());
                for (Board board : places.all()) {
                    Alliance alliance = service.alliance(board);
                    MessageUtil.sendMessage(sender, "<yellow>" + board.id() + "<gray>: " + board.x() + " " + board.y() + " " + board.z()
                            + ", Spalten: " + board.columns() + ", Reihen: " + board.rows()
                            + ", Allianz: " + (alliance == null ? "<red>keine" : alliance.getName()));
                }
            }
        }
    }

    private static int number(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, String[] args) {
        Stream<String> options;
        if (args.length == 2) {
            options = ACTIONS.stream();
        } else if (args.length == 3) {
            options = plugin.getRecruitmentService().getPlaces().all().stream().map(Board::id);
        } else {
            return null;
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.filter(option -> option.startsWith(typed)).toList();
    }
}

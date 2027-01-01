package de.erethon.factions.command;

import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.region.RegionLayout;
import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

public class RegionLayoutCommand extends FCommand {

    private static final String KEY = "factions.cmd.region.layout.";

    private final RegionLayout layout = new RegionLayout(plugin);

    public RegionLayoutCommand() {
        setCommand("layout");
        setMinMaxArgs(1, 3);
        setConsoleCommand(true);
        setPermissionFromName(RegionCommand.LABEL);
        setFUsage(RegionCommand.LABEL + " " + getCommand() + " [file.csv|undo] ([provisional]) ([confirm])");
        setDescription("Legt nach einer Tabelle im Ordner des Plugins fest, welche Regionen PvE und welche beanspruchbar sind");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        if (layout.isRunning()) {
            tell(sender, "running");
            return;
        }
        if (args[1].equalsIgnoreCase("undo")) {
            layout.undo(claimed -> {
                if (claimed == null) {
                    tell(sender, "nothingToUndo");
                    return;
                }
                tell(sender, "undone");
                tellClaimed(sender, claimed);
            });
            return;
        }
        File file = new File(plugin.getDataFolder(), new File(args[1]).getName());
        if (!file.isFile()) {
            tell(sender, "fileNotFound", file.getName());
            return;
        }
        List<String> options = Arrays.asList(args).subList(2, args.length).stream().map(option -> option.toLowerCase(Locale.ROOT)).toList();
        if (!List.of("provisional", "confirm").containsAll(options)) {
            displayHelp(sender);
            return;
        }
        RegionLayout.Plan plan;
        try {
            plan = layout.plan(Files.readAllLines(file.toPath()), options.contains("provisional"));
        } catch (IOException e) {
            tell(sender, "notReadable", e.getMessage());
            return;
        } catch (IllegalArgumentException e) {
            tell(sender, "columnMissing", e.getMessage());
            return;
        }
        if (options.contains("confirm") && !plan.changes().isEmpty()) {
            tell(sender, "started", String.valueOf(plan.changes().size()));
            layout.apply(plan.changes(), claimed -> {
                tell(sender, "done");
                tellClaimed(sender, claimed);
            });
            return;
        }
        preview(sender, plan);
        if (!plan.changes().isEmpty()) {
            tell(sender, "confirm", "/f region layout " + file.getName() + (options.contains("provisional") ? " provisional" : "") + " confirm");
        }
    }

    private void preview(CommandSender sender, RegionLayout.Plan plan) {
        tell(sender, "header", String.valueOf(plan.changes().size()));
        plan.roles().forEach((role, count) -> tell(sender, "role." + role, String.valueOf(count)));
        plan.untouched().forEach((reason, regions) -> tell(sender, "untouched." + reason.name().toLowerCase(Locale.ROOT),
                String.valueOf(regions.size()), String.join(", ", regions)));
    }

    private void tellClaimed(CommandSender sender, Collection<String> claimed) {
        if (!claimed.isEmpty()) {
            tell(sender, "untouched.owned", String.valueOf(claimed.size()), String.join(", ", claimed));
        }
    }

    private static void tell(CommandSender sender, String key, String... args) {
        sender.sendMessage(Component.translatable(KEY + key, Arrays.stream(args).map(Component::text).toList()));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, String[] args) {
        if (args.length > 2) {
            return getTabList(List.of("provisional", "confirm"), args[args.length - 1]);
        }
        List<String> files = new ArrayList<>(List.of("undo"));
        String[] tables = plugin.getDataFolder().list((dir, name) -> name.endsWith(".csv"));
        if (tables != null) {
            files.addAll(List.of(tables));
        }
        return getTabList(files, args[1]);
    }
}

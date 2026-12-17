package de.erethon.factions.command;

import de.erethon.bedrock.chat.MessageUtil;
import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.deadlands.Brazier;
import de.erethon.factions.region.deadlands.DeadLandsRegion;
import de.erethon.factions.region.deadlands.DeadLandsService;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.stream.Stream;

/**
 * Sets up the Dead Lands region the sender stands in. Braziers and the source are the block the sender looks at.
 */
public class RegionDeadLandsCommand extends FCommand {

    private static final int LOOK_RANGE = 8;
    private static final List<String> ACTIONS = List.of("info", "brazier", "source", "fog", "warmth", "cleared", "required", "sourcetime", "clear", "creep", "rescan");

    public RegionDeadLandsCommand() {
        setCommand("deadlands");
        setAliases("dl");
        setMinMaxArgs(0, 4);
        setPermissionFromName(RegionCommand.LABEL);
        setFUsage(RegionCommand.LABEL + " " + getCommand() + " [" + String.join("|", ACTIONS) + "] [...]");
        setDescription("Richtet die toten Lande ein, in denen du stehst");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        Region current = getRegion(getFPlayerRaw(sender));
        assure(current instanceof DeadLandsRegion, FMessage.ERROR_REGION_IS_NOT_DEAD_LANDS);
        DeadLandsRegion region = (DeadLandsRegion) current;
        Player player = (Player) sender;
        DeadLandsService service = plugin.getDeadLandsService();
        String action = args.length > 1 ? args[1].toLowerCase() : "info";
        String value = args.length > 2 ? args[2].toLowerCase() : "";
        switch (action) {
            case "info" -> showInfo(sender, region);
            case "brazier" -> brazier(player, region, service, value, args);
            case "source" -> source(player, region, value);
            case "fog" -> fog(sender, region, value, args);
            case "warmth" -> {
                Integer seconds = number(sender, args, 2, 10, 3600);
                if (seconds != null) {
                    region.setWarmthSeconds(seconds);
                    done(sender, region, "Die Wärme reicht jetzt " + seconds + " Sekunden.");
                }
            }
            case "cleared" -> {
                Integer minutes = number(sender, args, 2, 1, 10080);
                if (minutes != null) {
                    region.setClearedMinutes(minutes);
                    done(sender, region, "Nach dem Sieg bleibt die Region jetzt " + minutes + " Minuten frei.");
                }
            }
            case "required" -> {
                Integer amount = value.equals("auto") ? Integer.valueOf(-1) : number(sender, args, 2, 0, 100);
                if (amount != null) {
                    region.setRequiredBraziers(amount);
                    done(sender, region, "Für die Quelle müssen jetzt " + region.getRequiredBraziers() + " Feuerschalen brennen.");
                }
            }
            case "sourcetime" -> {
                Integer seconds = number(sender, args, 2, 1, 3600);
                if (seconds != null) {
                    region.setSourceSeconds(seconds);
                    done(sender, region, "Ein einzelner Spieler braucht jetzt " + seconds + " Sekunden für die Quelle. Zu mehreren geht es schneller.");
                }
            }
            case "clear" -> {
                service.clear(region);
                done(sender, region, "Die Region ist für " + region.getClearedMinutes() + " Minuten frei.");
            }
            case "creep" -> {
                service.creepBack(region);
                done(sender, region, "Der Nebel kriecht zurück. Das dauert einige Minuten.");
            }
            case "rescan" -> {
                region.rescanTerrain();
                done(sender, region, "Das Gelände wird neu vermessen.");
            }
            default -> displayHelp(sender);
        }
    }

    private void brazier(Player player, DeadLandsRegion region, DeadLandsService service, String action, String[] args) {
        Block block = player.getTargetBlockExact(LOOK_RANGE);
        Brazier brazier = block == null ? null : find(region, block);
        switch (action) {
            case "add" -> {
                if (!isUsable(player, region, block)) {
                    return;
                }
                if (brazier != null || isSource(region, block)) {
                    MessageUtil.sendMessage(player, "<red>Dieser Block ist schon eine Feuerschale oder die Quelle.");
                    return;
                }
                Integer radius = args.length > 3 ? number(player, args, 3, 6, 64) : Integer.valueOf(Brazier.DEFAULT_RADIUS);
                if (radius != null) {
                    region.getBraziers().add(new Brazier(block.getX(), block.getY(), block.getZ(), radius, Brazier.DEFAULT_BURN_SECONDS));
                    region.bumpLook();
                    done(player, region, "Feuerschale gesetzt. Ihr Licht reicht " + radius + " Blöcke weit.");
                }
            }
            case "list" -> {
                MessageUtil.sendMessage(player, "<gold>Feuerschalen: <white>" + region.getBraziers().size());
                for (Brazier b : region.getBraziers()) {
                    MessageUtil.sendMessage(player, "<gray>- <white>" + b.getX() + " " + b.getY() + " " + b.getZ() + "<gray>, Radius " + b.getRadius()
                            + ", Brenndauer " + b.getBurnSeconds() + " s, " + (b.isBurning() ? "<gold>brennt noch " + b.remainingSeconds() + " s" : "aus"));
                }
            }
            case "remove", "radius", "burn", "light", "douse" -> {
                if (brazier == null) {
                    MessageUtil.sendMessage(player, "<red>Schau eine Feuerschale an.");
                    return;
                }
                switch (action) {
                    case "remove" -> {
                        service.douse(region, brazier);
                        region.getBraziers().remove(brazier);
                        region.bumpLook();
                        done(player, region, "Feuerschale entfernt. Der Block bleibt stehen.");
                    }
                    case "radius" -> {
                        Integer radius = number(player, args, 3, 6, 64);
                        if (radius != null) {
                            brazier.setRadius(radius);
                            region.bumpLook();
                            done(player, region, "Das Licht reicht jetzt " + radius + " Blöcke weit.");
                        }
                    }
                    case "burn" -> {
                        Integer seconds = number(player, args, 3, 10, 86400);
                        if (seconds != null) {
                            brazier.setBurnSeconds(seconds);
                            done(player, region, "Die Feuerschale brennt jetzt " + seconds + " Sekunden.");
                        }
                    }
                    case "light" -> service.ignite(region, brazier);
                    default -> service.douse(region, brazier);
                }
            }
            default -> MessageUtil.sendMessage(player, "<red>/f region deadlands brazier [add|remove|list|radius|burn|light|douse] [Wert]");
        }
    }

    private void source(Player player, DeadLandsRegion region, String action) {
        if (action.equals("remove")) {
            region.setSource(null);
            done(player, region, "Quelle entfernt.");
            return;
        }
        if (!action.equals("set")) {
            MessageUtil.sendMessage(player, "<red>/f region deadlands source [set|remove]");
            return;
        }
        Block block = player.getTargetBlockExact(LOOK_RANGE);
        if (!isUsable(player, region, block)) {
            return;
        }
        if (find(region, block) != null) {
            MessageUtil.sendMessage(player, "<red>Dieser Block ist schon eine Feuerschale.");
            return;
        }
        region.setSource(block.getLocation().toVector());
        done(player, region, "Quelle gesetzt. Es müssen " + region.getRequiredBraziers() + " Feuerschalen brennen, bevor man sie zerstören kann.");
    }

    private void fog(CommandSender sender, DeadLandsRegion region, String action, String[] args) {
        switch (action) {
            case "thickness" -> {
                Integer thickness = number(sender, args, 3, 2, 128);
                if (thickness != null) {
                    region.setFogThickness(thickness);
                    done(sender, region, "Der Nebel folgt dem Gelände und steht " + thickness + " Blöcke über dem Talboden.");
                }
            }
            case "height" -> {
                Integer height = args.length > 3 ? number(sender, args, 3, -64, 1000) : Integer.valueOf(((Player) sender).getLocation().getBlockY());
                if (height != null) {
                    region.setFixedFogTop(height);
                    done(sender, region, "Der Nebel steht jetzt überall bis Höhe " + height + ".");
                }
            }
            case "auto" -> {
                region.setFogThickness(region.getFogThickness());
                done(sender, region, "Der Nebel folgt wieder dem Gelände.");
            }
            default -> MessageUtil.sendMessage(sender, "<red>/f region deadlands fog [thickness|height|auto] [Wert]");
        }
    }

    private void showInfo(CommandSender sender, DeadLandsRegion region) {
        Vector source = region.getSource();
        boolean fixed = region.getFixedFogTop() != DeadLandsRegion.NO_TERRAIN;
        long left = Math.max(0, region.getClearedUntil() - System.currentTimeMillis()) / 60_000;
        MessageUtil.sendMessage(sender, "<dark_aqua>" + region.getName(true));
        info(sender, "Zustand", region.isCleared() ? "frei, noch " + left + " Minuten" : "im Nebel");
        info(sender, "Feuerschalen", region.countBurningBraziers() + " von " + region.getBraziers().size() + " brennen");
        info(sender, "Quelle", source == null ? "nicht gesetzt" : source.getBlockX() + " " + source.getBlockY() + " " + source.getBlockZ()
                + ", braucht " + region.getRequiredBraziers() + " brennende Feuerschalen");
        info(sender, "Nebel", fixed ? "überall bis Höhe " + region.getFixedFogTop() : region.getFogThickness() + " Blöcke über dem Talboden");
        info(sender, "Wärme", region.getWarmthSeconds() + " Sekunden");
        info(sender, "Frei nach Sieg", region.getClearedMinutes() + " Minuten");
    }

    private static void info(CommandSender sender, String label, String value) {
        MessageUtil.sendMessage(sender, "<gray>" + label + ": <white>" + value);
    }

    private static void done(CommandSender sender, DeadLandsRegion region, String message) {
        region.saveData();
        MessageUtil.sendMessage(sender, "<green>" + message);
    }

    private boolean isUsable(Player player, DeadLandsRegion region, @Nullable Block block) {
        if (block == null) {
            MessageUtil.sendMessage(player, "<red>Schau einen Block an.");
            return false;
        }
        if (plugin.getRegionManager().getRegionByLocation(block.getLocation()) != region) {
            MessageUtil.sendMessage(player, "<red>Dieser Block liegt außerhalb der Region.");
            return false;
        }
        return true;
    }

    private static @Nullable Brazier find(DeadLandsRegion region, Block block) {
        Vector position = block.getLocation().toVector();
        return region.getBraziers().stream().filter(b -> b.isAt(position)).findFirst().orElse(null);
    }

    private static boolean isSource(DeadLandsRegion region, Block block) {
        return block.getLocation().toVector().equals(region.getSource());
    }

    /** @return the number, or null after telling the sender what is wrong */
    private static @Nullable Integer number(CommandSender sender, String[] args, int index, int min, int max) {
        try {
            int number = Integer.parseInt(args[index]);
            if (number >= min && number <= max) {
                return number;
            }
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException ignored) {
        }
        MessageUtil.sendMessage(sender, "<red>Bitte gib eine Zahl von " + min + " bis " + max + " an.");
        return null;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, String[] args) {
        Stream<String> options = switch (args.length) {
            case 2 -> ACTIONS.stream();
            case 3 -> switch (args[1].toLowerCase()) {
                case "brazier" -> Stream.of("add", "remove", "list", "radius", "burn", "light", "douse");
                case "source" -> Stream.of("set", "remove");
                case "fog" -> Stream.of("thickness", "height", "auto");
                case "required" -> Stream.of("auto");
                default -> Stream.empty();
            };
            default -> Stream.empty();
        };
        return options.filter(option -> option.startsWith(args[args.length - 1].toLowerCase())).toList();
    }
}

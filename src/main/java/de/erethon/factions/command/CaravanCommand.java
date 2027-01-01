package de.erethon.factions.command;

import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RoadMap;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.util.FPermissionUtil;
import de.erethon.factions.util.Visuals;
import de.erethon.factions.war.entities.caravans.ActiveCaravanRoute;
import de.erethon.factions.war.entities.caravans.CaravanRoute;
import de.erethon.factions.war.entities.caravans.CaravanRouting;
import de.erethon.factions.war.entities.caravans.SupplyRoute;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public class CaravanCommand extends FCommand {

    private static final List<String> SUBCOMMANDS = List.of("spawn", "deliver", "show", "list");
    private static final int DEFAULT_SUPPLIES = 5;
    private static final int SHOW_SECONDS = 10;
    /** Players do not see particles further away. */
    private static final int SHOW_RADIUS = 64;
    /** Longer lines would run through hills. */
    private static final double LINE_LENGTH = 4;

    public CaravanCommand() {
        setCommand("caravan");
        setAliases("caravans");
        setMinMaxArgs(0, Integer.MAX_VALUE);
        setPermissionFromName();
        setFUsage(getCommand() + " [spawn|deliver|show] [from] [to] [supplies] | list");
        setDescription("Admin commands for war supply caravans");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        assure(FPermissionUtil.isBypass(sender), FMessage.ERROR_NO_PERMISSION);
        CaravanRouting routing = plugin.getWar().getCaravanRouting();
        if (routing == null) {
            sender.sendMessage(Component.text("Caravan routing is not initialized. Check that a capital region exists and war loaded cleanly."));
            return;
        }
        String sub = args.length >= 2 ? args[1].toLowerCase() : "list";
        if (sub.equals("list")) {
            listCaravans(sender, routing);
            return;
        }
        if (!SUBCOMMANDS.contains(sub) || args.length < 4) {
            displayHelp(sender);
            return;
        }
        Region start = getRegion(args[2]);
        Region destination = getRegion(args[3]);
        assure(destination instanceof WarRegion, FMessage.ERROR_REGION_IS_NOT_A_WARZONE);
        WarRegion end = (WarRegion) destination;
        int supplies = args.length >= 5 ? parseInt(args[4]) : DEFAULT_SUPPLIES;
        if (sub.equals("deliver")) {
            routing.onCaravanArrived(new ActiveCaravanRoute(new CaravanRoute(start, end, List.of()), supplies, Map.of(), -1));
            sender.sendMessage(Component.text("Delivered " + supplies + " repair supplies immediately."));
            return;
        }
        SupplyRoute found = routing.findRoute(start, end);
        CaravanRoute route = found.route();
        if (route == null) {
            sender.sendMessage(Component.text(switch (found.status()) {
                case SEARCHING -> "The route is still being planned. Try again in a moment.";
                case UNAVAILABLE -> "There is no road map to plan the route with. Check that Atlas runs and has scanned the world.";
                default -> "There is no way from " + start.getName() + " to " + end.getName() + ".";
            }));
        } else if (sub.equals("spawn")) {
            routing.startRoute(new ActiveCaravanRoute(route, supplies, Map.of(), -1), true);
            sender.sendMessage(Component.text("Started a caravan with " + supplies + " supplies on a route of " + route.nodes().size() + " nodes."));
        } else if (sender instanceof Player player) {
            show(player, route);
        } else {
            sender.sendMessage(Component.text("Only players can show caravan routes."));
        }
    }

    private void listCaravans(CommandSender sender, CaravanRouting routing) {
        if (routing.getActiveRoutes().isEmpty()) {
            sender.sendMessage(Component.text("No caravans are on the road."));
            return;
        }
        for (ActiveCaravanRoute caravan : routing.getActiveRoutes()) {
            CaravanRoute route = caravan.route();
            RoadMap.Point place = routing.getPlace(caravan);
            String where = place == null ? "waiting for a route"
                    : "at " + place.x() + ", " + place.z() + " (node " + (caravan.currentNodeIndex() + 1) + "/" + route.nodes().size() + ")";
            Component line = Component.text(route.start().getName() + " -> " + route.end().getName() + ": " + where
                    + ", supplies " + caravan.supplies() + ", cargo " + CaravanRouting.describeCargo(caravan.cargo()));
            if (place != null && sender instanceof Player) {
                line = line.hoverEvent(Component.text("Click to teleport to this caravan")).clickEvent(click(player -> teleport(player, routing, caravan)))
                        .append(Component.text(" [Show route]", NamedTextColor.GOLD).hoverEvent(Component.text("Click to see the route around you"))
                                .clickEvent(click(player -> show(player, route))));
            }
            sender.sendMessage(line);
        }
    }

    private static ClickEvent click(Consumer<Player> action) {
        return ClickEvent.callback(audience -> {
            if (audience instanceof Player player && FPermissionUtil.isBypass(player)) {
                action.accept(player);
            }
        }, ClickCallback.Options.builder().uses(ClickCallback.UNLIMITED_USES).build());
    }

    private void teleport(Player player, CaravanRouting routing, ActiveCaravanRoute caravan) {
        RoadMap.Point place = routing.getActiveRoutes().contains(caravan) ? routing.getPlace(caravan) : null;
        if (place == null) {
            player.sendMessage(Component.text("This caravan is not on the road any more."));
            return;
        }
        World world = caravan.route().start().getWorld();
        world.getChunkAtAsync(place.x() >> 4, place.z() >> 4).thenAccept(chunk -> {
            int y = world.getHighestBlockYAt(place.x(), place.z(), HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1;
            Location look = player.getLocation();
            player.teleportAsync(new Location(world, place.x() + 0.5, y, place.z() + 0.5, look.getYaw(), look.getPitch()));
        });
    }

    private void show(Player player, CaravanRoute route) {
        showRoute(player, route);
        player.sendMessage(Component.text("Showing the route of " + route.nodes().size() + " nodes around you for " + SHOW_SECONDS + " seconds."));
    }

    private void showRoute(Player player, CaravanRoute route) {
        new BukkitRunnable() {
            private int seconds;

            @Override
            public void run() {
                if (!player.isOnline() || ++seconds > SHOW_SECONDS) {
                    cancel();
                    return;
                }
                drawRoute(player, route);
            }
        }.runTaskTimer(plugin, 0, 20);
    }

    private void drawRoute(Player player, CaravanRoute route) {
        World world = route.start().getWorld();
        if (!player.getWorld().equals(world)) {
            return;
        }
        List<RoadMap.Point> nodes = route.nodes();
        if (!Visuals.wantsParticles(player)) {
            drawLines(player, world, nodes);
            return;
        }
        for (int i = 0; i < nodes.size(); i++) {
            RoadMap.Point node = nodes.get(i), next = nodes.get(Math.min(i + 1, nodes.size() - 1));
            draw(player, world, node.x(), node.z(), 8);
            int steps = (int) Math.ceil(Math.hypot(next.x() - node.x(), next.z() - node.z()));
            for (int step = 1; step < steps; step++) {
                double along = step / (double) steps;
                draw(player, world, node.x() + (next.x() - node.x()) * along, node.z() + (next.z() - node.z()) * along, 1);
            }
        }
    }

    /** A line over the ground, and a post at every node. */
    private void drawLines(Player player, World world, List<RoadMap.Point> nodes) {
        List<Vector[]> lines = new ArrayList<>();
        for (int i = 0; i < nodes.size(); i++) {
            RoadMap.Point node = nodes.get(i), next = nodes.get(Math.min(i + 1, nodes.size() - 1));
            Location last = spot(player, world, node.x(), node.z());
            if (last != null) {
                lines.add(new Vector[]{last.toVector(), last.toVector().add(new Vector(0, 1.5, 0))});
            }
            int pieces = (int) Math.ceil(Math.hypot(next.x() - node.x(), next.z() - node.z()) / LINE_LENGTH);
            for (int piece = 1; piece <= pieces; piece++) {
                double along = piece / (double) pieces;
                Location here = spot(player, world, node.x() + (next.x() - node.x()) * along, node.z() + (next.z() - node.z()) * along);
                if (last != null && here != null) {
                    lines.add(new Vector[]{last.toVector(), here.toVector()});
                }
                last = here;
            }
        }
        Visuals.lines(player, "caravan", lines, Material.LIME_CONCRETE, 0.12f, 30);
    }

    private void draw(Player player, World world, double x, double z, int count) {
        Location spot = spot(player, world, x, z);
        if (spot == null) {
            return;
        }
        double spread = count > 1 ? 0.4 : 0;
        player.spawnParticle(Particle.HAPPY_VILLAGER, spot, count, spread, spread / 2, spread, 0);
    }

    /** Right above the ground, or null if it is too far away. */
    private Location spot(Player player, World world, double x, double z) {
        Location location = player.getLocation();
        int blockX = (int) Math.floor(x), blockZ = (int) Math.floor(z);
        if (Math.hypot(x - location.getX(), z - location.getZ()) > SHOW_RADIUS || !world.isChunkLoaded(blockX >> 4, blockZ >> 4)) {
            return null;
        }
        return new Location(world, x + 0.5, world.getHighestBlockYAt(blockX, blockZ, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1.2, z + 0.5);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, String[] args) {
        if (args.length == 2) {
            return getTabList(SUBCOMMANDS, args[1]);
        }
        if ((args.length == 3 || args.length == 4) && !"list".equalsIgnoreCase(args[1])) {
            return sender instanceof Player player ? getTabRegions(player, args[args.length - 1]) : getTabRegions(args[args.length - 1]);
        }
        return null;
    }
}

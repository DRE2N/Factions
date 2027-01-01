package de.erethon.factions.command;

import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionStructure;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.war.RegionalWarTracker;
import de.erethon.factions.war.WarObjectiveTier;
import de.erethon.factions.war.structure.CrystalWarStructure;
import de.erethon.factions.war.structure.GateWarStructure;
import de.erethon.factions.war.structure.OccupyWarStructure;
import de.erethon.factions.war.structure.ResourceStructure;
import de.erethon.factions.war.structure.WarCastleStructure;
import de.erethon.factions.war.structure.WarStructure;
import io.papermc.paper.math.Position;
import net.kyori.adventure.text.Component;
import de.erethon.factions.util.Visuals;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Everything the team needs to turn a region into a war objective: stand there and say what it is.
 * Without arguments, it tells what is still missing.
 */
@SuppressWarnings("UnstableApiUsage")
public class WarSetupCommand extends FCommand {

    private static final Map<String, WarObjectiveTier> TIERS = Map.of("camp", WarObjectiveTier.CAMP, "tower", WarObjectiveTier.TOWER,
            "castle", WarObjectiveTier.CASTLE, "anchor", WarObjectiveTier.FORTRESS, "theanor", WarObjectiveTier.CAPITAL);
    private static final List<String> PARTS = List.of("camp", "tower", "castle", "anchor", "theanor", "circle", "gate", "walls", "crystal",
            "waypoint", "node", "remove", "show", "season");

    private static final int DEFAULT_RADIUS = 5;
    private static final int LARGEST_GATE = 400;
    private static final int GATE_REACH = 30;
    private static final int MARKING_DISTANCE = 96;
    private static final int MARKING_HEIGHT = 40;
    private static final int DEFAULT_WALL_HEIGHT = 40;
    private static final int SHOW_SECONDS = 15;

    public WarSetupCommand() {
        setCommand("warsetup");
        setAliases("ws");
        setMinMaxArgs(0, 2);
        setPermissionFromName();
        setFUsage(getCommand() + " [" + String.join("|", PARTS) + "]");
        setDescription("Richtet Kriegsgebiete ein");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        FPlayer fPlayer = getFPlayer(sender);
        Player player = fPlayer.getPlayer();
        String part = args.length < 2 ? "" : args[1].toLowerCase();
        String option = args.length < 3 ? null : args[2];
        if (part.equals("season")) {
            if (option != null) {
                plugin.getWar().getPhaseManager().setCurrentWeek(parseInt(option));
            }
            done(player, "Woche " + plugin.getWar().getPhaseManager().getCurrentWeek() + " der Saison, Phase " + plugin.getCurrentWarPhase().name());
            return;
        }
        Region found = getRegion(fPlayer);
        assure(found instanceof WarRegion, FMessage.ERROR_REGION_IS_NOT_A_WARZONE);
        WarRegion region = (WarRegion) found;
        if (TIERS.containsKey(part)) {
            region.getRegionalWarTracker().setTier(TIERS.get(part));
            check(player, region);
            return;
        }
        switch (part) {
            case "" -> check(player, region);
            case "circle" -> circle(player, region, option == null ? DEFAULT_RADIUS : parseInt(option));
            case "gate" -> gate(player, region, "fill".equalsIgnoreCase(option));
            case "walls" -> walls(player, region, option == null ? DEFAULT_WALL_HEIGHT : parseInt(option));
            case "crystal" -> {
                Position place = player.getLocation().toBlock();
                add(player, region, new CrystalWarStructure(region, named(region, "crystal"), place, place));
            }
            case "waypoint" -> {
                region.getRegionalWarTracker().setWaypointSpawn(player.getLocation());
                done(player, "Wegpunkt gesetzt");
            }
            case "node" -> node(player, region, option);
            case "remove" -> remove(player, region);
            case "show" -> show(player, region);
            default -> displayHelp(sender);
        }
    }

    private void circle(Player player, WarRegion region, int radius) {
        Location place = player.getLocation();
        int size = Math.clamp(radius, 2, 30);
        // One circle decides a region, so a new one replaces it
        ConfigurationSection config = new MemoryConfiguration();
        config.set("name", "circle");
        region.getStructures(OccupyWarStructure.class).values().forEach(RegionStructure::deleteStructure);
        add(player, region, new OccupyWarStructure(region, config, Position.block(place.getBlockX() - size, place.getBlockY(), place.getBlockZ() - size),
                Position.block(place.getBlockX() + size, place.getBlockY() + 4, place.getBlockZ() + size)));
    }

    private void gate(Player player, WarRegion region, boolean fill) {
        Set<Block> blocks;
        if (fill) {
            // The hole in the wall in front of the builder
            BlockFace facing = player.getFacing();
            BlockFace side = facing.getModX() != 0 ? BlockFace.SOUTH : BlockFace.EAST;
            Material hand = player.getInventory().getItemInMainHand().getType();
            blocks = connected(player.getLocation().getBlock(), List.of(side, side.getOppositeFace(), BlockFace.UP, BlockFace.DOWN), Block::isPassable);
            if (blocks.isEmpty()) {
                problem(player, "Hier ist kein geschlossener Durchgang. Stell dich in den Torbogen und schau hindurch");
                return;
            }
            Material material = hand.isBlock() && hand.isSolid() ? hand : Material.DARK_OAK_PLANKS;
            blocks.forEach(block -> block.setType(material));
        } else {
            Block target = player.getTargetBlockExact(GATE_REACH);
            if (target == null) {
                problem(player, "Schau das Tor an. Für einen leeren Durchgang: /f warsetup gate fill");
                return;
            }
            blocks = connected(target, List.of(BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.UP, BlockFace.DOWN),
                    block -> block.getType() == target.getType());
            if (blocks.isEmpty()) {
                problem(player, "Zu viele zusammenhängende Blöcke. Das Tor braucht ein anderes Material als die Mauer");
                return;
            }
        }
        if (blocks.stream().anyMatch(block -> region.getStructures(GateWarStructure.class).values().stream().anyMatch(gate -> gate.contains(block)))) {
            problem(player, "Das ist schon ein Tor");
            return;
        }
        ConfigurationSection config = named(region, "gate");
        config.set("blocks", blocks.stream().map(GateWarStructure::describe).toList());
        Position min = Position.block(blocks.stream().mapToInt(Block::getX).min().orElseThrow(), blocks.stream().mapToInt(Block::getY).min().orElseThrow(),
                blocks.stream().mapToInt(Block::getZ).min().orElseThrow());
        Position max = Position.block(blocks.stream().mapToInt(Block::getX).max().orElseThrow(), blocks.stream().mapToInt(Block::getY).max().orElseThrow(),
                blocks.stream().mapToInt(Block::getZ).max().orElseThrow());
        add(player, region, new GateWarStructure(region, config, min, max));
    }

    /** @return all blocks that belong together, empty if there are too many or none */
    private static Set<Block> connected(Block start, List<BlockFace> ways, java.util.function.Predicate<Block> belongs) {
        Set<Block> found = new LinkedHashSet<>();
        Deque<Block> open = new ArrayDeque<>();
        if (belongs.test(start)) {
            found.add(start);
            open.add(start);
        }
        while (!open.isEmpty()) {
            Block block = open.poll();
            for (BlockFace way : ways) {
                Block next = block.getRelative(way);
                if (belongs.test(next) && found.add(next)) {
                    if (found.size() > LARGEST_GATE) {
                        return Set.of();
                    }
                    open.add(next);
                }
            }
        }
        return found;
    }

    /** The castle reaches as far as the obsidian on the ground. */
    private void walls(Player player, WarRegion region, int height) {
        World world = player.getWorld();
        Location center = player.getLocation();
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        int count = 0;
        for (int x = center.getBlockX() - MARKING_DISTANCE; x <= center.getBlockX() + MARKING_DISTANCE; x++) {
            for (int z = center.getBlockZ() - MARKING_DISTANCE; z <= center.getBlockZ() + MARKING_DISTANCE; z++) {
                if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                    continue;
                }
                for (int y = center.getBlockY() - MARKING_HEIGHT; y <= center.getBlockY() + MARKING_HEIGHT; y++) {
                    if (world.getType(x, y, z) != Material.OBSIDIAN || plugin.getRegionManager().getRegionByLocation(new Location(world, x, y, z)) != region) {
                        continue;
                    }
                    count++;
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    minZ = Math.min(minZ, z);
                    maxX = Math.max(maxX, x);
                    maxY = Math.max(maxY, y);
                    maxZ = Math.max(maxZ, z);
                }
            }
        }
        if (count == 0) {
            problem(player, "Kein Obsidian im Umkreis von " + MARKING_DISTANCE + " Blöcken");
            return;
        }
        ConfigurationSection config = new MemoryConfiguration();
        config.set("name", "castle");
        WarCastleStructure old = region.getStructure("castle", WarCastleStructure.class);
        if (old != null) {
            old.hide();
            old.saveIfChanged();
        }
        add(player, region, new WarCastleStructure(region, config, Position.block(minX, minY, minZ), Position.block(maxX, maxY + Math.clamp(height, 5, 150), maxZ)));
        done(player, count + " Obsidianblöcke gefunden, Baufläche " + (maxX - minX + 1) + " × " + (maxZ - minZ + 1));
    }

    private void node(Player player, WarRegion region, String id) {
        if (id == null || plugin.getWarCampaign().getConfig().getNode(id) == null) {
            problem(player, "Diese Rohstoffquelle gibt es nicht");
            return;
        }
        Location place = player.getLocation();
        ConfigurationSection config = named(region, "node");
        config.set("node", id);
        add(player, region, new ResourceStructure(region, config, Position.block(place.getBlockX() - 3, place.getBlockY() - 1, place.getBlockZ() - 3),
                Position.block(place.getBlockX() + 3, place.getBlockY() + 4, place.getBlockZ() + 3)));
    }

    private void remove(Player player, WarRegion region) {
        Position place = player.getLocation();
        RegionStructure nearest = region.getStructures().values().stream().min(Comparator.comparingDouble(structure -> {
            Position center = structure.getCenterPosition();
            return Math.pow(center.x() - place.x(), 2) + Math.pow(center.y() - place.y(), 2) + Math.pow(center.z() - place.z(), 2);
        })).orElse(null);
        if (nearest == null) {
            problem(player, "Hier gibt es nichts zu entfernen");
            return;
        }
        nearest.deleteStructure();
        changed(region);
        done(player, nearest.getName() + " entfernt");
    }

    private void add(Player player, WarRegion region, RegionStructure structure) {
        region.addStructure(structure);
        changed(region);
        done(player, structure.getName() + " angelegt");
        check(player, region);
    }

    private void changed(WarRegion region) {
        region.saveData();
        plugin.getWar().getCaravanRouting().forgetStop(region);
    }

    private static ConfigurationSection named(WarRegion region, String type) {
        int number = 1;
        while (region.getStructure(type + "_" + number) != null) {
            number++;
        }
        ConfigurationSection config = new MemoryConfiguration();
        config.set("name", type + "_" + number);
        return config;
    }

    /* Overview */

    private void check(Player player, WarRegion region) {
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        WarObjectiveTier tier = tracker.getTier();
        String label = TIERS.entrySet().stream().filter(entry -> entry.getValue() == tier).map(Map.Entry::getKey).findFirst().orElse(tier.name());
        player.sendMessage(Component.text(region.getName() + " (" + region.getId() + ") · " + label, NamedTextColor.GOLD));
        int gates = region.getStructures(GateWarStructure.class).size();
        boolean large = tier == WarObjectiveTier.CASTLE || tier == WarObjectiveTier.FORTRESS;
        line(player, "Eroberungskreis", region.getStructures(OccupyWarStructure.class).size(), 1, "circle [Radius]");
        line(player, "Tore", gates, large ? 2 : tier == WarObjectiveTier.TOWER ? 1 : 0, "gate");
        line(player, "Mauern", region.getStructures(WarCastleStructure.class).size(), large ? 1 : 0, "walls");
        line(player, "Kristalle", region.getStructures(CrystalWarStructure.class).size(), large ? 1 : 0, "crystal");
        if (tier.supportsWaypoint()) {
            line(player, "Wegpunkt", tracker.getWaypointSpawn() == null ? 0 : 1, 1, "waypoint");
        }
        int nodes = region.getStructures(ResourceStructure.class).size();
        if (nodes > 0) {
            line(player, "Rohstoffquellen", nodes, 0, "node");
        }
    }

    private static void line(Player player, String name, int count, int needed, String command) {
        if (count == 0 && needed == 0) {
            return;
        }
        boolean fine = count >= needed;
        Component line = Component.text((fine ? "✔ " : "✘ ") + name + ": " + count + (needed > 1 ? " / " + needed : ""), fine ? NamedTextColor.GREEN : NamedTextColor.RED);
        player.sendMessage(fine ? line : line.append(Component.text("  /f warsetup " + command, NamedTextColor.GRAY)));
    }

    private void show(Player player, WarRegion region) {
        List<RegionStructure> structures = new ArrayList<>(region.getStructures().values());
        new BukkitRunnable() {
            private int runs;

            @Override
            public void run() {
                if (!player.isOnline() || runs++ >= SHOW_SECONDS * 2) {
                    cancel();
                    return;
                }
                structures.forEach(structure -> outline(player, structure));
            }
        }.runTaskTimer(plugin, 0, 10);
    }

    private static void outline(Player player, @NotNull RegionStructure structure) {
        Color color = structure instanceof GateWarStructure ? Color.ORANGE : structure instanceof OccupyWarStructure ? Color.LIME
                : structure instanceof CrystalWarStructure ? Color.AQUA : structure instanceof WarStructure ? Color.RED : Color.YELLOW;
        Particle.DustOptions dust = new Particle.DustOptions(color, 1.5f);
        Position min = structure.getMinPosition(), max = structure.getMaxPosition();
        double[] from = {min.x(), min.y(), min.z()}, to = {max.x() + 1, max.y() + 1, max.z() + 1};
        if (!Visuals.wantsParticles(player)) {
            Material block = color == Color.ORANGE ? Material.ORANGE_CONCRETE : color == Color.LIME ? Material.LIME_CONCRETE
                    : color == Color.AQUA ? Material.LIGHT_BLUE_CONCRETE : color == Color.RED ? Material.RED_CONCRETE : Material.YELLOW_CONCRETE;
            Visuals.box(player, "warsetup:" + structure.getName(), new Vector(from[0], from[1], from[2]), new Vector(to[0], to[1], to[2]), block, 0.12f, 20);
            return;
        }
        for (int axis = 0; axis < 3; axis++) {
            int second = (axis + 1) % 3, third = (axis + 2) % 3;
            double step = Math.max(0.5, (to[axis] - from[axis]) / 60);
            for (int corner = 0; corner < 4; corner++) {
                double[] point = new double[3];
                point[second] = (corner & 1) == 0 ? from[second] : to[second];
                point[third] = (corner & 2) == 0 ? from[third] : to[third];
                for (point[axis] = from[axis]; point[axis] <= to[axis]; point[axis] += step) {
                    player.spawnParticle(Particle.DUST, point[0], point[1], point[2], 1, 0, 0, 0, 0, dust, true);
                }
            }
        }
    }

    private static void done(Player player, String text) {
        player.sendMessage(Component.text(text, NamedTextColor.GREEN));
    }

    private static void problem(Player player, String text) {
        player.sendMessage(Component.text(text, NamedTextColor.RED));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, String[] args) {
        if (args.length == 2) {
            return getTabList(PARTS, args[1]);
        }
        if (args.length == 3 && args[1].equalsIgnoreCase("gate")) {
            return getTabList(List.of("fill"), args[2]);
        }
        if (args.length == 3 && args[1].equalsIgnoreCase("node")) {
            return getTabList(plugin.getWarCampaign().getConfig().getNodes().keySet(), args[2]);
        }
        return null;
    }
}

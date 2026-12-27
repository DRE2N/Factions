package de.erethon.factions.command;

import de.erethon.bedrock.chat.MessageUtil;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.recruitment.BoardPlaces;
import de.erethon.factions.recruitment.BoardPlaces.Board;
import de.erethon.factions.region.PvERegion;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionCache;
import de.erethon.factions.region.living.Leader;
import de.erethon.factions.region.living.LivingRegions;
import de.erethon.factions.region.living.SiteFinder.Kind;
import de.erethon.factions.region.living.SiteStore;
import de.erethon.factions.region.living.SiteStore.Site;
import de.erethon.factions.region.living.SiteStore.Status;
import de.erethon.factions.region.living.Theme;
import de.erethon.questsxl.QuestsXL;
import de.erethon.questsxl.livingworld.incident.IncidentManager.RegionalRecipe;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/** Sets up the living regions: finds and reviews places, hangs up the boards with contracts and changes things for tests. */
public class LivingCommand extends FCommand {

    private static final List<String> ACTIONS = List.of("status", "scan", "next", "accept", "reject", "acceptall", "add", "sites", "board", "start", "threat", "leader", "newday");
    private static final int REVIEW_RADIUS = 24;
    private static final int START_RADIUS = 96;
    private static final int MAX_COLUMNS = 15;
    private static final int MAX_ROWS = 4;

    /** The place each reviewer was brought to last. */
    private final Map<UUID, Integer> reviewing = new ConcurrentHashMap<>();

    public LivingCommand() {
        setCommand("living");
        setMinMaxArgs(0, 6);
        setConsoleCommand(true);
        setRegisterSeparately(true);
        setPermissionFromName();
        setFUsage(getCommand() + " [" + String.join("|", ACTIONS) + "]");
        setDescription("Richtet die lebendigen Regionen ein");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        LivingRegions living = plugin.getLivingRegions();
        if (living == null) {
            MessageUtil.sendMessage(sender, "<red>Dafür muss QuestsXL laufen.");
            return;
        }
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "status";
        String argument = args.length > 2 ? args[2] : "";
        switch (action) {
            case "status" -> status(sender, living);
            case "scan" -> scan(sender, living, String.join(" ", Arrays.copyOfRange(args, Math.min(2, args.length), args.length)));
            case "sites" -> listSites(sender, living, region(sender, argument));
            case "threat" -> threat(sender, living, region(sender, argument), args.length > 3 ? args[3] : "");
            case "leader" -> {
                Region region = region(sender, argument);
                if (!living.isActive(region)) {
                    MessageUtil.sendMessage(sender, "<red>" + region.getName() + " ist gerade nicht aktiv.");
                    return;
                }
                Leader leader = living.newLeader(region);
                MessageUtil.sendMessage(sender, "<green>In <gold>" + region.getName() + "</gold> hat jetzt <gold>" + leader.fullName(Locale.GERMAN) + "</gold> das Sagen: "
                        + String.join(", ", leader.traits().stream().map(trait -> trait.id()).toList())
                        + hideout(living, leader));
            }
            case "newday" -> {
                living.newDay(living.activeRegions().isEmpty());
                MessageUtil.sendMessage(sender, "<green>Neuer Tag: " + living.activeRegions().size() + " aktive Regionen und neue Aufträge.");
            }
            case "next", "accept", "reject", "acceptall", "add", "board", "start" -> {
                if (!(sender instanceof Player player)) {
                    MessageUtil.sendMessage(sender, "<red>Das geht nur im Spiel.");
                    return;
                }
                switch (action) {
                    case "next" -> next(player, living);
                    case "accept" -> review(player, living, Status.ACCEPTED);
                    case "reject" -> review(player, living, Status.REJECTED);
                    case "acceptall" -> acceptAll(player, living, region(sender, argument));
                    case "add" -> add(player, living, argument);
                    case "board" -> board(player, living, args);
                    default -> start(player, living, argument);
                }
            }
            default -> displayHelp(sender);
        }
    }

    private Region region(CommandSender sender, String name) {
        return name.isEmpty() ? getRegion(getFPlayer(sender)) : getRegion(name);
    }

    private void status(CommandSender sender, LivingRegions living) {
        List<Region> active = living.activeRegions();
        long open = living.sites().all().stream().filter(site -> site.status() == Status.PROPOSED).count();
        long accepted = living.sites().all().stream().filter(site -> site.status() == Status.ACCEPTED).count();
        MessageUtil.sendMessage(sender, (living.config().enabled() ? "<green>" : "<red>Ausgeschaltet. ") + active.size() + " aktive Regionen, " + accepted + " Orte in Benutzung, " + open + " zu prüfen");
        for (Region region : active) {
            Theme theme = living.theme(region);
            Leader leader = living.leaderIn(region.getId());
            StringBuilder influence = new StringBuilder();
            if (region instanceof PvERegion pve) {
                pve.getAllAllianceInfluences().forEach((alliance, share) -> influence.append(' ').append(alliance.getName()).append(' ').append(Math.round(share)).append('%'));
            }
            MessageUtil.sendMessage(sender, "<gold>" + region.getName() + "</gold> <gray>" + (region.getAlliance() == null ? "-" : region.getAlliance().getName()) + " · Bedrohung "
                    + Math.round(living.threatValue(region)) + " · " + (theme == null ? "-" : theme.name().de()) + (leader == null ? "" : " · " + leader.fullName(Locale.GERMAN)) + " ·" + influence);
        }
        if (accepted == 0) MessageUtil.sendMessage(sender, "<yellow>Es gibt noch keine Orte. Fang an mit /living scan [Region oder Allianz], dann /living next.");
    }

    private void scan(CommandSender sender, LivingRegions living, String argument) {
        List<Region> regions = new ArrayList<>();
        Alliance alliance = argument.isEmpty() ? null : plugin.getAllianceCache().getByName(argument);
        if (alliance == null) {
            Region region = region(sender, argument);
            if (!LivingRegions.isSuitable(region)) {
                MessageUtil.sendMessage(sender, "<red>" + region.getName() + " kann nicht mitmachen. Es braucht eine Allianz, den Modus PVE, Levelgrenzen und darf nicht beanspruchbar sein.");
                return;
            }
            regions.add(region);
        } else {
            for (RegionCache cache : plugin.getRegionManager()) {
                for (Region region : cache) if (LivingRegions.isSuitable(region) && region.getAlliance() == alliance) regions.add(region);
            }
        }
        MessageUtil.sendMessage(sender, "<gray>Suche Orte in " + regions.size() + " Regionen...");
        living.scan(regions).whenComplete((found, error) -> MessageUtil.sendMessage(sender, error != null ? "<red>Die Suche ist gescheitert: " + error.getMessage()
                : "<green>" + found + " neue Orte zu prüfen. <gray>/living next bringt dich zum ersten."));
    }

    private void next(Player player, LivingRegions living) {
        Location here = player.getLocation();
        Integer last = reviewing.get(player.getUniqueId());
        Site site = living.sites().all().stream().filter(other -> other.status() == Status.PROPOSED && (last == null || other.id() != last))
                .min(Comparator.comparingDouble(other -> other.world().equals(here.getWorld().getName()) ? Math.hypot(other.x() - here.getX(), other.z() - here.getZ()) : Double.MAX_VALUE)).orElse(null);
        World world = site == null ? null : Bukkit.getWorld(site.world());
        if (world == null) {
            MessageUtil.sendMessage(player, "<green>Es gibt nichts mehr zu prüfen.");
            return;
        }
        reviewing.put(player.getUniqueId(), site.id());
        player.teleportAsync(new Location(world, site.x() + 0.5, site.y() + 1, site.z() + 0.5, here.getYaw(), here.getPitch()));
        Region region = plugin.getRegionManager().getRegionById(site.region());
        MessageUtil.sendMessage(player, "<gold>Ort " + site.id() + "</gold> <gray>" + (region == null ? "" : region.getName() + " · ") + site.kind().name().toLowerCase(Locale.ROOT));
        MessageUtil.sendMessage(player, "<click:run_command:'/living accept'><green>[Annehmen]</click> <click:run_command:'/living reject'><red>[Ablehnen]</click> <click:run_command:'/living next'><yellow>[Überspringen]</click>");
    }

    private void review(Player player, LivingRegions living, Status status) {
        Location here = player.getLocation();
        Integer last = reviewing.remove(player.getUniqueId());
        Site site = last == null ? null : living.sites().get(last);
        if (site == null || !near(site, here)) {
            site = living.sites().all().stream().filter(other -> near(other, here)).min(Comparator.comparingDouble(other -> Math.hypot(other.x() - here.getX(), other.z() - here.getZ()))).orElse(null);
        }
        if (site == null) {
            MessageUtil.sendMessage(player, "<red>Hier ist kein Ort in der Nähe.");
            return;
        }
        living.sites().replace(new Site(site.id(), site.region(), site.world(), site.x(), site.y(), site.z(), site.kind(), status));
        living.sites().save();
        MessageUtil.sendMessage(player, status == Status.ACCEPTED ? "<green>Ort " + site.id() + " wird benutzt." : "<yellow>Ort " + site.id() + " wird nicht mehr vorgeschlagen.");
        if (last != null) next(player, living);
    }

    private static boolean near(Site site, Location location) {
        return site.world().equals(location.getWorld().getName()) && Math.hypot(site.x() - location.getX(), site.z() - location.getZ()) <= REVIEW_RADIUS;
    }

    private void acceptAll(Player player, LivingRegions living, Region region) {
        List<Site> open = living.sites().of(region.getId()).stream().filter(site -> site.status() == Status.PROPOSED).toList();
        for (Site site : open) living.sites().replace(new Site(site.id(), site.region(), site.world(), site.x(), site.y(), site.z(), site.kind(), Status.ACCEPTED));
        living.sites().save();
        MessageUtil.sendMessage(player, "<green>" + open.size() + " Orte in " + region.getName() + " angenommen.");
    }

    private void add(Player player, LivingRegions living, String kind) {
        Kind chosen = Arrays.stream(Kind.values()).filter(value -> value.name().equalsIgnoreCase(kind)).findFirst().orElse(null);
        Region region = getRegion(getFPlayer(player));
        if (chosen == null) {
            MessageUtil.sendMessage(player, "<red>/living add <gray>" + String.join("|", Arrays.stream(Kind.values()).map(value -> value.name().toLowerCase(Locale.ROOT)).toList()));
            return;
        }
        if (!LivingRegions.isSuitable(region)) {
            MessageUtil.sendMessage(player, "<red>Diese Region kann nicht mitmachen.");
            return;
        }
        Location here = player.getLocation();
        SiteStore sites = living.sites();
        Site site = sites.add(region.getId(), here.getWorld().getName(), here.getBlockX(), here.getBlockY() - 1, here.getBlockZ(), chosen, Status.ACCEPTED);
        sites.save();
        MessageUtil.sendMessage(player, "<green>Ort " + site.id() + " angelegt.");
    }

    private void listSites(CommandSender sender, LivingRegions living, Region region) {
        List<Site> sites = living.sites().of(region.getId());
        MessageUtil.sendMessage(sender, "<gold>" + region.getName() + "</gold> <gray>" + sites.size() + " Orte");
        for (Site site : sites) {
            MessageUtil.sendMessage(sender, "<gray>" + site.id() + " · " + site.kind().name().toLowerCase(Locale.ROOT) + " · " + site.x() + " " + site.y() + " " + site.z() + " · "
                    + switch (site.status()) {
                        case ACCEPTED -> "<green>in Benutzung";
                        case PROPOSED -> "<yellow>zu prüfen";
                        case REJECTED -> "<red>abgelehnt";
                    });
        }
    }

    private void threat(CommandSender sender, LivingRegions living, Region region, String value) {
        double threat;
        try {
            threat = Double.parseDouble(value);
        } catch (NumberFormatException e) {
            MessageUtil.sendMessage(sender, "<red>/living threat <gray>Region 0-100");
            return;
        }
        living.setThreat(region, threat);
        MessageUtil.sendMessage(sender, "<green>Bedrohung in " + region.getName() + ": " + Math.round(living.threatValue(region)));
    }

    private static String hideout(LivingRegions living, Leader leader) {
        Site site = living.hideout(leader);
        return site == null ? "<red> (kein angenommener Ort)" : " <gray>(Ort " + site.id() + ": " + site.x() + ", " + site.y() + ", " + site.z() + ")";
    }

    private void start(Player player, LivingRegions living, String id) {
        List<RegionalRecipe> recipes = QuestsXL.get().getEventManager().getIncidentManager().regionalRecipes();
        RegionalRecipe recipe = recipes.stream().filter(other -> other.id().equals(id)).findFirst().orElse(null);
        if (recipe == null) {
            MessageUtil.sendMessage(player, "<red>/living start <gray>" + String.join("|", recipes.stream().map(RegionalRecipe::id).toList()));
            return;
        }
        Region region = getRegion(getFPlayer(player));
        Site site = living.nearest(player.getLocation(), region, START_RADIUS);
        if (site == null || !living.isActive(region)) {
            MessageUtil.sendMessage(player, "<red>Dafür brauchst du einen angenommenen Ort in der Nähe und eine aktive Region.");
            return;
        }
        MessageUtil.sendMessage(player, living.start(recipe, region, site) ? "<green>" + id + " läuft an Ort " + site.id() + "." : "<red>Das passt hier gerade nicht. Mehr steht im Server-Log.");
    }

    private void board(Player player, LivingRegions living, String[] args) {
        BoardPlaces places = living.contracts().boards().places();
        String action = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "list";
        String id = args.length > 3 ? args[3].toLowerCase(Locale.ROOT) : "";
        if (action.equals("remove")) {
            MessageUtil.sendMessage(player, places.remove(id) ? "<green>Die Tafel " + id + " ist weg." : "<red>Es gibt keine Tafel mit diesem Namen.");
            living.contracts().boards().update();
            return;
        }
        if (!action.equals("place")) {
            MessageUtil.sendMessage(player, "<gold>Tafeln mit Aufträgen: <gray>" + String.join(", ", places.all().stream().map(Board::id).toList()));
            return;
        }
        int columns = args.length > 4 ? number(args[4]) : 5;
        int rows = args.length > 5 ? number(args[5]) : 1;
        if (!id.matches("[a-z0-9_]+") || columns < 1 || columns > MAX_COLUMNS || rows < 1 || rows > MAX_ROWS) {
            MessageUtil.sendMessage(player, "<red>/living board place <gray>ID [Spalten bis " + MAX_COLUMNS + "] [Reihen bis " + MAX_ROWS + "]");
            return;
        }
        RayTraceResult hit = player.rayTraceBlocks(8, FluidCollisionMode.NEVER);
        if (hit == null || hit.getHitBlock() == null || hit.getHitBlockFace() == null || hit.getHitBlockFace().getModY() != 0) {
            MessageUtil.sendMessage(player, "<red>Schau die Wand an, an der die Aufträge hängen sollen: den Block unten in der Mitte.");
            return;
        }
        Board board = places.set(id, hit.getHitBlock(), hit.getHitBlockFace(), columns, rows);
        living.contracts().boards().update();
        Alliance alliance = living.contracts().boards().alliance(board);
        MessageUtil.sendMessage(player, alliance == null ? "<yellow>Die Tafel hängt, aber die Region hier gehört zu keiner Allianz. Bis dahin bleibt sie leer."
                : "<green>Die Tafel <gold>" + id + "</gold> hängt und zeigt die Aufträge für <gold>" + alliance.getName() + "</gold>. <gray>Neue Tafeln bekommen ihre Lieferungen am nächsten Tag.");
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
        LivingRegions living = plugin.getLivingRegions();
        if (args.length == 2) return ACTIONS.stream().filter(action -> action.startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
        if (args.length == 3) {
            return switch (args[1].toLowerCase(Locale.ROOT)) {
                case "scan" -> Stream.concat(plugin.getAllianceCache().getCache().values().stream().map(Alliance::getName), getTabRegions(args[2]).stream())
                        .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(args[2].toLowerCase(Locale.ROOT))).toList();
                case "sites", "threat", "leader", "acceptall" -> getTabRegions(args[2]);
                case "board" -> Stream.of("place", "remove", "list").filter(action -> action.startsWith(args[2])).toList();
                case "add" -> Arrays.stream(Kind.values()).map(kind -> kind.name().toLowerCase(Locale.ROOT)).filter(kind -> kind.startsWith(args[2])).toList();
                case "start" -> living == null ? List.of() : QuestsXL.get().getEventManager().getIncidentManager().regionalRecipes().stream().map(RegionalRecipe::id)
                        .filter(id -> id.startsWith(args[2])).toList();
                default -> List.of();
            };
        }
        return List.of();
    }
}

package de.erethon.factions.recruitment;

import de.erethon.aergia.util.DateUtil;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.event.FPlayerChangeAllianceEvent;
import de.erethon.factions.event.FactionDisbandEvent;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.recruitment.BoardPlaces.Board;
import de.erethon.factions.recruitment.Recruitment.Request;
import de.erethon.factions.region.Region;
import de.erethon.factions.util.FException;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Boards in the cities where factions put up posters, and the requests of players who want to join one.
 * A board shows only the factions of the alliance its region belongs to. When there are more posters than
 * places on it, they take turns.
 */
public final class RecruitmentService implements Listener {

    private static final int INTERVAL_TICKS = 40;
    private static final long TURN_MILLIS = 20_000;
    private static final long REFRESH_MILLIS = TimeUnit.MINUTES.toMillis(10);
    private static final int LOGIN_DELAY_TICKS = 100;
    private static final int SNIPPET_LENGTH = 60;
    private static final TextColor INK = TextColor.color(0x3B2A1A);

    /** What a poster in the world shows. It is drawn again when this changes. */
    private record Look(int faction, @NotNull String name, @NotNull String text, @Nullable ItemStack banner) {
        private static final Look EMPTY = new Look(-1, "", "", null);
    }

    private record Poster(@NotNull Board board, @NotNull Look look, @NotNull List<Entity> entities) {
    }

    private final Factions plugin;
    private final BoardPlaces places;
    private final Map<String, Poster> shown = new HashMap<>();
    private List<Faction> posters = List.of();
    private long postersUntil;
    private BukkitTask task;

    public RecruitmentService(@NotNull Factions plugin) {
        this.plugin = plugin;
        File folder = new File(plugin.getDataFolder(), "recruitment");
        folder.mkdirs();
        this.places = new BoardPlaces(new File(folder, "boards.yml"));
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::updateBoards, INTERVAL_TICKS, INTERVAL_TICKS);
    }

    public void shutdown() {
        if (task != null) task.cancel();
        shown.values().forEach(RecruitmentService::remove);
        shown.clear();
    }

    public @NotNull BoardPlaces getPlaces() {
        return places;
    }

    public @NotNull RecruitmentSettings settings() {
        return plugin.getFConfig().getRecruitment();
    }

    // Posters

    /** The factions with a poster, those with room for new members first. */
    public @NotNull List<Faction> posters(@Nullable Alliance alliance) {
        if (alliance == null) return List.of();
        long now = System.currentTimeMillis();
        if (now >= postersUntil) {
            postersUntil = now + REFRESH_MILLIS;
            int days = settings().hideInactiveAfterDays();
            List<Faction> found = new ArrayList<>();
            for (Faction faction : plugin.getFactionCache()) {
                if (faction.getRecruitment().isPosted() && (days == 0 || faction.getInactiveMillis() < TimeUnit.DAYS.toMillis(days))) found.add(faction);
            }
            // A different order every day, so that nobody is always first.
            Collections.shuffle(found, new Random(TimeUnit.MILLISECONDS.toDays(now)));
            posters = found;
        }
        List<Faction> open = new ArrayList<>();
        List<Faction> full = new ArrayList<>();
        for (Faction faction : posters) {
            if (faction.getAlliance() != alliance) continue;
            (isFull(faction) ? full : open).add(faction);
        }
        open.addAll(full);
        return open;
    }

    /** Shows changed posters right away. */
    public void refresh() {
        postersUntil = 0;
        updateBoards();
    }

    public void post(@NotNull Faction faction, @NotNull String text) {
        faction.getRecruitment().post(text);
        faction.saveData();
        refresh();
    }

    public void setPosted(@NotNull Faction faction, boolean posted) {
        faction.getRecruitment().setPosted(posted);
        faction.saveData();
        refresh();
    }

    static boolean isFull(@NotNull Faction faction) {
        return faction.getMembers().size() >= faction.getMaxMembers();
    }

    /** The faction's own banner, or a plain one in the colour of its alliance. */
    private static ItemStack banner(Faction faction) {
        if (faction.getFlag() != null) return faction.getFlag();
        return new ItemStack(switch (faction.getAlliance().getBossBarColor()) {
            case RED -> Material.RED_BANNER;
            case BLUE -> Material.BLUE_BANNER;
            case GREEN -> Material.GREEN_BANNER;
            default -> Material.WHITE_BANNER;
        });
    }

    /** The beginning of a poster's text, as much as fits on the board. */
    static @NotNull String snippet(@NotNull String text) {
        String line = text.strip().replaceAll("\\s+", " ");
        if (line.length() <= SNIPPET_LENGTH) return line;
        int end = line.lastIndexOf(' ', SNIPPET_LENGTH);
        return line.substring(0, end < SNIPPET_LENGTH / 2 ? SNIPPET_LENGTH : end) + "...";
    }

    /** Which poster hangs in a place of the board, or -1 for none. */
    static int turn(int slot, int size, int posters, long now) {
        int pages = Math.max(1, (posters + size - 1) / size);
        int index = (int) (now / TURN_MILLIS % pages) * size + slot;
        return index < posters ? index : -1;
    }

    // Boards in the world

    private void updateBoards() {
        Map<String, Poster> wanted = new HashMap<>();
        for (Board board : places.all()) {
            World world = board.loadedWorld();
            if (world == null) continue;
            List<Faction> factions = null;
            for (int slot = 0; slot < board.size(); slot++) {
                Location location = board.poster(world, slot);
                if (!world.isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) continue;
                if (factions == null) factions = posters(alliance(board));
                int index = turn(slot, board.size(), factions.size(), System.currentTimeMillis());
                Look look = index < 0 ? Look.EMPTY : look(factions.get(index));
                String key = board.id() + "/" + slot;
                Poster current = shown.get(key);
                boolean keep = current != null && current.board().equals(board) && current.look().equals(look)
                        && current.entities().stream().allMatch(Entity::isValid);
                wanted.put(key, keep ? current : new Poster(board, look, draw(location, look)));
            }
        }
        shown.forEach((key, poster) -> {
            if (wanted.get(key) != poster) remove(poster);
        });
        shown.clear();
        shown.putAll(wanted);
    }

    /** The alliance of the region a board hangs in. */
    public @Nullable Alliance alliance(@NotNull Board board) {
        World world = board.loadedWorld();
        Region region = world == null ? null : plugin.getRegionManager().getRegionByLocation(new Location(world, board.x(), board.y(), board.z()));
        return region == null ? null : region.getAlliance();
    }

    private static Look look(Faction faction) {
        String text = faction.getRecruitment().getPoster();
        return new Look(faction.getId(), faction.getName(), text == null ? "" : snippet(text), banner(faction));
    }

    private static void remove(Poster poster) {
        poster.entities().forEach(Entity::remove);
    }

    private static List<Entity> draw(Location base, Look look) {
        List<Entity> entities = new ArrayList<>();
        entities.add(spawn(at(base, 0, 0.005), BlockDisplay.class, paper -> {
            paper.setBlock(Material.STRIPPED_BIRCH_WOOD.createBlockData());
            paper.setTransformation(shape(new Vector3f(-0.45f, 0.05f, 0), new Vector3f(0.9f, 1.9f, 0.02f)));
        }));
        if (look.banner() == null) {
            entities.add(text(base, 0.7, 0.4f, Component.translatable("factions.recruitment.board.free", INK)));
        } else {
            entities.add(spawn(at(base, 1.15, 0.06), ItemDisplay.class, banner -> {
                banner.setItemStack(look.banner());
                banner.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                banner.setTransformation(shape(new Vector3f(), new Vector3f(1.1f, 1.1f, 0.2f)));
            }));
            // Long names get smaller, so that they stay on the paper.
            float size = Math.clamp(5.5f / look.name().length(), 0.15f, 0.5f);
            entities.add(text(base, 0.7, size, Component.text(look.name(), INK, TextDecoration.BOLD)));
            entities.add(text(base, 0.15, 0.32f, Component.text(look.text(), INK)));
        }
        entities.add(spawn(at(base, 0, -0.35), Interaction.class, click -> {
            click.setInteractionWidth(0.95f);
            click.setInteractionHeight(1.95f);
            click.setResponsive(true);
        }));
        return entities;
    }

    private static Entity text(Location base, double height, float size, Component text) {
        return spawn(at(base, height, 0.04), TextDisplay.class, display -> {
            display.text(text);
            display.setLineWidth(Math.round(0.82f / (0.025f * size)));
            display.setBackgroundColor(Color.fromARGB(0));
            display.setShadowed(false);
            display.setTransformation(shape(new Vector3f(), new Vector3f(size)));
        });
    }

    private static Transformation shape(Vector3f translation, Vector3f scale) {
        return new Transformation(translation, new Quaternionf(), scale, new Quaternionf());
    }

    /** A point this far above the bottom of a poster and this far in front of the wall. */
    private static Location at(Location base, double height, double distance) {
        Location location = base.clone();
        return location.add(location.getDirection().multiply(distance)).add(0, height, 0);
    }

    private static <T extends Entity> Entity spawn(Location location, Class<T> type, java.util.function.Consumer<T> setup) {
        return location.getWorld().spawn(location, type, entity -> {
            entity.setPersistent(false);
            setup.accept(entity);
        });
    }

    // Requests

    /** Where the player has asked to join. */
    public @NotNull List<Faction> requestedBy(@NotNull UUID player) {
        long now = System.currentTimeMillis();
        List<Faction> asked = new ArrayList<>();
        for (Faction faction : plugin.getFactionCache()) {
            if (faction.getRecruitment().hasRequest(player, now, settings().requestMillis())) asked.add(faction);
        }
        return asked;
    }

    public @NotNull List<Request> requests(@NotNull Faction faction) {
        return faction.getRecruitment().requests(System.currentTimeMillis(), settings().requestMillis());
    }

    /** Why the player cannot ask to join, or null if they can. */
    public @Nullable Component problem(@NotNull FPlayer fPlayer, @NotNull Faction faction) {
        long now = System.currentTimeMillis();
        if (fPlayer.hasFaction()) return text("problem.inFaction");
        if (!fPlayer.hasAlliance()) return text("problem.noAlliance");
        if (fPlayer.getAlliance() != faction.getAlliance()) return text("problem.otherAlliance", faction.getAlliance().getColoredName());
        if (!faction.getRecruitment().isPosted() || plugin.getFactionCache().getById(faction.getId()) != faction) return text("problem.gone");
        if (isFull(faction)) return text("problem.full");
        long left = faction.getRecruitment().declinedFor(fPlayer.getUniqueId(), now, settings().declinedMillis());
        if (left > 0) return text("problem.declined", Component.text(DateUtil.formatDateDiff(now + left)));
        long cooldown = fPlayer.getLastFactionJoinDate() + plugin.getFConfig().getFactionJoinCooldown();
        if (cooldown > now) return text("problem.cooldown", Component.text(DateUtil.formatDateDiff(cooldown)));
        if (requestedBy(fPlayer.getUniqueId()).size() >= settings().maximumOpenRequests()) {
            return text("problem.tooMany", Component.text(settings().maximumOpenRequests()));
        }
        return null;
    }

    public void request(@NotNull Player player, @NotNull Faction faction, @NotNull String message) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        long now = System.currentTimeMillis();
        if (faction.getRecruitment().hasRequest(player.getUniqueId(), now, settings().requestMillis())) return;
        Component problem = problem(fPlayer, faction);
        if (problem != null) {
            player.sendMessage(problem);
            return;
        }
        String cut = message.strip();
        if (cut.length() > settings().maximumMessageChars()) cut = cut.substring(0, settings().maximumMessageChars());
        faction.getRecruitment().add(new Request(player.getUniqueId(), player.getName(), cut, now));
        faction.saveData();
        player.sendMessage(text("sent", Component.text(faction.getName())));
        Component notice = text("received", Component.text(player.getName())).clickEvent(ClickEvent.runCommand("/f requests"));
        for (Player member : faction.getMembers().getOnlinePlayers()) {
            if (!answersRequests(faction, member.getUniqueId())) continue;
            member.sendMessage(notice);
            member.playSound(member.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1, 1);
        }
    }

    private static boolean answersRequests(Faction faction, UUID member) {
        return faction.isAdmin(member) || faction.isMod(member);
    }

    public void withdraw(@NotNull UUID player, @NotNull Faction faction) {
        if (faction.getRecruitment().remove(player) != null) faction.saveData();
    }

    /** Drops all requests of someone who found a faction or left the alliance. */
    public void withdrawAll(@NotNull UUID player) {
        for (Faction faction : plugin.getFactionCache()) withdraw(player, faction);
    }

    /** Lets an applicant join, whether they are online or not. */
    public void accept(@NotNull Player by, @NotNull Faction faction, @NotNull Request request) {
        if (!mayAnswer(by, faction, request)) return;
        FPlayer applicant = plugin.getFPlayerCache().getByUniqueId(request.player());
        if (applicant == null || applicant.hasFaction() || applicant.getAlliance() != faction.getAlliance()) {
            withdraw(request.player(), faction);
            by.sendMessage(text("answer.unavailable", Component.text(request.name())));
            return;
        }
        if (isFull(faction)) {
            by.sendMessage(text("answer.full"));
            return;
        }
        try {
            faction.playerJoin(applicant);
        } catch (FException e) {
            by.sendMessage(e.getPlayerMessage());
            return;
        }
        tell(applicant, "accepted", faction);
    }

    public void decline(@NotNull Player by, @NotNull Faction faction, @NotNull Request request) {
        if (!mayAnswer(by, faction, request)) return;
        faction.getRecruitment().decline(request.player(), System.currentTimeMillis());
        faction.saveData();
        by.sendMessage(text("answer.declined", Component.text(request.name())));
        FPlayer applicant = plugin.getFPlayerCache().getByUniqueId(request.player());
        if (applicant != null) tell(applicant, "declined", faction);
    }

    /** The window may be older than the player's rank or the request. */
    private boolean mayAnswer(Player by, Faction faction, Request request) {
        if (plugin.getFactionCache().getById(faction.getId()) != faction || !faction.isPrivileged(by) || !requests(faction).contains(request)) {
            by.sendMessage(text("answer.gone", Component.text(request.name())));
            return false;
        }
        return true;
    }

    private static void tell(FPlayer applicant, String answer, Faction faction) {
        Player online = Bukkit.getPlayer(applicant.getUniqueId());
        if (online == null) {
            applicant.addJoinAnswer(answer + ":" + faction.getName());
        } else {
            tell(online, answer, faction.getName());
        }
    }

    private static void tell(Player applicant, String answer, String faction) {
        applicant.sendMessage(text("result." + answer, Component.text(faction)));
        if (answer.equals("accepted")) applicant.playSound(applicant.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1);
    }

    static Component text(String key, Component... args) {
        return Component.translatable("factions.recruitment." + key, args);
    }

    // Events

    private boolean click(Player player, Entity clicked, boolean open) {
        if (!(clicked instanceof Interaction)) return false;
        for (Poster poster : shown.values()) {
            if (!poster.entities().contains(clicked)) continue;
            if (open) {
                Alliance alliance = alliance(poster.board());
                Faction faction = plugin.getFactionCache().getById(poster.look().faction());
                if (faction == null) {
                    RecruitmentDialogs.showBoard(player, alliance);
                } else {
                    RecruitmentDialogs.showPoster(player, faction, alliance);
                }
            }
            return true;
        }
        return false;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEntityEvent event) {
        if (click(event.getPlayer(), event.getRightClicked(), event.getHand() == EquipmentSlot.HAND)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onAttack(PrePlayerAttackEntityEvent event) {
        if (click(event.getPlayer(), event.getAttacked(), true)) event.setCancelled(true);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) return;
            FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
            for (String answer : fPlayer.takeJoinAnswers()) {
                String[] parts = answer.split(":", 2);
                if (parts.length == 2) tell(player, parts[0], parts[1]);
            }
            Faction faction = fPlayer.getFaction();
            if (faction == null || !answersRequests(faction, player.getUniqueId())) return;
            int waiting = requests(faction).size();
            if (waiting > 0) player.sendMessage(text("waiting", Component.text(waiting)).clickEvent(ClickEvent.runCommand("/f requests")));
        }, LOGIN_DELAY_TICKS);
    }

    @EventHandler
    public void onChangeAlliance(FPlayerChangeAllianceEvent event) {
        withdrawAll(event.getFPlayer().getUniqueId());
    }

    @EventHandler
    public void onDisband(FactionDisbandEvent event) {
        // The faction is still listed while this event runs.
        Bukkit.getScheduler().runTask(plugin, this::refresh);
    }
}

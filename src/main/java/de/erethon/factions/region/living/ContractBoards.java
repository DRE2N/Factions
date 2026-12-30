package de.erethon.factions.region.living;

import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.economy.EconomyRules;
import de.erethon.factions.economy.contract.TownContract;
import de.erethon.factions.economy.contract.TownContracts;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.recruitment.BoardPlaces;
import de.erethon.factions.recruitment.BoardPlaces.Board;
import de.erethon.factions.recruitment.PosterArt;
import de.erethon.factions.region.Region;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * The boards with the contracts in the cities. A board shows what is there for the alliance its region belongs to,
 * and every player only sees what they have not done yet.
 */
public final class ContractBoards implements Listener {

    private static final int INTERVAL_TICKS = 100;
    private static final long TURN_MILLIS = 20_000;

    /** Players further away than this do not read a board. */
    private static final int READING_DISTANCE = 48;

    /** A place on a board. Its notices hang on top of each other, and every player sees one of them. */
    private static final class Poster {
        private final Board board;
        /** The paper and the area to click. */
        private final List<Entity> paper;
        /** By a {@link Contract}, a {@link TownContract} or null for an empty poster. */
        private final Map<Record, List<Entity>> notices = new HashMap<>();
        private final Map<UUID, Record> readers = new HashMap<>();
        /** What each player was shown last, also those who walked away. */
        private final Map<UUID, Record> seen = new HashMap<>();

        private Poster(Board board, List<Entity> paper) {
            this.board = board;
            this.paper = paper;
        }

        private boolean isIntact() {
            return Stream.concat(paper.stream(), notices.values().stream().flatMap(List::stream)).allMatch(Entity::isValid);
        }

        private void remove() {
            paper.forEach(Entity::remove);
            notices.values().forEach(entities -> entities.forEach(Entity::remove));
        }
    }

    private final LivingRegions regions;
    private final BoardPlaces places;
    private final Map<String, Poster> shown = new HashMap<>();
    private BukkitTask task;

    ContractBoards(@NotNull LivingRegions regions, @NotNull File file) {
        this.regions = regions;
        this.places = new BoardPlaces(file);
    }

    void start() {
        Bukkit.getPluginManager().registerEvents(this, regions.plugin());
        task = Bukkit.getScheduler().runTaskTimer(regions.plugin(), this::update, INTERVAL_TICKS, INTERVAL_TICKS);
    }

    void shutdown() {
        if (task != null) task.cancel();
        shown.values().forEach(Poster::remove);
        shown.clear();
    }

    public @NotNull BoardPlaces places() {
        return places;
    }

    public @Nullable Region region(@NotNull Board board) {
        World world = board.loadedWorld();
        return world == null ? null : regions.plugin().getRegionManager().getRegionByLocation(new Location(world, board.x(), board.y(), board.z()));
    }

    public @Nullable Alliance alliance(@NotNull Board board) {
        Region region = region(board);
        return region == null ? null : region.getAlliance();
    }

    public void update() {
        Map<String, Poster> wanted = new HashMap<>();
        for (Board board : places.all()) {
            World world = board.loadedWorld();
            if (world == null) continue;
            Map<Player, List<Record>> readers = null;
            for (int slot = 0; slot < board.size(); slot++) {
                Location location = board.poster(world, slot);
                if (!world.isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) continue;
                if (readers == null) readers = readers(board, world);
                String key = board.id() + "/" + slot;
                Poster poster = shown.get(key);
                if (poster == null || !poster.board.equals(board) || !poster.isIntact()) poster = new Poster(board, List.of(PosterArt.paper(location), PosterArt.clickArea(location)));
                hang(poster, location, slot, readers);
                wanted.put(key, poster);
            }
        }
        shown.forEach((key, poster) -> {
            if (wanted.get(key) != poster) poster.remove();
        });
        shown.clear();
        shown.putAll(wanted);
    }

    /** The players close to a board, with what there is for them. */
    private Map<Player, List<Record>> readers(Board board, World world) {
        List<Record> notices = notices(alliance(board));
        Map<Player, List<Record>> readers = new HashMap<>();
        for (Player player : new Location(world, board.x(), board.y(), board.z()).getNearbyPlayers(READING_DISTANCE)) {
            readers.put(player, notices.stream().filter(notice -> !(notice instanceof Contract contract) || !regions.contracts().isDone(player, contract)).toList());
        }
        return readers;
    }

    private void hang(Poster poster, Location location, int slot, Map<Player, List<Record>> readers) {
        poster.readers.clear();
        readers.forEach((player, notices) -> {
            int index = turn(slot, poster.board.size(), notices.size(), System.currentTimeMillis());
            poster.readers.put(player.getUniqueId(), index < 0 ? null : notices.get(index));
        });
        poster.notices.entrySet().removeIf(entry -> {
            if (poster.readers.containsValue(entry.getKey())) return false;
            entry.getValue().forEach(Entity::remove);
            return true;
        });
        for (Record notice : poster.readers.values()) {
            if (poster.notices.containsKey(notice)) continue;
            List<Entity> entities = draw(location, notice);
            entities.forEach(entity -> entity.setVisibleByDefault(false));
            poster.notices.put(notice, entities);
        }
        poster.seen.keySet().removeIf(id -> Bukkit.getPlayer(id) == null);
        for (Player player : readers.keySet()) {
            // Nobody sees the notices by default, so only the own one and the one before it matter.
            UUID id = player.getUniqueId();
            Record own = poster.readers.get(id);
            if (poster.seen.containsKey(id) && !Objects.equals(own, poster.seen.get(id))) {
                for (Entity entity : poster.notices.getOrDefault(poster.seen.get(id), List.of())) player.hideEntity(regions.plugin(), entity);
            }
            poster.seen.put(id, own);
            for (Entity entity : poster.notices.get(own)) {
                if (!player.canSee(entity)) player.showEntity(regions.plugin(), entity);
            }
        }
    }

    /** What the towns need, then the contracts of the day. */
    private List<Record> notices(@Nullable Alliance alliance) {
        List<Record> notices = new ArrayList<>(regions.plugin().getTownContracts().of(alliance));
        notices.addAll(regions.contracts().of(alliance));
        return notices;
    }

    /** Which contract hangs in a place, or -1 for none. They take turns when there are more than places. */
    static int turn(int slot, int size, int contracts, long now) {
        int pages = Math.max(1, (contracts + size - 1) / size);
        int index = (int) (now / TURN_MILLIS % pages) * size + slot;
        return index < contracts ? index : -1;
    }

    private List<Entity> draw(Location base, @Nullable Record notice) {
        List<Entity> entities = new ArrayList<>();
        if (notice instanceof TownContract town) {
            drawTown(base, town, entities);
            return entities;
        }
        if (!(notice instanceof Contract contract)) {
            entities.add(PosterArt.text(base, 0.9, 0.4f, LivingRegions.text("board.empty").color(PosterArt.INK)));
            return entities;
        }
        entities.add(icon(base, icon(contract.task())));
        Region region = regions.plugin().getRegionManager().getRegionById(contract.region());
        entities.add(PosterArt.text(base, 0.8, 0.45f, contract.task().displayName().color(PosterArt.INK).decorate(TextDecoration.BOLD)));
        if (region != null) entities.add(PosterArt.text(base, 0.5, 0.34f, Component.text(region.getName(true), PosterArt.INK)));
        if (Hotspot.is(contract)) {
            entities.add(PosterArt.text(base, 0.2, 0.34f, LivingRegions.text("hotspot.label").color(PosterArt.INK).decorate(TextDecoration.BOLD)));
        } else if (contract.minLevel() > 0) {
            entities.add(PosterArt.text(base, 0.2, 0.3f, LivingRegions.text("board.level", Component.text(contract.minLevel()), Component.text(contract.maxLevel())).color(PosterArt.INK)));
        }
        return entities;
    }

    private void drawTown(Location base, TownContract contract, List<Entity> entities) {
        TownContracts service = regions.plugin().getTownContracts();
        Faction faction = service.faction(contract);
        EconomyRules.Delivery delivery = service.delivery(contract.resource());
        if (faction == null || delivery == null) return;
        entities.add(icon(base, delivery.item()));
        entities.add(PosterArt.text(base, 0.8, 0.45f, contract.resource().displayName().color(PosterArt.INK).decorate(TextDecoration.BOLD)));
        entities.add(PosterArt.text(base, 0.5, 0.34f, Component.text(faction.getName(), PosterArt.INK)));
        entities.add(PosterArt.text(base, 0.2, 0.3f, LivingRegions.text("board.reward", Component.text(contract.unpaid())).color(PosterArt.INK)));
    }

    private static Entity icon(Location base, Material material) {
        return PosterArt.spawn(PosterArt.at(base, 1.35, 0.06), ItemDisplay.class, icon -> {
            icon.setItemStack(new ItemStack(material));
            icon.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            icon.setTransformation(PosterArt.shape(new Vector3f(), new Vector3f(0.5f, 0.5f, 0.05f)));
        });
    }

    private static Material icon(Contract.Task task) {
        return switch (task) {
            case HUNT -> Material.IRON_SWORD;
            case ESCORT -> Material.SADDLE;
            case RESCUE -> Material.LEAD;
            case SCOUT -> Material.SPYGLASS;
            case REPAIR -> Material.IRON_PICKAXE;
            case RECOVER -> Material.CHEST;
            case DEFEND -> Material.SHIELD;
            case DELIVER -> Material.PAPER;
        };
    }

    private boolean click(Player player, Entity clicked, boolean open) {
        if (!(clicked instanceof Interaction)) return false;
        for (Poster poster : shown.values()) {
            if (!poster.paper.contains(clicked)) continue;
            if (open) {
                Record notice = poster.readers.get(player.getUniqueId());
                regions.contracts().arrive(player, poster.board);
                if (notice instanceof TownContract town) LivingUi.showDeliveries(player, poster.board, town.id());
                else LivingUi.showContracts(player, poster.board, notice instanceof Contract contract ? contract.id() : null);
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
}

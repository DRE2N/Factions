package de.erethon.factions.region.living;

import de.erethon.factions.alliance.Alliance;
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

/** The boards with the contracts in the cities. A board shows what is there for the alliance its region belongs to. */
public final class ContractBoards implements Listener {

    private static final int INTERVAL_TICKS = 100;
    private static final long TURN_MILLIS = 20_000;

    /** Null for an empty poster. */
    private record Poster(@NotNull Board board, @Nullable Contract contract, @NotNull List<Entity> entities) {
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
        shown.values().forEach(ContractBoards::remove);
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
            List<Contract> contracts = null;
            for (int slot = 0; slot < board.size(); slot++) {
                Location location = board.poster(world, slot);
                if (!world.isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) continue;
                if (contracts == null) contracts = regions.contracts().of(alliance(board));
                int index = turn(slot, board.size(), contracts.size(), System.currentTimeMillis());
                Contract contract = index < 0 ? null : contracts.get(index);
                String key = board.id() + "/" + slot;
                Poster current = shown.get(key);
                boolean keep = current != null && current.board().equals(board) && java.util.Objects.equals(current.contract(), contract)
                        && current.entities().stream().allMatch(Entity::isValid);
                wanted.put(key, keep ? current : new Poster(board, contract, draw(location, contract)));
            }
        }
        shown.forEach((key, poster) -> {
            if (wanted.get(key) != poster) remove(poster);
        });
        shown.clear();
        shown.putAll(wanted);
    }

    /** Which contract hangs in a place, or -1 for none. They take turns when there are more than places. */
    static int turn(int slot, int size, int contracts, long now) {
        int pages = Math.max(1, (contracts + size - 1) / size);
        int index = (int) (now / TURN_MILLIS % pages) * size + slot;
        return index < contracts ? index : -1;
    }

    private static void remove(Poster poster) {
        poster.entities().forEach(Entity::remove);
    }

    private List<Entity> draw(Location base, @Nullable Contract contract) {
        List<Entity> entities = new ArrayList<>();
        entities.add(PosterArt.paper(base));
        entities.add(PosterArt.clickArea(base));
        if (contract == null) {
            entities.add(PosterArt.text(base, 0.9, 0.4f, LivingRegions.text("board.empty").color(PosterArt.INK)));
            return entities;
        }
        entities.add(PosterArt.spawn(PosterArt.at(base, 1.35, 0.06), ItemDisplay.class, icon -> {
            icon.setItemStack(new ItemStack(icon(contract.task())));
            icon.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            icon.setTransformation(PosterArt.shape(new Vector3f(), new Vector3f(0.5f, 0.5f, 0.05f)));
        }));
        Region region = regions.plugin().getRegionManager().getRegionById(contract.region());
        LivingConfig.Band band = regions.config().contracts().band(contract.band());
        entities.add(PosterArt.text(base, 0.8, 0.45f, contract.task().displayName().color(PosterArt.INK).decorate(TextDecoration.BOLD)));
        if (region != null) entities.add(PosterArt.text(base, 0.5, 0.34f, Component.text(region.getName(true), PosterArt.INK)));
        entities.add(PosterArt.text(base, 0.2, 0.3f, LivingRegions.text("board.level", Component.text(band.from()), Component.text(band.to())).color(PosterArt.INK)));
        return entities;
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
            if (!poster.entities().contains(clicked)) continue;
            if (open) {
                regions.contracts().arrive(player, poster.board());
                LivingDialogs.showContracts(player, poster.board());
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

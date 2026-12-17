package de.erethon.factions.home;

import de.erethon.hecate.hint.Hint;
import de.erethon.hecate.hint.Hints;
import com.destroystokyo.paper.profile.ProfileProperty;
import de.erethon.factions.Factions;
import de.erethon.factions.event.FactionDisbandEvent;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.home.HomeConfig.Furnishing;
import de.erethon.factions.home.HomeConfig.Perk;
import de.erethon.factions.home.HomeConfig.Resident;
import de.erethon.factions.home.HomePlaces.Inn;
import de.erethon.factions.home.HomePlaces.Spot;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.Region;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.data.Lightable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Players who stand still at a burning hearth in their own town or in an inn become rested. Different furnishings
 * around a hearth at home make that last longer, and one resident of the player's choice adds something to it.
 * Being rested never helps in combat and pauses while war phases allow PvP.
 */
public final class HomeService implements Listener {

    private static final int INTERVAL_SECONDS = 2;
    private static final int REFRESH_SECONDS = 60;
    private static final int HEARTH_HEIGHT = 3;
    private static final int FURNISHING_HEIGHT = 4;
    private static final double SHOW_RANGE_SQUARED = 64 * 64;

    /** A burning hearth that lets someone rest. The faction is null in an inn. */
    public record Place(@NotNull Block hearth, @Nullable Faction faction) {
    }

    private static final class Rest {
        Location position;
        Block hearth;
        int seconds;
    }

    private record Npc(@NotNull String resident, @Nullable Inn inn, @NotNull Spot spot, @NotNull Mannequin entity) {
    }

    private final Factions plugin;
    private final HomePlaces places;
    private final Map<UUID, Rest> rests = new HashMap<>();
    private final Map<String, Npc> npcs = new HashMap<>();
    private volatile HomeConfig config;
    private BukkitTask task;

    public HomeService(@NotNull Factions plugin, @NotNull HomeConfig config) {
        this.plugin = plugin;
        this.config = config;
        this.places = new HomePlaces(new File(plugin.getDataFolder(), "home/places.yml"));
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 40, INTERVAL_SECONDS * 20L);
        // Hecate may be enabled after Factions.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (Bukkit.getPluginManager().isPluginEnabled("Hecate")) HecateBonus.register(this);
            if (Bukkit.getPluginManager().isPluginEnabled("Hephaestus")) HephaestusBonus.register(this);
        });
    }

    public void shutdown() {
        if (task != null) task.cancel();
        removeNpcs();
        if (Bukkit.getPluginManager().isPluginEnabled("Hecate")) HecateBonus.unregister();
        if (Bukkit.getPluginManager().isPluginEnabled("Hephaestus")) HephaestusBonus.unregister();
    }

    public void setConfig(@NotNull HomeConfig config) {
        this.config = config;
        removeNpcs(); // Names and skins may have changed; the next tick spawns them again.
    }

    public @NotNull HomeConfig getConfig() {
        return config;
    }

    public @NotNull HomePlaces getPlaces() {
        return places;
    }

    private void tick() {
        if (config.enabled()) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                rest(player);
            }
        }
        updateResidents();
    }

    // Resting

    private void rest(Player player) {
        Rest rest = rests.computeIfAbsent(player.getUniqueId(), id -> new Rest());
        Location now = player.getLocation();
        boolean still = rest.position != null && rest.position.getWorld() == now.getWorld() && rest.position.distanceSquared(now) < 0.1;
        rest.position = now;
        if (!still || isPaused() || player.isDead() || player.getGameMode() == GameMode.SPECTATOR) {
            rest.seconds = 0;
            return;
        }
        Place place = placeAt(player, rest.hearth);
        rest.hearth = place == null ? null : place.hearth();
        if (place == null) {
            rest.seconds = 0;
            return;
        }
        rest.seconds += INTERVAL_SECONDS;
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        if (rest.seconds >= (fPlayer.isRested() ? REFRESH_SECONDS : config.hearth().restSeconds())) {
            rest.seconds = 0;
            grant(player, fPlayer, place);
        }
    }

    private void grant(Player player, FPlayer fPlayer, Place place) {
        boolean wasRested = fPlayer.isRested();
        List<Resident> helpers = helpers(player, place);
        Resident helper = helper(fPlayer, helpers);
        int minutes = minutes(place, helper);
        fPlayer.rest(System.currentTimeMillis() + minutes * 60_000L, helper == null ? null : helper.id());
        if (wasRested) return;
        Hints.show(player, Hint.RESTED);
        fPlayer.saveUser();
        player.playSound(player.getLocation(), Sound.BLOCK_CAMPFIRE_CRACKLE, 1, 1);
        player.playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.6f, 0.8f);
        player.sendMessage(Component.translatable("factions.home.rested.gained", Component.text(minutes)));
        if (helper != null) {
            player.sendMessage(Component.translatable("factions.home.rested.helper", Component.text(helper.name()), HomeDialogs.perk(helper.perk())));
        } else if (!helpers.isEmpty()) {
            player.sendMessage(Component.translatable("factions.home.rested.choose").clickEvent(ClickEvent.runCommand("/hearth")));
        }
    }

    /** How many minutes a rest here lasts. */
    public int minutes(@NotNull Place place, @Nullable Resident helper) {
        return config.rested().minutes(place.faction() == null ? 0 : furnishings(place).size()) + (helper == null ? 0 : helper.perk().minutes());
    }

    /** The different kinds of furniture around a hearth. */
    public @NotNull List<Furnishing> furnishings(@NotNull Place place) {
        Set<Material> found = EnumSet.noneOf(Material.class);
        Block hearth = place.hearth();
        int radius = config.hearth().furnishingRadius();
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                if (!hearth.getWorld().isChunkLoaded(hearth.getX() + x >> 4, hearth.getZ() + z >> 4)) continue;
                for (int y = -FURNISHING_HEIGHT; y <= FURNISHING_HEIGHT; y++) {
                    found.add(hearth.getRelative(x, y, z).getType());
                }
            }
        }
        return config.furnishingsAmong(found);
    }

    public @Nullable Place placeAt(@NotNull Player player) {
        return placeAt(player, null);
    }

    private @Nullable Place placeAt(Player player, @Nullable Block known) {
        if (!config.enabled()) return null;
        Location location = player.getLocation();
        Faction town = null;
        if (places.innAt(location) == null) {
            town = ownTown(player);
            if (town == null) return null;
        }
        Block center = location.getBlock();
        int radius = config.hearth().radius();
        if (known != null && known.getWorld() == center.getWorld() && Math.abs(known.getX() - center.getX()) <= radius
                && Math.abs(known.getZ() - center.getZ()) <= radius && Math.abs(known.getY() - center.getY()) <= HEARTH_HEIGHT && burns(known)) {
            return new Place(known, town);
        }
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                if (!center.getWorld().isChunkLoaded(center.getX() + x >> 4, center.getZ() + z >> 4)) continue;
                for (int y = -HEARTH_HEIGHT; y <= HEARTH_HEIGHT; y++) {
                    Block block = center.getRelative(x, y, z);
                    if (burns(block)) return new Place(block, town);
                }
            }
        }
        return null;
    }

    private static boolean burns(Block block) {
        return switch (block.getType()) {
            case CAMPFIRE, SOUL_CAMPFIRE, FURNACE, SMOKER, BLAST_FURNACE -> block.getBlockData() instanceof Lightable light && light.isLit();
            case FIRE, SOUL_FIRE -> true;
            default -> false;
        };
    }

    /** The player's faction if they stand in a region it owns. */
    public @Nullable Faction ownTown(@NotNull Player player) {
        Faction faction = plugin.getFPlayerCache().getByPlayer(player).getFaction();
        Region region = faction == null ? null : plugin.getRegionManager().getRegionByPlayer(player);
        return region != null && region.getOwner() == faction ? faction : null;
    }

    /** Whether war pauses all effects at the moment. */
    public boolean isPaused() {
        return plugin.getCurrentWarPhase().isAllowPvP();
    }

    // Residents helping with a rest

    /** The residents who can help someone resting here: all who live in the town, or in an inn those the player rescued. */
    public @NotNull List<Resident> helpers(@NotNull Player player, @NotNull Place place) {
        Set<String> rescued = plugin.getFPlayerCache().getByPlayer(player).getRescuedResidents();
        return config.residents().values().stream().filter(resident -> place.faction() == null
                ? rescued.contains(resident.id()) : livesIn(place.faction(), resident.id())).toList();
    }

    private static @Nullable Resident helper(FPlayer fPlayer, List<Resident> helpers) {
        for (Resident resident : helpers) {
            if (resident.id().equals(fPlayer.getChosenResident())) return resident;
        }
        return helpers.size() == 1 ? helpers.getFirst() : null;
    }

    /** Remembers who should help with the player's rests. If the player is resting already, that resident helps right away. */
    public void choose(@NotNull Player player, @NotNull Resident resident) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        fPlayer.setChosenResident(resident.id());
        Place place = placeAt(player);
        if (place != null && fPlayer.isRested() && !isPaused() && helpers(player, place).contains(resident)) {
            grant(player, fPlayer, place);
        }
        fPlayer.saveUser();
    }

    public boolean livesIn(@NotNull Faction faction, @NotNull String resident) {
        Spot spot = places.town(faction.getId()).get(resident);
        return spot != null && isOwnedBy(spot, faction);
    }

    private boolean isOwnedBy(Spot spot, Faction faction) {
        Location location = spot.location();
        Region region = location == null ? null : plugin.getRegionManager().getRegionByLocation(location);
        return region != null && region.getOwner() == faction;
    }

    public boolean isActive(@NotNull FPlayer fPlayer) {
        return config.enabled() && fPlayer.isRested() && !isPaused();
    }

    private @Nullable Perk activePerk(FPlayer fPlayer) {
        String id = fPlayer.getRestingWith();
        Resident resident = id != null && isActive(fPlayer) ? config.residents().get(id) : null;
        return resident == null ? null : resident.perk();
    }

    double recovery(Player player) {
        return isActive(plugin.getFPlayerCache().getByPlayer(player)) ? config.rested().recovery() : 1;
    }

    double gallop(Player player) {
        Perk perk = activePerk(plugin.getFPlayerCache().getByPlayer(player));
        return perk == null ? 1 : Math.max(1, perk.gallop());
    }

    double professionXp(Player player, String job) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        Perk perk = activePerk(fPlayer);
        return 1 + (isActive(fPlayer) ? config.rested().professionXp() : 0) + (perk != null && perk.helps(job) ? perk.professionXp() : 0);
    }

    double craftingTime(Player player, String job) {
        Perk perk = activePerk(plugin.getFPlayerCache().getByPlayer(player));
        return perk != null && perk.helps(job) ? 1 - perk.craftingTimeSaved() : 1;
    }

    // Rescuing and inviting

    /** @return false if the player knew the resident already or there is no such resident */
    public boolean rescue(@NotNull FPlayer fPlayer, @NotNull String id) {
        Resident resident = config.residents().get(id);
        if (resident == null || !fPlayer.addRescuedResident(id)) return false;
        Player player = fPlayer.getPlayer();
        if (player != null) {
            player.sendMessage(Component.translatable("factions.home.rescued", Component.text(resident.name()))
                    .clickEvent(ClickEvent.runCommand("/hearth")));
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_CELEBRATE, 0.8f, 1);
        }
        return true;
    }

    /** Why the player cannot have the resident live where they stand, as a language key, or null if they can. */
    public @Nullable String inviteProblem(@NotNull Player player, @NotNull Resident resident) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        Faction town = ownTown(player);
        if (town == null) return "factions.home.invite.notAtHome";
        boolean settled = places.town(town.getId()).containsKey(resident.id());
        if (!fPlayer.getRescuedResidents().contains(resident.id()) && !(settled && town.isPrivileged(fPlayer))) {
            return "factions.home.invite.notRescued";
        }
        if (!settled && resident.gift().isNeeded() && Items.count(player, resident.gift().item()) < resident.gift().amount()) {
            return "factions.home.invite.noGift";
        }
        return null;
    }

    /** Lets a resident live where the player stands. Moving them within the town later is free. */
    public void invite(@NotNull Player player, @NotNull Resident resident) {
        String problem = inviteProblem(player, resident);
        if (problem != null) {
            player.sendMessage(Component.translatable(problem));
            return;
        }
        Faction town = ownTown(player);
        boolean settled = places.town(town.getId()).containsKey(resident.id());
        if (!settled && resident.gift().isNeeded()) {
            Items.take(player, resident.gift().item(), resident.gift().amount());
        }
        places.setTownResident(town.getId(), resident.id(), player.getLocation());
        if (!settled) {
            town.sendMessage(Component.translatable("factions.home.invite.movedIn", Component.text(resident.name())));
        }
        updateResidents();
    }

    /** Where the resident lives, as far as it matters to the player: their own town and the inns. */
    public @NotNull List<Component> homes(@NotNull Player player, @NotNull Resident resident) {
        List<Component> homes = new ArrayList<>();
        Faction faction = plugin.getFPlayerCache().getByPlayer(player).getFaction();
        if (faction != null && livesIn(faction, resident.id())) homes.add(Component.text(faction.getName()));
        if (places.inns().values().stream().anyMatch(inn -> inn.residents().containsKey(resident.id()))) {
            homes.add(Component.translatable("factions.home.inns"));
        }
        return homes;
    }

    // Residents in the world

    private void updateResidents() {
        Map<String, Npc> wanted = new HashMap<>();
        if (config.enabled()) {
            for (Inn inn : places.inns().values()) {
                inn.residents().forEach((id, spot) -> keep(wanted, "inn/" + inn.id() + "/" + id, id, inn, spot));
            }
            places.towns().forEach((factionId, residents) -> {
                Faction faction = plugin.getFactionCache().getById(factionId);
                if (faction == null) return;
                residents.forEach((id, spot) -> {
                    if (isOwnedBy(spot, faction)) keep(wanted, "town/" + factionId + "/" + id, id, null, spot);
                });
            });
        }
        npcs.forEach((key, npc) -> {
            if (wanted.get(key) != npc) npc.entity().remove();
        });
        npcs.clear();
        npcs.putAll(wanted);
        for (Npc npc : npcs.values()) {
            if (npc.inn() == null) continue;
            for (Player player : npc.entity().getWorld().getPlayers()) {
                boolean show = npc.spot().distanceSquared(player.getLocation()) < SHOW_RANGE_SQUARED
                        && plugin.getFPlayerCache().getByPlayer(player).getRescuedResidents().contains(npc.resident());
                if (show != player.canSee(npc.entity())) {
                    if (show) {
                        player.showEntity(plugin, npc.entity());
                    } else {
                        player.hideEntity(plugin, npc.entity());
                    }
                }
            }
        }
    }

    private void keep(Map<String, Npc> wanted, String key, String id, @Nullable Inn inn, Spot spot) {
        Resident resident = config.residents().get(id);
        Location location = spot.location();
        if (resident == null || location == null || !location.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) return;
        Npc current = npcs.get(key);
        if (current != null && current.entity().isValid() && current.spot().equals(spot)) {
            wanted.put(key, current);
            return;
        }
        Mannequin entity = location.getWorld().spawn(location, Mannequin.class, mannequin -> {
            mannequin.setPersistent(false);
            mannequin.setInvulnerable(true);
            mannequin.setImmovable(true);
            mannequin.setGravity(false);
            mannequin.setSilent(true);
            mannequin.setDescription(null);
            mannequin.customName(Component.text(resident.name(), NamedTextColor.GOLD));
            mannequin.setCustomNameVisible(true);
            mannequin.setVisibleByDefault(inn == null);
            if (!resident.skin().isBlank()) mannequin.setProfile(profile(resident));
        });
        wanted.put(key, new Npc(id, inn, spot, entity));
    }

    private static ResolvableProfile profile(Resident resident) {
        String json = "{\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/" + resident.skin() + "\"}}}";
        return ResolvableProfile.resolvableProfile()
                .uuid(UUID.nameUUIDFromBytes(("resident:" + resident.id()).getBytes(StandardCharsets.UTF_8)))
                .name("resident")
                .addProperty(new ProfileProperty("textures", Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8))))
                .build();
    }

    private void removeNpcs() {
        npcs.values().forEach(npc -> npc.entity().remove());
        npcs.clear();
    }

    // Events

    @EventHandler(ignoreCancelled = true)
    public void onInteract(PlayerInteractEntityEvent event) {
        Entity clicked = event.getRightClicked();
        for (Npc npc : npcs.values()) {
            if (!npc.entity().equals(clicked)) continue;
            event.setCancelled(true);
            Resident resident = config.residents().get(npc.resident());
            if (event.getHand() == EquipmentSlot.HAND && resident != null) HomeDialogs.showResident(event.getPlayer(), resident);
            return;
        }
    }

    @EventHandler
    public void onDisband(FactionDisbandEvent event) {
        places.removeTown(event.getFaction().getId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        rests.remove(event.getPlayer().getUniqueId());
    }
}

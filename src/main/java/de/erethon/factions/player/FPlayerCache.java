package de.erethon.factions.player;

import de.erethon.aergia.util.TickUtil;
import de.erethon.bedrock.user.UserCache;
import de.erethon.factions.Factions;
import de.erethon.factions.util.FLogger;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Keeps its own maps instead of those of {@link UserCache}, as those are not made for several threads.
 * Web requests and other tasks look up players too. Everyone gets the same object for a player.
 *
 * @author Fyreum
 */
public class FPlayerCache extends UserCache<FPlayer> {

    /** How long the state from the login may be used. A player is loaded right after it. */
    private static final long PRELOAD_MILLIS = 60_000;

    private record Preloaded(@Nullable String state, long time) {
    }

    private final Plugin plugin;
    private final Map<String, UUID> names = new ConcurrentHashMap<>();
    private final Map<UUID, FPlayer> players = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> unloads = new ConcurrentHashMap<>();
    private final Map<UUID, Preloaded> preloaded = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastSeen = new ConcurrentHashMap<>();

    public FPlayerCache(@NotNull JavaPlugin plugin) {
        super(plugin);
        this.plugin = plugin;
        setUnloadAfter(TickUtil.SECOND * 300);
    }

    @Override
    protected FPlayer getNewInstance(@NotNull OfflinePlayer offlinePlayer) {
        Player player = offlinePlayer.getPlayer();
        if (player != null) {
            FLogger.PLAYER.detail("Loading player '" + player.getUniqueId() + "' (" + player.getName() + ")");
            return new FPlayer(player);
        } else if (offlinePlayer.hasPlayedBefore()) {
            FPlayer loaded = new FPlayer(offlinePlayer.getUniqueId());
            FLogger.PLAYER.detail("Loaded offline player '" + offlinePlayer.getUniqueId() + "' (" + loaded.getLastName() + ")");
            return loaded;
        }
        return null;
    }

    /* Loading */

    @Override
    public void loadAll() {
        // Players are loaded lazily from Postgres when requested.
    }

    /** Runs on the login thread, so that joining does not wait for the database on the main thread. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        long now = System.currentTimeMillis();
        preloaded.values().removeIf(state -> now - state.time > PRELOAD_MILLIS);
        UUID uuid = event.getUniqueId();
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED || players.containsKey(uuid)) {
            return;
        }
        try {
            String state = Factions.get().getDatabaseManager().loadPlayerState(uuid).orElse(null);
            if (state != null) {
                preloaded.put(uuid, new Preloaded(state, now));
            }
        } catch (RuntimeException e) {
            FLogger.ERROR.log("Could not load player '" + uuid + "' ahead of time: " + e.getMessage());
        }
    }

    /** The state that was read during the login, if it is still fresh. It can only be used once. */
    @Nullable String takePreloaded(@NotNull UUID uuid) {
        Preloaded state = preloaded.remove(uuid);
        return state == null || System.currentTimeMillis() - state.time > PRELOAD_MILLIS ? null : state.state;
    }

    @Override
    public @NotNull FPlayer load(@NotNull Player player) {
        FPlayer fPlayer = add(player.getUniqueId(), getNewInstance(player));
        names.put(player.getName(), player.getUniqueId());
        return fPlayer;
    }

    @Override
    public @Nullable FPlayer load(@NotNull OfflinePlayer offlinePlayer) {
        Player player = offlinePlayer.getPlayer();
        if (player != null) {
            return load(player);
        }
        FPlayer loaded = getNewInstance(offlinePlayer);
        if (loaded == null) {
            return null;
        }
        UUID uuid = offlinePlayer.getUniqueId();
        FPlayer fPlayer = add(uuid, loaded);
        String name = fPlayer.getLastName().isEmpty() ? offlinePlayer.getName() : fPlayer.getLastName();
        if (name != null) {
            names.put(name, uuid);
        }
        scheduleUnload(uuid);
        return fPlayer;
    }

    /** Another thread may have been faster, then its object counts. */
    private FPlayer add(UUID uuid, FPlayer loaded) {
        FPlayer other = players.putIfAbsent(uuid, loaded);
        return other == null ? loaded : other;
    }

    /* Unloading */

    @Override
    public void unloadAll() {
        List.copyOf(players.keySet()).forEach(this::unload);
    }

    @Override
    public @Nullable FPlayer unload(@NotNull OfflinePlayer offlinePlayer) {
        return unload(offlinePlayer.getUniqueId());
    }

    private @Nullable FPlayer unload(UUID uuid) {
        FPlayer fPlayer = players.get(uuid);
        if (fPlayer != null) {
            // Saved before it is removed: who loads the player again right away waits for this state.
            fPlayer.saveIfUsed();
            players.remove(uuid, fPlayer);
        }
        names.values().removeIf(uuid::equals);
        return fPlayer;
    }

    /** The task only knows the ID. The scheduler keeps it for a while, and a player object would stay in memory with it. */
    private void scheduleUnload(UUID uuid) {
        BukkitTask task = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            unloads.remove(uuid);
            if (Bukkit.getPlayer(uuid) == null) {
                unload(uuid);
            }
        }, getUnloadAfter());
        BukkitTask old = unloads.put(uuid, task);
        if (old != null) {
            old.cancel();
        }
    }

    /* Saving */

    @Override
    public void saveAll() {
        players.values().forEach(FPlayer::saveIfUsed);
    }

    /** One save per player, to be run one after the other. */
    public @NotNull List<Runnable> saves() {
        List<Runnable> saves = new ArrayList<>();
        players.forEach((uuid, fPlayer) -> saves.add(() -> {
            if (players.get(uuid) == fPlayer) { // Otherwise there may be a newer state already
                fPlayer.saveIfUsed();
            }
        }));
        return saves;
    }

    /* Events */

    @Override
    @EventHandler
    public void onJoin(@NotNull PlayerJoinEvent event) {
        Player player = event.getPlayer();
        BukkitTask task = unloads.remove(player.getUniqueId());
        if (task != null) {
            task.cancel();
        }
        FPlayer fPlayer = getByPlayer(player);
        fPlayer.updatePlayer(player);
        names.put(player.getName(), player.getUniqueId());
        fPlayer.onJoin(event);
    }

    @Override
    @EventHandler
    public void onQuit(@NotNull PlayerQuitEvent event) {
        lastSeen.put(event.getPlayer().getUniqueId(), System.currentTimeMillis());
        FPlayer fPlayer = getByPlayerIfCached(event.getPlayer());
        if (fPlayer == null) {
            return;
        }
        fPlayer.onQuit(event);
        scheduleUnload(event.getPlayer().getUniqueId());
    }

    /* Getters */

    /** When a player was last online, 0 if never. Their file is only read once, this may be used from any thread. */
    public long getLastSeen(@NotNull UUID uuid) {
        if (Bukkit.getPlayer(uuid) != null) {
            return System.currentTimeMillis();
        }
        Long known = lastSeen.get(uuid);
        if (known == null) {
            known = Bukkit.getOfflinePlayer(uuid).getLastSeen();
            lastSeen.put(uuid, known);
        }
        return known;
    }

    /** The name a player had when they were last online, or their ID if this server never saw them. */
    public @NotNull String getLastKnownName(@NotNull UUID uuid) {
        FPlayer cached = getByUniqueIdIfCached(uuid);
        String name = cached == null ? null : cached.getLastName();
        if (name == null) name = Bukkit.getOfflinePlayer(uuid).getName();
        if (name == null && cached == null) {
            FPlayer loaded = getByUniqueId(uuid);
            if (loaded != null) name = loaded.getLastName();
        }
        return name == null ? uuid.toString() : name;
    }

    @Override
    public @Nullable FPlayer getByName(@NotNull String name) {
        UUID uuid = names.get(name);
        if (uuid != null) {
            return getByUniqueId(uuid);
        }
        // Players type these names. Looking up one the server has never seen would ask Mojang and hold the server until the answer is there.
        OfflinePlayer known = Bukkit.getOfflinePlayerIfCached(name);
        return known != null ? getByPlayer(known) : null;
    }

    @Override
    public @Nullable FPlayer getByNameIfCached(@NotNull String name) {
        UUID uuid = names.get(name);
        return uuid == null ? null : players.get(uuid);
    }

    @Override
    public @Nullable FPlayer getByUniqueId(@NotNull UUID uuid) {
        FPlayer cached = players.get(uuid);
        return cached != null ? cached : load(Bukkit.getOfflinePlayer(uuid));
    }

    @Override
    public @Nullable FPlayer getByUniqueIdIfCached(@NotNull UUID uuid) {
        return players.get(uuid);
    }

    @Override
    public @NotNull FPlayer getByPlayer(@NotNull Player player) {
        FPlayer cached = players.get(player.getUniqueId());
        return cached != null ? cached : load(player);
    }

    @Override
    public @Nullable FPlayer getByPlayer(@NotNull OfflinePlayer offlinePlayer) {
        FPlayer cached = players.get(offlinePlayer.getUniqueId());
        return cached != null ? cached : load(offlinePlayer);
    }

    @Override
    public @Nullable FPlayer getByPlayerIfCached(@NotNull OfflinePlayer offlinePlayer) {
        return players.get(offlinePlayer.getUniqueId());
    }

    @Override
    public @NotNull Set<FPlayer> getCachedUsers() {
        return new HashSet<>(players.values());
    }

    @Override
    public void forEach(@NotNull Consumer<FPlayer> action) {
        players.values().forEach(action);
    }

    @Override
    public int getCachedUsersAmount() {
        return players.size();
    }
}

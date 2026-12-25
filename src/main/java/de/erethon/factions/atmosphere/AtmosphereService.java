package de.erethon.factions.atmosphere;

import de.erethon.aergia.Aergia;
import de.erethon.factions.Factions;
import de.erethon.factions.region.deadlands.DeadLandsService;
import net.kyori.adventure.sound.Sound;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Gives biomes their own atmosphere: mist, light and drifting particles through a post effect, and voices of animals and
 * the land around the players. Colours, background sounds and music are part of the biomes in the datapack.
 */
public class AtmosphereService implements Listener {

    private static final int UPDATE_TICKS = 5;
    /** The map of moods is built again from time to time, for edits to biomes and terrain. */
    private static final int FORGET_TICKS = 20 * 60 * 10;
    private static final int DUSK = 12_800, DAWN = 23_200;
    private static final double MIN_DISTANCE = 12, MAX_DISTANCE = 30;
    private static final double MIN_VOLUME = 0.4, MAX_VOLUME = 0.75;

    private static final class Listening {
        final AtmosphereView view;
        double untilVoice = 5;
        double strength = Familiarity.ARRIVAL;

        Listening(Player player) {
            view = new AtmosphereView(player);
        }
    }

    private final Factions plugin;
    private final MoodMap map;
    private final Map<Player, Listening> players = new HashMap<>();
    private final Map<Player, Familiarity> familiarities = new HashMap<>();
    private int ticks;

    public AtmosphereService(@NotNull Factions plugin, @NotNull DeadLandsService deadLands) {
        this.plugin = plugin;
        map = new MoodMap(deadLands);
    }

    public void start() {
        if (!map.isEmpty()) {
            Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20, 1);
        }
    }

    public void shutdown() {
        players.values().forEach(listening -> listening.view.hide());
        players.clear();
    }

    private void tick() {
        if (++ticks % FORGET_TICKS == 0) {
            map.forget();
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            // Players take turns, so that their updates do not all fall on the same tick.
            if ((ticks + player.getEntityId()) % UPDATE_TICKS == 0) {
                Listening listening = players.computeIfAbsent(player, Listening::new);
                Location ear = player.getEyeLocation();
                Mood mood = map.getMood(player.getWorld(), ear.getBlockX(), ear.getBlockY(), ear.getBlockZ());
                Familiarity familiarity = familiarities.computeIfAbsent(player, p -> new Familiarity());
                familiarity.update(mood, UPDATE_TICKS / 20.0);
                if (mood != null) {
                    listening.strength = familiarity.getStrength(mood);
                }
                if (Aergia.inst().getEPlayerCache().getByPlayer(player).getSettings().isAtmosphere()) {
                    listening.view.update(map, listening.strength);
                } else {
                    listening.view.hide();
                }
                tickVoices(player, listening, ear, mood, familiarity);
            }
        }
    }

    private void tickVoices(Player player, Listening listening, Location ear, @Nullable Mood mood, Familiarity familiarity) {
        listening.untilVoice -= UPDATE_TICKS / 20.0;
        if (listening.untilVoice > 0) {
            return;
        }
        if (mood == null || ear.getBlock().getLightFromSky() < 5) {
            listening.untilVoice = 3;
            return;
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        // Those who stay for long hear voices less often, and more quietly.
        double known = familiarity.get(mood);
        listening.untilVoice = mood.pause(random.nextDouble()) * (1 + 1.5 * known);
        long time = player.getPlayerTime() % 24000;
        Mood.Voice voice = mood.pickVoice(time < DUSK || time > DAWN, random.nextDouble());
        double angle = random.nextDouble(Math.PI * 2), distance = random.nextDouble(MIN_DISTANCE, MAX_DISTANCE);
        player.playSound(Sound.sound(voice.sound(), Sound.Source.AMBIENT, (float) (random.nextDouble(MIN_VOLUME, MAX_VOLUME) * (1 - 0.35 * known)), (float) random.nextDouble(0.92, 1.08)),
                ear.getX() + Math.cos(angle) * distance, ear.getY() + (voice.high() ? random.nextDouble(4, 12) : 0), ear.getZ() + Math.sin(angle) * distance);
    }

    /* The client drops its entities in these cases. */

    /** The server saves the effects of the last session with the player, every one of them twice. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        event.getPlayer().postEffects().clear();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        forget(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        forget(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        players.remove(event.getPlayer());
        familiarities.remove(event.getPlayer());
    }

    private void forget(Player player) {
        Listening listening = players.remove(player);
        if (listening != null) {
            listening.view.hide();
        }
    }
}

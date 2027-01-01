package de.erethon.factions.region.deadlands;

import de.erethon.hecate.hint.Hint;
import de.erethon.hecate.hint.Hints;
import de.erethon.factions.Factions;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.LazyChunk;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionCache;
import de.erethon.factions.util.Visuals;
import io.papermc.paper.event.packet.PlayerChunkLoadEvent;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Lightable;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Runs all Dead Lands: the fog and what it does to players, the braziers, and the source.
 */
public class DeadLandsService implements Listener {

    private static final String INFO_ID = "factionsDeadLands";
    private static final int STEP_TICKS = 5;
    private static final Vector UP = new Vector(0, 1, 0);
    private static final Color FIRE_LIGHT = Color.fromRGB(0xFFB050);
    private static final Color SOUL_LIGHT = Color.fromRGB(0x4FB8C8);
    private static final Color SOURCE_LIGHT = Color.fromRGB(0xFFF3C8);
    /** Particles that are meant to be seen from the other end of a region. */
    private static final double FAR = 200;
    private static final float STEP_SECONDS = STEP_TICKS / 20f;

    private static final float KINDLE_SECONDS = 5;
    private static final float SOURCE_RECOVERY_SECONDS = 120;
    private static final int MAX_CHANNELERS = 5;
    private static final double CHANNEL_RANGE = 4.5;
    private static final double HINT_RANGE = 5;

    private static final double THREAT_RANGE = 7;
    private static final int MAX_THREATS = 5;
    private static final long DRAIN_PER_THREAT_MILLIS = 3000;

    /** This many blocks below the surface of the fog, warmth fades twice as fast as at the surface. */
    private static final double DOUBLE_DRAIN_DEPTH = 16;
    private static final float MAX_DEPTH_DRAIN = 3;
    /** Around the source, warmth never fades slower than this. */
    private static final float DEEP_DRAIN = 1.75f;
    /** Until enough braziers burn, the fog around the source kills within seconds. */
    private static final float SEALED_DRAIN = 9;
    private static final float WARDED_DRAIN = 0.4f;
    private static final double TRIAL_RANGE = 24;
    private static final float LIT_REFILL_SECONDS = 12;
    private static final float OUTSIDE_REFILL_SECONDS = 30;
    private static final float LOW_WARMTH = 0.25f;
    private static final int COLLAPSE_TICKS = 60;

    private static final int VISIBLE_CHUNKS = 16;
    private static final int MAX_SCANS = 8;

    private static final class Visitor {
        final DeadLandsView view;
        float warmth = 1;
        boolean collapsing;
        boolean lit;
        boolean wasExposed;
        boolean inDeadlyFog;
        @Nullable DeadLandsRegion visible;
        @Nullable BossBar bar;
        @Nullable Brazier brazier;
        @Nullable DeadLandsRegion source;

        Visitor(Player player) {
            view = new DeadLandsView(player);
        }

        boolean isChanneling() {
            return brazier != null || source != null;
        }

        void stopChannel() {
            brazier = null;
            source = null;
        }
    }

    private final Factions plugin;
    private final DeadLandsBiomes biomes = new DeadLandsBiomes();
    private final Map<Player, Visitor> visitors = new HashMap<>();
    /** Warmth of players who left, so that logging out does not warm anyone up. */
    private final Map<UUID, Float> leftWarmth = new HashMap<>();
    private final Set<LazyChunk> scanning = new HashSet<>();
    private List<DeadLandsRegion> regions = List.of();
    /** By the brazier or the region whose light it is. */
    private final Map<Object, LightWave> waves = new HashMap<>();
    private @Nullable BukkitTask task;
    private long ticks;

    public DeadLandsService(@NotNull Factions plugin) {
        this.plugin = plugin;
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20, 1);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
        }
        regions.forEach(biomes::restore);
        waves.values().forEach(LightWave::close);
        waves.clear();
        visitors.forEach((player, visitor) -> {
            visitor.view.hide();
            hideBar(player, visitor);
        });
        visitors.clear();
    }

    /* Regions */

    private void tick() {
        ticks++;
        if (ticks % 20 == 1) {
            findRegions();
        }
        if (regions.isEmpty() && visitors.isEmpty()) {
            return;
        }
        for (DeadLandsRegion region : regions) {
            if (ticks % 2 == 0) {
                scanTerrain(region);
                animate(region);
            }
            if (ticks % 20 == 0) {
                tickRegion(region);
            }
        }
        if (ticks % STEP_TICKS == 0) {
            Bukkit.getOnlinePlayers().forEach(this::tickPlayer);
            tickChannels();
        }
    }

    private void findRegions() {
        List<DeadLandsRegion> found = new ArrayList<>();
        for (RegionCache cache : plugin.getRegionManager()) {
            if (Bukkit.getWorld(cache.getWorldId()) == null) {
                continue;
            }
            for (Region region : cache) {
                if (region instanceof DeadLandsRegion deadLands) {
                    found.add(deadLands);
                }
            }
        }
        for (DeadLandsRegion region : regions) {
            // A changed region type creates a new object for the same region.
            if (found.stream().noneMatch(r -> r == region)) {
                biomes.restore(region);
            }
        }
        regions = found;
    }

    private void scanTerrain(DeadLandsRegion region) {
        LazyChunk next;
        while (scanning.size() < MAX_SCANS && (next = region.nextUnscannedChunk(scanning)) != null) {
            LazyChunk chunk = next;
            scanning.add(chunk);
            region.getWorld().getChunkAtAsync(chunk.getX(), chunk.getZ(), false).whenComplete((loaded, error) -> {
                scanning.remove(chunk);
                if (plugin.isEnabled()) {
                    region.setTerrain(chunk, loaded == null ? DeadLandsRegion.NO_TERRAIN : groundHeight(loaded));
                }
            });
        }
    }

    private static int groundHeight(Chunk chunk) {
        int[] heights = new int[16];
        for (int i = 0; i < heights.length; i++) {
            heights[i] = chunk.getWorld().getHighestBlockYAt((chunk.getX() << 4) + (i & 3) * 4 + 2, (chunk.getZ() << 4) + (i >> 2) * 4 + 2,
                    HeightMap.MOTION_BLOCKING_NO_LEAVES);
        }
        Arrays.sort(heights);
        return heights[5];
    }

    private void tickRegion(DeadLandsRegion region) {
        World world = region.getWorld();
        if (region.isCleared() && System.currentTimeMillis() >= region.getClearedUntil()) {
            creepBack(region);
        }
        for (Brazier brazier : List.copyOf(region.getBraziers())) {
            boolean loaded = world.isChunkLoaded(brazier.getX() >> 4, brazier.getZ() >> 4);
            if (loaded && brazier.isBurning()) {
                brazier.drain(countThreats(world, brazier) * DRAIN_PER_THREAT_MILLIS);
            }
            if (brazier.tick(world.getGameTime())) {
                onDoused(region, brazier);
            } else if (loaded) {
                showFire(world, brazier);
            }
        }
        Vector source = region.getSource();
        if (source != null && !region.isCleared() && world.isChunkLoaded(source.getBlockX() >> 4, source.getBlockZ() >> 4)) {
            Location center = center(region, source);
            Visuals.particles(center, 32, viewer -> {
                viewer.spawnParticle(Particle.REVERSE_PORTAL, center, 40, 0.4, 0.6, 0.4, 0.12);
                viewer.spawnParticle(Particle.SCULK_SOUL, center, 4, 1.2, 0.6, 1.2, 0.03);
                viewer.spawnParticle(Particle.LARGE_SMOKE, center, 12, 2, 0.4, 2, 0.02);
            });
            Visuals.pop(center, "shadow", "void", 1.2f, 2.4f, 19);
            Visuals.scatter(center, UP, "shadow", "shard", 5, 2.5, 0.5f, 18);
            if (ticks % 40 == 0) {
                world.playSound(center, Sound.ENTITY_WARDEN_HEARTBEAT, SoundCategory.AMBIENT, 2.5f, 0.5f);
            }
        }
    }

    /** Monsters tear at a fire, so it has to be guarded. */
    private static long countThreats(World world, Brazier brazier) {
        return Math.min(MAX_THREATS, brazier.center(world).getNearbyEntities(THREAT_RANGE, 4, THREAT_RANGE).stream()
                .filter(entity -> entity instanceof Enemy).count());
    }

    private static Location center(DeadLandsRegion region, Vector block) {
        return block.toLocation(region.getWorld()).add(0.5, 0.5, 0.5);
    }

    private static void showFire(World world, Brazier brazier) {
        Block block = world.getBlockAt(brazier.getX(), brazier.getY(), brazier.getZ());
        if (block.getBlockData() instanceof Lightable lightable && lightable.isLit() != brazier.isBurning()) {
            lightable.setLit(brazier.isBurning());
            block.setBlockData(lightable, false);
        }
        Location center = brazier.center(world);
        if (brazier.isBurning()) {
            double spread = brazier.getRadius() * 0.4;
            Location flames = center.clone().add(0, 0.5, 0), sparks = center.clone().add(0, 1.5, 0);
            Visuals.particles(center, 32, viewer -> {
                viewer.spawnParticle(Particle.FLAME, flames, 10, 0.2, 0.3, 0.2, 0.03);
                viewer.spawnParticle(Particle.LAVA, center, 2, 0.1, 0.1, 0.1, 0);
                viewer.spawnParticle(Particle.FIREFLY, sparks, 3, spread, 1, spread, 0);
            });
            Visuals.scatter(flames, UP, "bladeweaver", "flame", 4, 1.1, 0.5f, 18);
            world.playSound(center, Sound.BLOCK_CAMPFIRE_CRACKLE, SoundCategory.BLOCKS, 1.5f, 0.8f);
        } else {
            Location soul = center.clone().add(0, 0.6, 0);
            Visuals.particles(center, 32, viewer -> viewer.spawnParticle(Particle.SOUL, soul, 1, 0.15, 0.2, 0.15, 0.01));
            Visuals.scatter(soul, UP, "guardian", "shard", 1, 1, 0.3f, 18);
        }
    }

    /** Draws the ring that runs over the ground while a light grows or shrinks, and the wave from a broken source. */
    private void animate(DeadLandsRegion region) {
        waves.values().removeIf(LightWave::isOver);
        World world = region.getWorld();
        long now = world.getGameTime();
        for (Brazier brazier : region.getBraziers()) {
            if (brazier.isAnimating(now)) {
                boolean growing = brazier.isBurning();
                ring(brazier, brazier.center(world), brazier.currentRadius(now), growing ? Particle.FLAME : Particle.SOUL_FIRE_FLAME,
                        growing ? Particle.END_ROD : Particle.SMOKE, growing ? FIRE_LIGHT : SOUL_LIGHT);
            } else {
                endWave(brazier);
            }
        }
        if (region.getSource() != null && region.isSourceDying(now)) {
            ring(region, center(region, region.getSource()), (now - region.getFadeStart()) * 1.3f, Particle.END_ROD, Particle.CHERRY_LEAVES, SOURCE_LIGHT);
        } else {
            endWave(region);
        }
    }

    private void endWave(Object key) {
        LightWave wave = waves.remove(key);
        if (wave != null) {
            wave.close();
        }
    }

    /** @param key whose light it is */
    private void ring(Object key, Location center, float radius, Particle main, Particle accent, Color color) {
        if (radius < 1 || radius > 130 || !center.isChunkLoaded()) {
            endWave(key);
            return;
        }
        if (Visuals.isAvailable()) {
            LightWave wave = waves.get(key);
            if (wave == null || !wave.hasColor(color)) {
                endWave(key);
                waves.put(key, new LightWave(center, radius, color));
            } else {
                wave.radius(radius);
            }
        }
        World world = center.getWorld();
        List<Location> ring = new ArrayList<>();
        int points = Math.min(72, (int) (radius * 2.2f) + 6);
        double offset = ThreadLocalRandom.current().nextDouble(Math.PI);
        for (int i = 0; i < points; i++) {
            double angle = offset + Math.PI * 2 * i / points;
            Location point = center.clone().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
            if (!point.isChunkLoaded()) {
                continue;
            }
            double ground = world.getHighestBlockYAt(point, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1.2;
            if (Math.abs(ground - center.getY()) > radius + 4) {
                continue;
            }
            point.setY(ground);
            ring.add(point);
        }
        Visuals.particles(center, radius + FAR, viewer -> {
            for (int i = 0; i < ring.size(); i++) {
                viewer.spawnParticle(i % 4 == 0 ? accent : main, ring.get(i), 1, 0.1, 0.15, 0.1, 0.01, null, true);
            }
        });
    }

    /* Players */

    private void tickPlayer(Player player) {
        Location location = player.getLocation();
        long now = player.getWorld().getGameTime();
        DeadLandsRegion region = regionAt(location);
        Visitor visitor = visitors.get(player);
        if (visitor == null || ticks % 20 == 0) {
            DeadLandsRegion visible = region != null ? region : findVisible(location);
            if (visitor == null) {
                if (visible == null) {
                    return;
                }
                visitor = new Visitor(player);
                Float left = leftWarmth.remove(player.getUniqueId());
                visitor.warmth = left == null ? 1 : left;
                visitors.put(player, visitor);
            }
            visitor.visible = visible;
        } else if (region != null) {
            visitor.visible = region;
        }

        boolean mortal = !player.isDead() && (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE);
        boolean inFog = region != null && region.isInFog(location, now);
        visitor.lit = region != null && region.isLit(location, now);
        if (!visitor.collapsing) {
            updateWarmth(player, visitor, region, inFog && !visitor.lit && mortal);
        }
        visitor.view.update(visitor.visible, inFog, visitor.lit, visitor.warmth, now);
        if (visitor.visible != null && ticks % (STEP_TICKS * 2) == 0) {
            biomes.update(player, visitor.visible, now);
        }
        if (region != null && ticks % 20 == 0 && !visitor.isChanneling()) {
            showHint(player, region);
            Hints.show(player, Hint.DEAD_LANDS);
        }
        if (visitor.visible == null && visitor.warmth >= 1 && !visitor.collapsing) {
            visitors.remove(player);
        }
    }

    private void updateWarmth(Player player, Visitor visitor, @Nullable DeadLandsRegion region, boolean exposed) {
        Location location = player.getLocation();
        float before = visitor.warmth;
        if (exposed) {
            boolean deep = region.isDeep(location.getX(), location.getY(), location.getZ());
            boolean deadly = deep && !isSourceOpen(region) && DeadLandsMasteries.isLethalFor(player);
            if (deadly && !visitor.inDeadlyFog) {
                inform(player, Component.translatable("factions.deadLands.deadly"));
                player.playSound(location, Sound.ENTITY_WARDEN_NEARBY_CLOSEST, SoundCategory.AMBIENT, 1, 0.6f);
            }
            visitor.inDeadlyFog = deadly;
            float drain = depthDrain(region.getFogDepth(location));
            if (deep) {
                drain = Math.max(drain, deadly ? SEALED_DRAIN : DEEP_DRAIN);
            }
            if (DeadLandsMasteries.isWarded(player)) {
                drain *= WARDED_DRAIN;
            }
            visitor.warmth = Math.max(0, before - drain * STEP_SECONDS / Math.max(1, region.getWarmthSeconds()));
            if (!visitor.wasExposed) {
                player.playSound(location, Sound.AMBIENT_SOUL_SAND_VALLEY_MOOD, SoundCategory.AMBIENT, 0.8f, 0.7f);
                if (before >= 1) {
                    player.showTitle(Title.title(Component.empty(), Component.translatable("factions.deadLands.enter"),
                            Title.Times.times(Duration.ofMillis(600), Duration.ofSeconds(3), Duration.ofSeconds(1))));
                }
            }
            if (visitor.warmth < LOW_WARMTH && ticks % (visitor.warmth < 0.1f ? 15 : 30) == 0) {
                player.playSound(location, Sound.ENTITY_WARDEN_HEARTBEAT, SoundCategory.PLAYERS, 1, 0.9f);
            }
            if (before >= LOW_WARMTH && visitor.warmth < LOW_WARMTH) {
                inform(player, Component.translatable("factions.deadLands.warmthLow"));
            }
        } else {
            visitor.warmth = Math.min(1, before + STEP_SECONDS / (visitor.lit ? LIT_REFILL_SECONDS : OUTSIDE_REFILL_SECONDS));
        }
        visitor.wasExposed = exposed;
        if (visitor.warmth >= 1) {
            hideBar(player, visitor);
            return;
        }
        if (visitor.bar == null) {
            visitor.bar = BossBar.bossBar(Component.translatable("factions.deadLands.warmth"), 1, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
            player.showBossBar(visitor.bar);
        }
        visitor.bar.progress(visitor.warmth);
        if (player.hasMetadata(PACK_LOADED_MARKER)) {
            // The pack hides pink bars; the painted bar is drawn as the name instead.
            int mood = visitor.warmth < LOW_WARMTH ? 2 : exposed ? 1 : 0;
            visitor.bar.color(BossBar.Color.PINK);
            visitor.bar.name(paintedWarmth(player, visitor.warmth, mood));
        } else {
            visitor.bar.color(visitor.warmth < LOW_WARMTH ? BossBar.Color.RED : exposed ? BossBar.Color.BLUE : BossBar.Color.YELLOW);
            visitor.bar.name(Component.translatable("factions.deadLands.warmth"));
        }
        if (visitor.warmth <= 0) {
            collapse(player, visitor);
        }
    }

    static float depthDrain(double depth) {
        return (float) Math.clamp(1 + depth / DOUBLE_DRAIN_DEPTH, 1, MAX_DEPTH_DRAIN);
    }

    private static final String PACK_LOADED_MARKER = "erethon_skill_vfx_loaded";
    private static final Key WARMTH_FONT = Key.key("factions", "warmth");
    private static final int[] WARMTH_ROWS = {0xE320, 0xE340, 0xE360};
    private static final TextColor[] WARMTH_TEXT = {TextColor.color(0xF2C77A), TextColor.color(0xB9DCEB), TextColor.color(0xE8735A)};

    private static Component paintedWarmth(Player player, float warmth, int mood) {
        int step = Math.round(Math.clamp(warmth, 0, 1) * 20);
        String label = player.locale().getLanguage().equals("de") ? "Wärme" : "Warmth";
        return Component.empty().font(WARMTH_FONT).shadowColor(ShadowColor.shadowColor(0xC00E1117))
                .append(Component.text("\uE310 ", NamedTextColor.WHITE).shadowColor(ShadowColor.none()))
                .append(Component.text(Character.toString(WARMTH_ROWS[mood] + step), NamedTextColor.WHITE).shadowColor(ShadowColor.none()))
                .append(Component.text("  " + label, WARMTH_TEXT[mood]));
    }

    private static void hideBar(Player player, Visitor visitor) {
        if (visitor.bar != null) {
            player.hideBossBar(visitor.bar);
            visitor.bar = null;
        }
    }

    /** The cold wins: the player faints and wakes up at a respawn point, but keeps everything. */
    private void collapse(Player player, Visitor visitor) {
        visitor.collapsing = true;
        visitor.stopChannel();
        player.leaveVehicle();
        player.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, COLLAPSE_TICKS + 60, 0, false, false, false));
        player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, COLLAPSE_TICKS + 40, 0, false, false, false));
        player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, COLLAPSE_TICKS, 6, false, false, false));
        player.playSound(player.getLocation(), Sound.ENTITY_WARDEN_SONIC_CHARGE, SoundCategory.PLAYERS, 1, 0.5f);
        player.showTitle(Title.title(Component.translatable("factions.deadLands.collapse.title"), Component.translatable("factions.deadLands.collapse.subtitle"),
                Title.Times.times(Duration.ofSeconds(1), Duration.ofSeconds(4), Duration.ofSeconds(2))));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (visitors.get(player) != visitor || !visitor.collapsing) {
                return; // Logged out, or died in the meantime.
            }
            visitor.collapsing = false;
            visitor.warmth = 1;
            if (player.isDead()) {
                return;
            }
            Location target = Bukkit.getPluginManager().isPluginEnabled("QuestsXL") ? DeadLandsRespawn.find(player) : null;
            player.setFallDistance(0);
            player.teleportAsync(target != null ? target : player.getWorld().getSpawnLocation());
        }, COLLAPSE_TICKS);
    }

    private @Nullable DeadLandsRegion regionAt(Location location) {
        return plugin.getRegionManager().getRegionByLocation(location) instanceof DeadLandsRegion region ? region : null;
    }

    /** Whether monsters should not appear here: the region is cleared, or a brazier burns nearby. */
    public boolean keepsMonstersAway(@NotNull Location location) {
        DeadLandsRegion region = regionAt(location);
        return region != null && region.isCleared() || lightAt(location) != null;
    }

    /** @return the burning brazier whose light reaches this place, or null. The light may reach beyond the region. */
    public @Nullable Brazier lightAt(@NotNull Location location) {
        for (DeadLandsRegion region : regions) {
            if (!region.getWorldId().equals(location.getWorld().getUID())) {
                continue;
            }
            long now = location.getWorld().getGameTime();
            for (Brazier brazier : region.getBraziers()) {
                if (brazier.isBurning() && brazier.lights(location, now)) {
                    return brazier;
                }
            }
        }
        return null;
    }

    /** Whether a chunk belongs to a region with its own biomes, fog and sounds. */
    public boolean covers(@NotNull World world, int chunkX, int chunkZ) {
        LazyChunk chunk = new LazyChunk(chunkX, chunkZ);
        return regions.stream().anyMatch(region -> region.getWorldId().equals(world.getUID()) && region.getChunks().contains(chunk));
    }

    private @Nullable DeadLandsRegion findVisible(Location location) {
        int px = location.getBlockX() >> 4, pz = location.getBlockZ() >> 4;
        DeadLandsRegion nearest = null;
        int best = VISIBLE_CHUNKS * VISIBLE_CHUNKS;
        for (DeadLandsRegion region : regions) {
            if (!region.getWorldId().equals(location.getWorld().getUID())) {
                continue;
            }
            for (LazyChunk chunk : region.getChunks()) {
                int dx = chunk.getX() - px, dz = chunk.getZ() - pz;
                if (dx * dx + dz * dz < best) {
                    best = dx * dx + dz * dz;
                    nearest = region;
                }
            }
        }
        return nearest;
    }

    private List<Player> playersIn(DeadLandsRegion region) {
        return region.getWorld().getPlayers().stream().filter(player -> regionAt(player.getLocation()) == region).toList();
    }

    private void inform(Player player, Component message) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        if (fPlayer != null) {
            fPlayer.updateOrSendActionBarCenter(INFO_ID, p -> message, 40);
        }
    }

    private void inform(DeadLandsRegion region, Component message) {
        playersIn(region).forEach(player -> inform(player, message));
    }

    /* Braziers and source */

    private void showHint(Player player, DeadLandsRegion region) {
        Location location = player.getLocation();
        for (Brazier brazier : region.getBraziers()) {
            if (brazier.center(location.getWorld()).distanceSquared(location) < HINT_RANGE * HINT_RANGE) {
                long seconds = brazier.remainingSeconds();
                inform(player, brazier.canKindle() ? Component.translatable("factions.deadLands.brazier.hint")
                        : Component.translatable("factions.deadLands.brazier.burning", Component.text(String.format("%d:%02d", seconds / 60, seconds % 60))));
                return;
            }
        }
        if (!region.isCleared() && region.getSource() != null && center(region, region.getSource()).distanceSquared(location) < HINT_RANGE * HINT_RANGE) {
            inform(player, sourceHint(region));
        }
    }

    private static boolean isSourceOpen(DeadLandsRegion region) {
        return !region.isCleared() && region.getSource() != null && region.countBurningBraziers() >= region.getRequiredBraziers();
    }

    private static Component sourceHint(DeadLandsRegion region) {
        return isSourceOpen(region)
                ? Component.translatable("factions.deadLands.source.hint")
                : Component.translatable("factions.deadLands.source.protected",
                        Component.text(region.countBurningBraziers()), Component.text(region.getRequiredBraziers()));
    }

    // Runs first and takes the click, so neither vanilla nor a combat skill reacts to it.
    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        DeadLandsRegion region = block == null || regions.isEmpty() ? null : regionAt(block.getLocation());
        if (region == null) {
            return;
        }
        Vector clicked = block.getLocation().toVector();
        Brazier brazier = region.getBraziers().stream().filter(b -> b.isAt(clicked)).findFirst().orElse(null);
        boolean source = clicked.equals(region.getSource());
        Player player = event.getPlayer();
        if (brazier == null && !source || player.getGameMode() == GameMode.CREATIVE && event.getAction().isLeftClick()) {
            return; // In creative mode, the team can still remove the block.
        }
        event.setCancelled(true);
        Visitor visitor = visitors.get(player);
        if (event.getHand() != EquipmentSlot.HAND || !event.getAction().isRightClick() || visitor == null || visitor.collapsing) {
            return;
        }
        if (brazier != null) {
            if (brazier.canKindle()) {
                visitor.stopChannel();
                visitor.brazier = brazier;
                player.playSound(player.getLocation(), Sound.ITEM_FLINTANDSTEEL_USE, SoundCategory.BLOCKS, 1, 0.7f);
            }
        } else if (isSourceOpen(region)) {
            visitor.stopChannel();
            visitor.source = region;
            player.playSound(player.getLocation(), Sound.BLOCK_SCULK_SHRIEKER_SHRIEK, SoundCategory.BLOCKS, 0.7f, 0.6f);
        } else if (!region.isCleared()) {
            inform(player, sourceHint(region));
        }
    }

    private void tickChannels() {
        Map<Brazier, List<Player>> kindling = new HashMap<>();
        Map<DeadLandsRegion, List<Player>> breaking = new HashMap<>();
        visitors.forEach((player, visitor) -> {
            if (!visitor.isChanneling()) {
                return;
            }
            DeadLandsRegion region = regionAt(player.getLocation());
            Location target = region == null ? null : visitor.brazier != null ? visitor.brazier.center(region.getWorld())
                    : region.getSource() != null ? center(region, region.getSource()) : null;
            if (target == null || player.isDead() || target.distanceSquared(player.getEyeLocation()) > CHANNEL_RANGE * CHANNEL_RANGE) {
                visitor.stopChannel();
            } else if (visitor.brazier != null) {
                kindling.computeIfAbsent(visitor.brazier, b -> new ArrayList<>()).add(player);
            } else {
                breaking.computeIfAbsent(visitor.source, r -> new ArrayList<>()).add(player);
            }
        });
        for (DeadLandsRegion region : regions) {
            for (Brazier brazier : region.getBraziers()) {
                tickKindling(region, brazier, kindling.getOrDefault(brazier, List.of()));
            }
            tickSource(region, breaking.getOrDefault(region, List.of()));
        }
    }

    private void tickKindling(DeadLandsRegion region, Brazier brazier, List<Player> players) {
        if (players.isEmpty()) {
            brazier.addKindling(-STEP_SECONDS / KINDLE_SECONDS);
            return;
        }
        Location center = brazier.center(region.getWorld());
        float progress = brazier.addKindling(Math.min(players.size(), MAX_CHANNELERS) * STEP_SECONDS / KINDLE_SECONDS);
        for (Player player : players) {
            beam(player, center, Particle.FLAME, "bladeweaver");
            inform(player, Component.translatable("factions.deadLands.brazier.kindling", progressBar(progress)));
        }
        center.getWorld().playSound(center, Sound.ITEM_FIRECHARGE_USE, SoundCategory.BLOCKS, 0.25f + progress * 0.5f, 0.5f + progress);
        if (progress >= 1) {
            players.forEach(player -> visitors.get(player).stopChannel());
            ignite(region, brazier);
        }
    }

    private void tickSource(DeadLandsRegion region, List<Player> players) {
        if (players.isEmpty() || !isSourceOpen(region)) {
            region.addSourceDamage(-STEP_SECONDS / SOURCE_RECOVERY_SECONDS);
            for (Player player : players) {
                visitors.get(player).stopChannel();
                inform(player, sourceHint(region));
            }
            return;
        }
        Location center = center(region, region.getSource());
        float progress = region.addSourceDamage(Math.min(players.size(), MAX_CHANNELERS) * STEP_SECONDS / Math.max(1, region.getSourceSeconds()));
        for (Player player : players) {
            beam(player, center, Particle.END_ROD, "hierophant");
            inform(player, Component.translatable("factions.deadLands.source.breaking", progressBar(progress)));
        }
        if (ticks % 20 == 0) {
            center.getWorld().playSound(center, Sound.BLOCK_SCULK_CATALYST_BREAK, SoundCategory.BLOCKS, 2, 0.5f + progress * 0.5f);
            Visuals.particles(center, 32, viewer -> viewer.spawnParticle(Particle.SCULK_CHARGE_POP, center, (int) (10 + progress * 50), 0.6, 0.6, 0.6, 0.15));
            Visuals.scatter(center, null, "hierophant", "shard", (int) (2 + progress * 8), 2, 0.4f, 10);
        }
        if (progress >= 1) {
            players.forEach(player -> visitors.get(player).stopChannel());
            for (Player player : playersIn(region)) {
                // Those who guard the others while they break the source took part, too.
                if (!player.isDead() && (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE)
                        && player.getLocation().distanceSquared(center) < TRIAL_RANGE * TRIAL_RANGE) {
                    DeadLandsMasteries.completeSourceTrial(player);
                }
            }
            clear(region);
        }
    }

    private static Component progressBar(float progress) {
        int filled = Math.round(progress * 20);
        return Component.translatable("factions.deadLands.progress", Component.text("|".repeat(filled)), Component.text("|".repeat(20 - filled)));
    }

    private static void beam(Player player, Location target, Particle particle, String theme) {
        Location from = player.getLocation().add(0, 1.1, 0);
        Vector path = target.toVector().subtract(from.toVector());
        Visuals.particles(from, 32, viewer -> {
            for (int i = 1; i <= 6; i++) {
                viewer.spawnParticle(particle, from.clone().add(path.clone().multiply(i / 6.0)), 1, 0.05, 0.05, 0.05, 0.005);
            }
        });
        Visuals.ray(player, from, target.toVector(), theme, STEP_TICKS);
    }

    public void ignite(@NotNull DeadLandsRegion region, @NotNull Brazier brazier) {
        World world = region.getWorld();
        boolean fresh = !brazier.isBurning();
        brazier.ignite(world.getGameTime());
        region.saveData();
        Location center = brazier.center(world);
        if (center.isChunkLoaded()) {
            showFire(world, brazier);
            world.playSound(center, Sound.ENTITY_BLAZE_SHOOT, SoundCategory.BLOCKS, 2, 0.6f);
            if (fresh) {
                Location flames = center.clone().add(0, 1, 0);
                world.playSound(center, Sound.BLOCK_BEACON_ACTIVATE, SoundCategory.BLOCKS, 4, 0.8f);
                world.playSound(center, Sound.ITEM_TOTEM_USE, SoundCategory.BLOCKS, 0.8f, 0.6f);
                Visuals.particles(center, FAR, viewer -> {
                    viewer.spawnParticle(Particle.FLASH, flames, 1, 0, 0, 0, 0, FIRE_LIGHT, true);
                    viewer.spawnParticle(Particle.FLAME, flames, 160, 0.3, 0.8, 0.3, 0.22, null, true);
                    viewer.spawnParticle(Particle.LAVA, center, 30, 0.4, 0.2, 0.4, 0);
                    viewer.spawnParticle(Particle.CAMPFIRE_SIGNAL_SMOKE, flames, 8, 0.3, 0.2, 0.3, 0.02, null, true);
                });
                Visuals.pop(flames, "bladeweaver", "flare", 1, 7, 8);
                Visuals.scatter(flames, UP, "bladeweaver", "flame", 16, 5, 1, 18);
                Visuals.ring(flames, "bladeweaver", 5, 14);
            }
        }
        if (fresh) {
            inform(region, Component.translatable("factions.deadLands.brazier.lit",
                    Component.text(region.countBurningBraziers()), Component.text(region.getBraziers().size())));
        }
    }

    public void douse(@NotNull DeadLandsRegion region, @NotNull Brazier brazier) {
        if (brazier.isBurning()) {
            brazier.douse(region.getWorld().getGameTime());
            onDoused(region, brazier);
        }
    }

    private void onDoused(DeadLandsRegion region, Brazier brazier) {
        World world = region.getWorld();
        region.saveData();
        Location center = brazier.center(world);
        if (center.isChunkLoaded()) {
            Location smoke = center.clone().add(0, 0.8, 0);
            showFire(world, brazier);
            world.playSound(center, Sound.BLOCK_FIRE_EXTINGUISH, SoundCategory.BLOCKS, 2, 0.6f);
            world.playSound(center, Sound.PARTICLE_SOUL_ESCAPE, SoundCategory.BLOCKS, 4, 0.5f);
            Visuals.particles(center, 32, viewer -> {
                viewer.spawnParticle(Particle.SOUL, smoke, 40, 0.4, 0.6, 0.4, 0.08);
                viewer.spawnParticle(Particle.LARGE_SMOKE, smoke, 60, 0.4, 0.6, 0.4, 0.05);
            });
            Visuals.scatter(smoke, UP, "guardian", "shard", 10, 3, 0.5f, 18);
        }
        inform(region, Component.translatable("factions.deadLands.brazier.out"));
    }

    /** Breaks the source, which lifts the fog from the whole region for a while. */
    public void clear(@NotNull DeadLandsRegion region) {
        World world = region.getWorld();
        region.clear(world.getGameTime(), region.getClearedMinutes());
        Title title = Title.title(Component.translatable("factions.deadLands.cleared.title"), Component.translatable("factions.deadLands.cleared.subtitle"),
                Title.Times.times(Duration.ofSeconds(1), Duration.ofSeconds(5), Duration.ofSeconds(2)));
        for (Player player : playersIn(region)) {
            player.showTitle(title);
            player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, SoundCategory.AMBIENT, 1, 0.8f);
        }
        if (region.getSource() == null) {
            return;
        }
        Location center = center(region, region.getSource());
        if (center.isChunkLoaded()) {
            world.playSound(center, Sound.ENTITY_WITHER_DEATH, SoundCategory.AMBIENT, 6, 0.6f);
            world.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.BLOCKS, 6, 0.5f);
            Visuals.particles(center, FAR, viewer -> {
                viewer.spawnParticle(Particle.EXPLOSION_EMITTER, center, 3, 1, 1, 1, 0, null, true);
                viewer.spawnParticle(Particle.END_ROD, center, 300, 0.5, 1.5, 0.5, 0.35, null, true);
                viewer.spawnParticle(Particle.SCULK_SOUL, center, 80, 1, 1, 1, 0.15, null, true);
            });
            Visuals.pop(center, "hierophant", "flare", 2, 14, 12);
            Visuals.pop(center, "shadow", "void", 4, 0.1f, 14);
            Visuals.scatter(center, null, "hierophant", "shard", 24, 12, 1.2f, 24);
            Visuals.ring(center, "hierophant", 12, 18);
        }
    }

    /** Lets the fog return, slowly and starting at the source. */
    public void creepBack(@NotNull DeadLandsRegion region) {
        region.creepBack(region.getWorld().getGameTime());
        for (Player player : playersIn(region)) {
            player.sendMessage(Component.translatable("factions.deadLands.returns"));
            player.playSound(player.getLocation(), Sound.ENTITY_WARDEN_EMERGE, SoundCategory.AMBIENT, 0.6f, 0.5f);
        }
    }

    /* Events */

    @EventHandler
    public void onChunkSent(PlayerChunkLoadEvent event) {
        RegionCache cache = regions.isEmpty() ? null : plugin.getRegionManager().getCache(event.getWorld());
        if (cache == null) {
            return;
        }
        LazyChunk chunk = new LazyChunk(event.getChunk().getX(), event.getChunk().getZ());
        biomes.onChunkSent(event.getPlayer(), cache.getByChunk(chunk) instanceof DeadLandsRegion region ? region : null, chunk,
                event.getWorld().getGameTime());
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && event.getFinalDamage() > 0) {
            Visitor visitor = visitors.get(player);
            if (visitor != null && visitor.isChanneling()) {
                visitor.stopChannel();
                inform(player, Component.translatable("factions.deadLands.interrupted"));
            }
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Visitor visitor = visitors.get(event.getPlayer());
        if (visitor != null) {
            visitor.view.hide();
            visitor.stopChannel();
            visitor.warmth = 1;
            visitor.collapsing = false;
        }
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        biomes.forget(event.getPlayer());
        Visitor visitor = visitors.get(event.getPlayer());
        if (visitor != null) {
            visitor.view.hide();
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onTeleport(PlayerTeleportEvent event) {
        Visitor visitor = visitors.get(event.getPlayer());
        if (visitor != null) {
            visitor.stopChannel();
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        biomes.forget(event.getPlayer());
        Visitor visitor = visitors.remove(event.getPlayer());
        if (visitor != null && visitor.warmth < 1) {
            leftWarmth.put(event.getPlayer().getUniqueId(), visitor.warmth);
        }
    }
}

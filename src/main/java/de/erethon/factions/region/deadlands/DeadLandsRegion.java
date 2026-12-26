package de.erethon.factions.region.deadlands;

import de.erethon.factions.region.LazyChunk;
import de.erethon.factions.region.PvERegion;
import de.erethon.factions.region.RegionCache;
import org.bukkit.Location;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Land under a deadly fog. The fog lies in the low ground, so hills stand out of it. Braziers push it back for a while,
 * and destroying the source clears the whole region for some hours before the fog creeps back.
 */
public class DeadLandsRegion extends PvERegion {

    /** Terrain value of a chunk that does not exist in the world. */
    public static final int NO_TERRAIN = Integer.MIN_VALUE;

    static final int UNCHANGED = 0;
    static final int IN_BLOOM = 1;

    static final int CLEAR_SECONDS = 12;
    static final int CREEP_SECONDS = 240;
    static final int SOURCE_RADIUS = 22;
    private static final double CLEAR_WAVE_SPEED = 26.0 / 20;
    // Reaches about 1200 blocks by the time the fog is back at full strength.
    private static final double CREEP_WAVE_SPEED = 1200.0 / (CREEP_SECONDS * 20);
    private static final int DEEP_RADIUS = 56;
    private static final int SOURCE_DYING_TICKS = 200;
    private static final int TERRAIN_REACH = 4;

    private int fogThickness = 16;
    private int fogTop = NO_TERRAIN;
    private int warmthSeconds = 180;
    private int clearedMinutes = 240;
    private int sourceSeconds = 60;
    private int requiredBraziers = -1;
    private final List<Brazier> braziers = new ArrayList<>();
    private @Nullable Vector source;
    private long clearedUntil;

    private final Map<LazyChunk, Integer> terrain = new HashMap<>();
    private final Map<LazyChunk, Integer> fogTops = new HashMap<>();

    /* Runtime state, in game time */
    private long fadeStart = Long.MIN_VALUE / 2;
    private float sourceDamage;
    private int lookVersion;

    public DeadLandsRegion(@NotNull RegionCache regionCache, @NotNull File file, int id, @NotNull String name, @Nullable String description) {
        super(regionCache, file, id, name, description);
    }

    public DeadLandsRegion(@NotNull RegionCache regionCache, @NotNull File file) throws NumberFormatException {
        super(regionCache, file);
    }

    /* Serialization */

    @Override
    public void load() {
        super.load();
        fogThickness = config.getInt("deadLands.fogThickness", fogThickness);
        fogTop = config.getInt("deadLands.fogTop", fogTop);
        warmthSeconds = config.getInt("deadLands.warmthSeconds", warmthSeconds);
        clearedMinutes = config.getInt("deadLands.clearedMinutes", clearedMinutes);
        sourceSeconds = config.getInt("deadLands.sourceSeconds", sourceSeconds);
        requiredBraziers = config.getInt("deadLands.requiredBraziers", requiredBraziers);
        clearedUntil = config.getLong("deadLands.clearedUntil", clearedUntil);
        braziers.clear();
        for (Map<?, ?> map : config.getMapList("deadLands.braziers")) {
            braziers.add(Brazier.deserialize(map));
        }
        if (config.isConfigurationSection("deadLands.source")) {
            source = new Vector(config.getInt("deadLands.source.x"), config.getInt("deadLands.source.y"), config.getInt("deadLands.source.z"));
        }
        terrain.clear();
        for (String entry : config.getString("deadLands.terrain", "").split(";")) {
            String[] parts = entry.split(",");
            if (parts.length == 3) {
                terrain.put(new LazyChunk(Integer.parseInt(parts[0]), Integer.parseInt(parts[1])), Integer.parseInt(parts[2]));
            }
        }
    }

    @Override
    protected void serializeData() {
        super.serializeData();
        if (braziers == null) {
            return; // Called by the super constructor of a new region.
        }
        config.set("deadLands.fogThickness", fogThickness);
        config.set("deadLands.fogTop", fogTop == NO_TERRAIN ? null : fogTop);
        config.set("deadLands.warmthSeconds", warmthSeconds);
        config.set("deadLands.clearedMinutes", clearedMinutes);
        config.set("deadLands.sourceSeconds", sourceSeconds);
        config.set("deadLands.requiredBraziers", requiredBraziers);
        config.set("deadLands.clearedUntil", clearedUntil);
        config.set("deadLands.braziers", braziers.stream().map(Brazier::serialize).toList());
        config.set("deadLands.source", null);
        if (source != null) {
            config.set("deadLands.source.x", source.getBlockX());
            config.set("deadLands.source.y", source.getBlockY());
            config.set("deadLands.source.z", source.getBlockZ());
        }
        StringBuilder heights = new StringBuilder();
        terrain.forEach((chunk, height) -> heights.append(chunk.getX()).append(',').append(chunk.getZ()).append(',').append(height).append(';'));
        config.set("deadLands.terrain", heights.toString());
    }

    /* Fog */

    /** @return a chunk whose ground height is not known yet, or null if the fog is ready */
    @Nullable LazyChunk nextUnscannedChunk(@NotNull Set<LazyChunk> pending) {
        for (LazyChunk chunk : getChunks()) {
            if (!terrain.containsKey(chunk) && !pending.contains(chunk)) {
                return chunk;
            }
        }
        return null;
    }

    void setTerrain(@NotNull LazyChunk chunk, int height) {
        terrain.put(chunk, height);
        if (terrain.keySet().containsAll(getChunks())) {
            refreshFog();
            saveData();
        }
    }

    public void rescanTerrain() {
        terrain.clear();
        refreshFog();
    }

    void refreshFog() {
        fogTops.clear();
        lookVersion++;
    }

    /** The height of the fog surface in this chunk, or {@link #NO_TERRAIN} if there is none. */
    public int getFogTop(@NotNull LazyChunk chunk) {
        if (fogTop != NO_TERRAIN) {
            return fogTop;
        }
        return fogTops.computeIfAbsent(chunk, this::computeFogTop);
    }

    /** Follows the valley floors: averages the lower part of the surrounding ground, so hills stay above the fog. */
    private int computeFogTop(LazyChunk chunk) {
        int size = TERRAIN_REACH * 2 + 1;
        int[] heights = new int[size * size];
        int count = 0;
        for (int dx = -TERRAIN_REACH; dx <= TERRAIN_REACH; dx++) {
            for (int dz = -TERRAIN_REACH; dz <= TERRAIN_REACH; dz++) {
                Integer height = terrain.get(new LazyChunk(chunk.getX() + dx, chunk.getZ() + dz));
                if (height != null && height != NO_TERRAIN) {
                    heights[count++] = height;
                }
            }
        }
        if (count == 0) {
            return NO_TERRAIN;
        }
        Arrays.sort(heights, 0, count);
        int lower = Math.max(1, (int) Math.ceil(count * 0.45));
        return (int) Math.round(Arrays.stream(heights, 0, lower).average().orElseThrow()) + fogThickness;
    }

    /** How much of the fog is there right now, from 0 to 1. */
    public float getStrength(long gameTime) {
        float progress = fadeProgress(gameTime);
        progress = progress * progress * (3 - 2 * progress);
        return isCleared() ? 1 - progress : progress;
    }

    private float fadeProgress(long gameTime) {
        return Math.clamp((gameTime - fadeStart) / (fadeSeconds() * 20f), 0, 1);
    }

    int fadeSeconds() {
        return isCleared() ? CLEAR_SECONDS : CREEP_SECONDS;
    }

    long getFadeStart() {
        return fadeStart;
    }

    boolean isFading(long gameTime) {
        return fadeProgress(gameTime) < 1;
    }

    /** Whether this chunk currently looks dead. The change runs outwards from the source in both directions. */
    boolean isDead(@NotNull LazyChunk chunk, long gameTime) {
        if (source == null) {
            return getStrength(gameTime) > 0.5f;
        }
        double distance = Math.hypot((chunk.getX() << 4) + 8 - source.getX(), (chunk.getZ() << 4) + 8 - source.getZ());
        return isCleared() != (distance <= getWaveRadius(gameTime));
    }

    /** @return how many blocks around the source the last change has reached */
    public double getWaveRadius(long gameTime) {
        return Math.max(0, gameTime - fadeStart) * (isCleared() ? CLEAR_WAVE_SPEED : CREEP_WAVE_SPEED);
    }

    /** Describes how the biomes of a chunk should look right now. Zero means unchanged, one means all in bloom. */
    int signature(@NotNull LazyChunk chunk, long gameTime) {
        int top = getFogTop(chunk);
        if (top == NO_TERRAIN) {
            return UNCHANGED;
        }
        if (!isDead(chunk, gameTime)) {
            return IN_BLOOM;
        }
        int hash = lookVersion * 31 + deadCeiling(top);
        double cx = (chunk.getX() << 4) + 8, cz = (chunk.getZ() << 4) + 8;
        for (int i = 0; i < braziers.size(); i++) {
            Brazier brazier = braziers.get(i);
            int radius = biomeRadius(brazier, gameTime);
            if (radius > 0 && Math.hypot(brazier.getX() - cx, brazier.getZ() - cz) < radius + 12) {
                hash = hash * 31 * 31 + i * 257 + radius;
            }
        }
        return hash == UNCHANGED || hash == IN_BLOOM ? 2 : hash;
    }

    /** Grows and shrinks in a few steps, because every step makes clients rebuild the chunks around it. */
    static int biomeRadius(@NotNull Brazier brazier, long gameTime) {
        int step = Math.max(4, brazier.getRadius() / 5);
        float radius = brazier.currentRadius(gameTime);
        return brazier.getState() == Brazier.State.LIT ? brazier.getRadius() : Math.round(radius / step) * step;
    }

    /** Above this height the world keeps its normal sky and colours. Rounded up to whole sections. */
    static int deadCeiling(int fogTop) {
        return Math.floorDiv(fogTop + 24, 16) * 16 + 16;
    }

    boolean isDeep(double x, double y, double z) {
        return source != null && source.distanceSquared(new Vector(x, y, z)) < DEEP_RADIUS * DEEP_RADIUS;
    }

    public boolean isInFog(@NotNull Location location, long gameTime) {
        if (getStrength(gameTime) < 0.5f) {
            return false;
        }
        return getFogDepth(location) > 0;
    }

    /** @return how many blocks of fog are above the head of someone standing here, 0 if they are not in it */
    double getFogDepth(@NotNull Location location) {
        int top = getFogTop(new LazyChunk(location.getBlockX() >> 4, location.getBlockZ() >> 4));
        return top == NO_TERRAIN ? 0 : Math.max(0, top - location.getY() - 1);
    }

    public boolean isLit(@NotNull Location location, long gameTime) {
        for (Brazier brazier : braziers) {
            if (brazier.lights(location, gameTime)) {
                return true;
            }
        }
        return false;
    }

    /* Source */

    public boolean isCleared() {
        return clearedUntil != 0;
    }

    void clear(long gameTime, long minutes) {
        clearedUntil = System.currentTimeMillis() + minutes * 60_000L;
        fadeStart = gameTime;
        sourceDamage = 0;
        lookVersion++;
        saveData();
    }

    void creepBack(long gameTime) {
        clearedUntil = 0;
        fadeStart = gameTime;
        lookVersion++;
        saveData();
    }

    boolean isSourceDying(long gameTime) {
        return isCleared() && gameTime - fadeStart < SOURCE_DYING_TICKS;
    }

    float addSourceDamage(float amount) {
        return sourceDamage = Math.clamp(sourceDamage + amount, 0, 1);
    }

    float getSourceDamage() {
        return sourceDamage;
    }

    public long getClearedUntil() {
        return clearedUntil;
    }

    /** How many braziers must burn before the source can be harmed. */
    public int getRequiredBraziers() {
        return requiredBraziers < 0 ? (braziers.size() + 1) / 2 : Math.min(requiredBraziers, braziers.size());
    }

    public int countBurningBraziers() {
        return (int) braziers.stream().filter(Brazier::isBurning).count();
    }

    /* Getters and setters */

    /** Call this after moving or resizing anything that shapes the fog. */
    public void bumpLook() {
        lookVersion++;
    }

    int getLookVersion() {
        return lookVersion;
    }

    public @NotNull List<Brazier> getBraziers() {
        return braziers;
    }

    public @Nullable Vector getSource() {
        return source;
    }

    public void setSource(@Nullable Vector source) {
        this.source = source;
        this.sourceDamage = 0;
        lookVersion++;
    }

    public int getFogThickness() {
        return fogThickness;
    }

    public void setFogThickness(int fogThickness) {
        this.fogThickness = fogThickness;
        this.fogTop = NO_TERRAIN;
        refreshFog();
    }

    /** @return the fixed fog height, or {@link #NO_TERRAIN} if the fog follows the ground */
    public int getFixedFogTop() {
        return fogTop;
    }

    public void setFixedFogTop(int fogTop) {
        this.fogTop = fogTop;
        refreshFog();
    }

    public int getWarmthSeconds() {
        return warmthSeconds;
    }

    public void setWarmthSeconds(int warmthSeconds) {
        this.warmthSeconds = warmthSeconds;
    }

    public int getClearedMinutes() {
        return clearedMinutes;
    }

    public void setClearedMinutes(int clearedMinutes) {
        this.clearedMinutes = clearedMinutes;
    }

    public int getSourceSeconds() {
        return sourceSeconds;
    }

    public void setSourceSeconds(int sourceSeconds) {
        this.sourceSeconds = sourceSeconds;
    }

    public void setRequiredBraziers(int requiredBraziers) {
        this.requiredBraziers = requiredBraziers;
    }

    /** Nobody owns this land. */
    @Override
    public boolean isClaimable() {
        return false;
    }
}

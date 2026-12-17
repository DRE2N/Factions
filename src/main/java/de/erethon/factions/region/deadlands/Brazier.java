package de.erethon.factions.region.deadlands;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A fire place in the Dead Lands. While it burns, it pushes the fog back around it.
 */
public final class Brazier {

    /** The numbers are part of the data the fog shader reads. */
    public enum State { UNLIT, IGNITING, LIT, DYING }

    public static final int DEFAULT_RADIUS = 26;
    public static final int DEFAULT_BURN_SECONDS = 600;

    /** The shader needs this long for its longest brazier effect. */
    private static final int TRANSITION_TICKS = 200;
    private static final float IGNITE_TICKS = 52;
    private static final float DIE_TICKS = 60;

    private final int x, y, z;
    private int radius;
    private int burnSeconds;
    private long litUntil;
    private State state = State.UNLIT;
    private long changedAt;
    private float kindling;

    public Brazier(int x, int y, int z, int radius, int burnSeconds) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.radius = radius;
        this.burnSeconds = burnSeconds;
    }

    static @NotNull Brazier deserialize(@NotNull Map<?, ?> map) {
        Brazier brazier = new Brazier(number(map, "x", 0), number(map, "y", 0), number(map, "z", 0),
                number(map, "radius", DEFAULT_RADIUS), number(map, "burnSeconds", DEFAULT_BURN_SECONDS));
        brazier.litUntil = map.get("litUntil") instanceof Number n ? n.longValue() : 0;
        if (brazier.litUntil > System.currentTimeMillis()) {
            brazier.state = State.LIT;
        }
        return brazier;
    }

    private static int number(Map<?, ?> map, String key, int def) {
        return map.get(key) instanceof Number n ? n.intValue() : def;
    }

    @NotNull Map<String, Object> serialize() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("x", x);
        map.put("y", y);
        map.put("z", z);
        map.put("radius", radius);
        map.put("burnSeconds", burnSeconds);
        map.put("litUntil", litUntil);
        return map;
    }

    void ignite(long gameTime) {
        litUntil = System.currentTimeMillis() + burnSeconds * 1000L;
        kindling = 0;
        if (!isBurning()) {
            change(State.IGNITING, gameTime);
        }
    }

    void douse(long gameTime) {
        litUntil = 0;
        if (isBurning()) {
            change(State.DYING, gameTime);
        }
    }

    /** Burns faster, for example while monsters tear at the fire. */
    void drain(long millis) {
        litUntil -= millis;
    }

    /** @return true if the brazier just went out */
    boolean tick(long gameTime) {
        if (isBurning() && litUntil <= System.currentTimeMillis()) {
            change(State.DYING, gameTime);
            return true;
        }
        if (gameTime - changedAt >= TRANSITION_TICKS) {
            if (state == State.IGNITING) {
                state = State.LIT;
            } else if (state == State.DYING) {
                state = State.UNLIT;
            }
        }
        return false;
    }

    private void change(State state, long gameTime) {
        this.state = state;
        this.changedAt = gameTime;
    }

    /** The radius the light has right now, following the same curve as the fog shader. */
    public float currentRadius(long gameTime) {
        float age = gameTime - changedAt;
        return switch (state) {
            case UNLIT -> 0;
            case LIT -> radius;
            case IGNITING -> {
                float t = Math.clamp(age / IGNITE_TICKS, 0, 1) - 1;
                yield radius * (1 + 2.4f * t * t * t + 1.4f * t * t);
            }
            case DYING -> {
                float t = Math.clamp(age / DIE_TICKS, 0, 1);
                yield radius * (1 - t * t * (3 - 2 * t));
            }
        };
    }

    boolean isAnimating(long gameTime) {
        return (state == State.IGNITING || state == State.DYING) && gameTime - changedAt <= DIE_TICKS + 5;
    }

    /** Distance as the light sees it: a little flatter than a sphere. */
    public double lightDistance(double px, double py, double pz) {
        double dx = px - x - 0.5, dy = (py - y - 0.5) * 0.85, dz = pz - z - 0.5;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    public boolean lights(@NotNull Location location, long gameTime) {
        return lightDistance(location.getX(), location.getY() + 1, location.getZ()) < currentRadius(gameTime);
    }

    public boolean isBurning() {
        return state == State.IGNITING || state == State.LIT;
    }

    public boolean canKindle() {
        return !isBurning() || remainingSeconds() < burnSeconds / 2;
    }

    public long remainingSeconds() {
        return isBurning() ? Math.max(0, (litUntil - System.currentTimeMillis()) / 1000) : 0;
    }

    public @NotNull Location center(@NotNull World world) {
        return new Location(world, x + 0.5, y + 0.5, z + 0.5);
    }

    public boolean isAt(@NotNull Vector block) {
        return block.getBlockX() == x && block.getBlockY() == y && block.getBlockZ() == z;
    }

    float addKindling(float amount) {
        return kindling = Math.clamp(kindling + amount, 0, 1);
    }

    float getKindling() {
        return kindling;
    }

    public int getX() {
        return x;
    }

    public int getY() {
        return y;
    }

    public int getZ() {
        return z;
    }

    public int getRadius() {
        return radius;
    }

    public void setRadius(int radius) {
        this.radius = radius;
    }

    public int getBurnSeconds() {
        return burnSeconds;
    }

    public void setBurnSeconds(int burnSeconds) {
        this.burnSeconds = burnSeconds;
    }

    public @NotNull State getState() {
        return state;
    }

    long getChangedAt() {
        return changedAt;
    }
}

package de.erethon.factions.war.structure;

import de.erethon.factions.war.hud.WarIcon;
import de.erethon.factions.war.hud.WarHudStyle;
import de.erethon.factions.war.hud.SiegeMeter;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.util.FBroadcastUtil;
import de.erethon.factions.util.Visuals;
import de.erethon.factions.war.RegionalWarTracker;
import de.erethon.factions.war.WarObjectiveUpgrade;
import io.papermc.paper.math.BlockPosition;
import io.papermc.paper.math.Position;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.util.TriState;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Real blocks that only exist for others: the alliance that holds the region sees through its gates and walks through them.
 * Everybody else has to break them. {@link WarObjectives} lets the owners pass on the server.
 */
@SuppressWarnings("UnstableApiUsage")
public class GateWarStructure extends WarStructure implements SiegeTarget {

    /** Players do not see further, or do not care. */
    private static final int VIEW_DISTANCE = 64;
    /** Close enough to walk into the gate before the next update. */
    private static final int NEAR_DISTANCE = 12;
    private static final int REFRESH_TICKS = 5;
    private static final double REPAIR_DISTANCE = 6;
    private static final int MOST_REPAIRERS = 5;
    /** A broken gate stands again once it is repaired this far. */
    private static final double REBUILT_SHARE = 0.25;
    private static final long SHORTAGE_MILLIS = 2500;

    private final HitClock hitClock = new HitClock();
    /** Who sees the gate open. */
    private final Set<UUID> opened = new HashSet<>();
    private Map<BlockPosition, BlockData> blocks;
    /** From 0 to 1. */
    private double health;
    private boolean broken;
    private long lastHit;
    private long lastShortage;
    /** Strength that is already paid for. */
    private double paidRepair;
    private int ticks;

    public GateWarStructure(@NotNull WarRegion region, @NotNull ConfigurationSection config) {
        super(region, config);
        loadState();
    }

    public GateWarStructure(@NotNull WarRegion region, @NotNull ConfigurationSection config, @NotNull Position a, @NotNull Position b) {
        super(region, config, a, b);
        loadState();
    }

    /** How a block of a gate is written down in the region file. */
    public static @NotNull String describe(@NotNull Block block) {
        return block.getX() + " " + block.getY() + " " + block.getZ() + " " + block.getBlockData().getAsString();
    }

    @Override
    protected void load(@NotNull ConfigurationSection config) {
        blocks = new LinkedHashMap<>();
        for (String line : config.getStringList("blocks")) {
            String[] parts = line.split(" ", 4);
            blocks.put(Position.block(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2])), Bukkit.createBlockData(parts[3]));
        }
    }

    @Override
    public @NotNull Map<String, Object> serialize() {
        Map<String, Object> serialized = super.serialize();
        List<String> lines = new ArrayList<>();
        blocks.forEach((position, data) -> lines.add(position.blockX() + " " + position.blockY() + " " + position.blockZ() + " " + data.getAsString()));
        serialized.put("blocks", lines);
        return serialized;
    }

    @Override
    public void tick(@NotNull List<FPlayer> fighters, boolean open) {
        if (!isLoaded(getCenterPosition())) {
            return;
        }
        ticks++;
        if (region.getAlliance() == null && !open && (health < 1 || broken)) {
            // Nobody is there to repair it
            restore();
        } else if (health < 1 || broken) {
            repair(fighters);
        }
        updateViews();
    }

    @Override
    public @NotNull TriState canBuild(@NotNull FPlayer fPlayer, @Nullable Block block) {
        return block != null && contains(block) ? TriState.FALSE : TriState.NOT_SET;
    }

    /* Damage */

    @Override
    public void damage(double seconds, @NotNull FPlayer attacker) {
        damage(seconds);
        plugin.getWarHud().refresh(attacker);
    }

    void damage(double seconds) {
        if (broken) {
            return;
        }
        lastHit = System.currentTimeMillis();
        health -= seconds / getStrength();
        markChanged();
        Location center = getCenter();
        center.getWorld().playSound(center, Sound.ENTITY_ZOMBIE_ATTACK_WOODEN_DOOR, SoundCategory.BLOCKS, 0.7f, 0.7f);
        if (health > 0) {
            showCracks();
            return;
        }
        health = 0;
        broken = true;
        paidRepair = 0;
        opened.clear();
        setBlocks(false);
        center.getWorld().playSound(center, Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, SoundCategory.BLOCKS, 2f, 0.6f);
        Visuals.particles(center, 32, viewer -> viewer.spawnParticle(Particle.EXPLOSION, center, 6, 1.5, 1.5, 1.5));
        if (!blocks.isEmpty()) {
            Visuals.crumbs(center, blocks.values().iterator().next().getMaterial(), 110, 1.5, 1.5);
        }
        Visuals.pop(center, "vanguard", "flare", 1, 5, 6);
        FBroadcastUtil.broadcastWar(WarIcon.GATE, Component.translatable("factions.war.gate.broken", Component.text(region.getName())));
    }

    private double getStrength() {
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        return config().gateStrength(tracker.getTier()) * (1 + 0.2 * tracker.getUpgradeLevel(WarObjectiveUpgrade.GATE_STRENGTH));
    }

    private void showCracks() {
        float progress = (float) Math.clamp(1 - health, 0, 1);
        for (Player player : getCenter().getNearbyPlayers(VIEW_DISTANCE / 2.0)) {
            if (opened.contains(player.getUniqueId())) {
                continue;
            }
            blocks.keySet().forEach(position -> player.sendBlockDamage(position.toLocation(region.getWorld()), progress, crackId(position)));
        }
    }

    /** Every block needs an ID of its own to show cracks. Negative ones do not belong to any entity. */
    private static int crackId(BlockPosition position) {
        return -2 - (position.hashCode() & 0x3FFFFFFF);
    }

    /* Repairs */

    private void repair(List<FPlayer> fighters) {
        Alliance owner = region.getAlliance();
        if (owner == null || System.currentTimeMillis() - lastHit < config().gateRepairDelayMillis()) {
            return;
        }
        List<FPlayer> helpers = fighters.stream().filter(fighter -> fighter.getWarAlliance() == owner && isNear(fighter.getPlayer(), REPAIR_DISTANCE)).toList();
        if (helpers.isEmpty()) {
            return;
        }
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        double strength = getStrength();
        double amount = Math.min(config().gateRepairPerSecond() * Math.min(MOST_REPAIRERS, helpers.size())
                * (1 + 0.5 * tracker.getUpgradeLevel(WarObjectiveUpgrade.REPAIR_RATE)), (1 - health) * strength);
        while (paidRepair < amount && tracker.consumeRepairSupply()) {
            paidRepair += config().gateStrengthPerSupply();
        }
        amount = Math.min(amount, paidRepair);
        if (amount <= 0 && health < 1) {
            lastShortage = System.currentTimeMillis();
            return;
        }
        paidRepair -= amount;
        health = Math.min(1, health + amount / strength);
        markChanged();
        if (broken && health >= REBUILT_SHARE) {
            close();
        }
    }

    /** The gate waits until nobody else stands in it. */
    private void close() {
        for (Player player : region.getWorld().getPlayers()) {
            FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
            if (!mayPass(fPlayer) && getBox().overlaps(player.getBoundingBox())) {
                return;
            }
        }
        broken = false;
        setBlocks(true);
        getCenter().getWorld().playSound(getCenter(), Sound.BLOCK_WOODEN_DOOR_CLOSE, SoundCategory.BLOCKS, 2f, 0.6f);
    }

    private void setBlocks(boolean standing) {
        blocks.forEach((position, data) -> region.getWorld().getBlockAt(position.blockX(), position.blockY(), position.blockZ())
                .setBlockData(standing ? data : Material.AIR.createBlockData(), false));
    }

    public @NotNull SiegeMeter getMeter() {
        return new SiegeMeter(WarIcon.GATE, Component.translatable("factions.war.hud.gate"), health, WarHudStyle.GATE);
    }

    public boolean isDamaged() {
        return health < 1;
    }

    /** @return whether somebody tries to repair it without supplies */
    public boolean lacksSupplies() {
        return System.currentTimeMillis() - lastShortage < SHORTAGE_MILLIS;
    }

    /* Passing */

    public boolean mayPass(@Nullable FPlayer fPlayer) {
        return fPlayer != null && region.getAlliance() != null && fPlayer.getWarAlliance() == region.getAlliance();
    }

    private void updateViews() {
        if (broken) {
            return;
        }
        Map<BlockPosition, BlockData> open = null;
        for (Player player : region.getWorld().getPlayers()) {
            boolean seesOpen = opened.contains(player.getUniqueId());
            if (!isNear(player, VIEW_DISTANCE)) {
                // The client forgets the blocks of chunks it unloads
                if (seesOpen && !isNear(player, VIEW_DISTANCE * 1.5)) {
                    close(player);
                }
                continue;
            }
            boolean passes = mayPass(plugin.getFPlayerCache().getByPlayer(player)) && player.getGameMode() != GameMode.CREATIVE && player.getGameMode() != GameMode.SPECTATOR;
            if (!passes) {
                if (seesOpen) {
                    close(player);
                }
                continue;
            }
            if (!seesOpen || ticks % REFRESH_TICKS == 0 || isNear(player, NEAR_DISTANCE)) {
                if (open == null) {
                    open = new LinkedHashMap<>();
                    BlockData air = Material.AIR.createBlockData();
                    for (BlockPosition position : blocks.keySet()) {
                        open.put(position, air);
                    }
                }
                player.sendMultiBlockChange(open);
                opened.add(player.getUniqueId());
            }
        }
    }

    private void close(Player player) {
        opened.remove(player.getUniqueId());
        player.sendMultiBlockChange(blocks);
    }

    void forget(@NotNull Player player) {
        opened.remove(player.getUniqueId());
    }

    /** @return whether the player walks through this gate, and through nothing else */
    boolean letsThrough(@NotNull Player player, @NotNull Location from, @NotNull Location to) {
        if (broken || !opened.contains(player.getUniqueId()) || !mayPass(plugin.getFPlayerCache().getByPlayer(player))) {
            return false;
        }
        BoundingBox own = player.getBoundingBox();
        Location now = player.getLocation();
        BoundingBox before = own.clone().shift(from.toVector().subtract(now.toVector()));
        BoundingBox after = own.clone().shift(to.toVector().subtract(now.toVector())).expand(-0.01);
        if (!getBox().expand(0.5).overlaps(after) && !getBox().expand(0.5).overlaps(before)) {
            return false;
        }
        for (int x = (int) Math.floor(after.getMinX()); x <= Math.floor(after.getMaxX()); x++) {
            for (int y = (int) Math.floor(after.getMinY()); y <= Math.floor(after.getMaxY()); y++) {
                for (int z = (int) Math.floor(after.getMinZ()); z <= Math.floor(after.getMaxZ()); z++) {
                    if (blocks.containsKey(Position.block(x, y, z))) {
                        continue;
                    }
                    BoundingBox relative = after.clone().shift(-x, -y, -z);
                    if (region.getWorld().getBlockAt(x, y, z).getCollisionShape().overlaps(relative)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /* Lifecycle */

    /** Shows everybody the real blocks again. */
    @Override
    public void hide() {
        for (UUID uuid : Set.copyOf(opened)) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.getWorld() == region.getWorld()) {
                close(player);
            }
        }
        opened.clear();
    }

    @Override
    public void restore() {
        hitClock.clear();
        health = 1;
        if (broken) {
            broken = false;
            setBlocks(true);
        }
        markChanged();
    }

    @Override
    protected void loadState(@NotNull ConfigurationSection state) {
        health = Math.clamp(state.getDouble("health", 1), 0, 1);
        broken = state.getBoolean("broken");
    }

    @Override
    protected void saveState(@NotNull ConfigurationSection state) {
        state.set("health", health);
        state.set("broken", broken);
    }

    /* Getters */

    public boolean contains(@NotNull Block block) {
        return blocks.containsKey(Position.block(block.getX(), block.getY(), block.getZ()));
    }

    public boolean isBroken() {
        return broken;
    }

    public int getPercent() {
        return (int) Math.ceil(health * 100);
    }

    @Override
    public @NotNull HitClock getHitClock() {
        return hitClock;
    }

    public @NotNull BoundingBox getBox() {
        return new BoundingBox(xRange.getMinimumInteger(), yRange.getMinimumInteger(), zRange.getMinimumInteger(),
                xRange.getMaximumInteger() + 1, yRange.getMaximumInteger() + 1, zRange.getMaximumInteger() + 1);
    }

    private Location getCenter() {
        return getBox().getCenter().toLocation(region.getWorld());
    }

    private boolean isNear(Player player, double distance) {
        return player.getWorld() == region.getWorld() && getBox().expand(distance).contains(player.getLocation().toVector());
    }
}

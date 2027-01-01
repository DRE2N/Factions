package de.erethon.factions.war.structure;

import de.erethon.factions.war.hud.WarIcon;
import de.erethon.factions.war.hud.WarHudStyle;
import de.erethon.factions.war.hud.SiegeMeter;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.policy.FPolicy;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.util.FBroadcastUtil;
import de.erethon.factions.util.Visuals;
import de.erethon.factions.war.RegionalWarTracker;
import de.erethon.factions.war.WarObjectiveUpgrade;
import de.erethon.factions.war.entities.CrystalBody;
import de.erethon.factions.war.entities.CrystalChargeCarrier;
import io.papermc.paper.math.Position;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Locks the capture circle of a castle while it has energy. It runs dry while enemies are in the region, and only
 * charges from outside the walls fill it up again. So defenders cannot just wait behind their gates.
 *
 * @author Fyreum, Malfrador
 */
public class CrystalWarStructure extends WarStructure implements SiegeTarget {

    private static final double DEPOSIT_DISTANCE = 4;
    private static final int CARRIER_ATTEMPTS = 16;
    private static final float WIDTH = 1.7f, HEIGHT = 2.9f;
    private static final double BURST_HEIGHT = 1.5;

    private final HitClock hitClock = new HitClock();
    /** From 0 to 1, so that it keeps its meaning when the strength changes. */
    private double energy;
    private CrystalModel model;
    /** Only without the model. */
    private EnderCrystal crystal;
    private CrystalBody body;
    private CrystalChargeCarrier carrier;
    private boolean carrierOnItsWay;
    private long lastCarrier;

    public CrystalWarStructure(@NotNull WarRegion region, @NotNull ConfigurationSection config) {
        super(region, config);
        loadState();
    }

    public CrystalWarStructure(@NotNull WarRegion region, @NotNull ConfigurationSection config, @NotNull Position a, @NotNull Position b) {
        super(region, config, a, b);
        loadState();
    }

    @Override
    public void tick(@NotNull List<FPlayer> fighters, boolean open) {
        Alliance owner = region.getAlliance();
        if (!open) {
            // Between the war nights the crystal recovers completely
            restore();
        } else {
            boolean besieged = fighters.stream().anyMatch(fighter -> fighter.getWarAlliance() != owner);
            if (besieged && !isDepleted() && !region.getRegionalWarTracker().isProtected()) {
                drain(1 / (config().siegeSeconds() * getCapacityFactor()), null);
            }
            if (owner != null) {
                acceptCharges(fighters, owner);
                callCarrier(owner);
            }
        }
        updateVisuals(open);
    }

    @Override
    public void damage(double seconds, @NotNull FPlayer attacker) {
        if (isDepleted()) {
            return;
        }
        Alliance owner = region.getAlliance();
        if (owner != null && owner.hasPolicy(FPolicy.CRYSTAL_DAMAGE_REDUCTION)) {
            seconds *= 0.5;
        }
        drain(seconds / (config().crystalStrength(region.getRegionalWarTracker().getTier()) * getCapacityFactor()), attacker);
        showHit();
        plugin.getWarHud().refresh(attacker);
    }

    private double getCapacityFactor() {
        return 1 + 0.2 * region.getRegionalWarTracker().getUpgradeLevel(WarObjectiveUpgrade.CRYSTAL_CAPACITY);
    }

    private void drain(double share, @Nullable FPlayer attacker) {
        energy -= share;
        markChanged();
        if (energy > 0) {
            return;
        }
        energy = 0;
        Component owner = region.getAlliance() == null ? Component.text("-") : Component.text(region.getAlliance().getDisplayShortName());
        if (attacker != null) {
            FBroadcastUtil.broadcastWar(WarIcon.CRYSTAL, FMessage.WAR_OBJECTIVE_DESYTROYED_BY_PLAYER, owner, Component.text(region.getName()), Component.text(attacker.getLastName()));
        } else {
            FBroadcastUtil.broadcastWar(WarIcon.CRYSTAL, FMessage.WAR_OBJECTIVE_DESYTROYED, owner, Component.text(region.getName()));
        }
        if (body != null) {
            Location burst = getLocation().add(0, BURST_HEIGHT, 0);
            Visuals.particles(burst, 32, viewer -> viewer.spawnParticle(Particle.EXPLOSION, burst, 3, 0.6, 0.8, 0.6));
            Visuals.crumbs(burst, Material.AMETHYST_BLOCK, 120, 0.6, 0.9);
            Visuals.pop(burst, "shadow", "flare", 1, 5, 7);
            Visuals.scatter(burst, null, "shadow", "shard", 16, 5, 0.8f, 14);
            burst.getWorld().playSound(burst, org.bukkit.Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.BLOCKS, 1.5f, 1.3f);
            burst.getWorld().playSound(burst, org.bukkit.Sound.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.BLOCKS, 2f, 0.6f);
        }
    }

    /* Charges */

    private void acceptCharges(List<FPlayer> fighters, Alliance owner) {
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        for (FPlayer fighter : fighters) {
            Player player = fighter.getPlayer();
            if (fighter.getWarAlliance() != owner || !tracker.isCrystalCarrier(player)
                    || player.getLocation().distanceSquared(getLocation()) > DEPOSIT_DISTANCE * DEPOSIT_DISTANCE) {
                continue;
            }
            tracker.removeCrystalCarrier(player);
            energy = Math.min(1, energy + config().chargeShare() * (1 + 0.2 * tracker.getUpgradeLevel(WarObjectiveUpgrade.CRYSTAL_RECHARGE)));
            markChanged();
            player.playSound(Sound.sound(org.bukkit.Sound.ENTITY_PLAYER_LEVELUP, Sound.Source.RECORD, 0.8f, 0.6f));
            FBroadcastUtil.broadcastWar(WarIcon.CRYSTAL, FMessage.WAR_OBJECTIVE_CRYSTAL_RECHARGED, region.getName());
        }
    }

    private void callCarrier(Alliance owner) {
        if (carrier != null && (!carrier.isAlive() || carrier.isRemoved())) {
            region.getWorld().removePluginChunkTicket(carrier.getHomeChunkX(), carrier.getHomeChunkZ(), plugin);
            carrier = null;
        }
        if (carrier != null || carrierOnItsWay || energy > 1 - config().chargeShare() || region.getRegionalWarTracker().hasCrystalCarriers()
                || System.currentTimeMillis() - lastCarrier < config().carrierMillis()) {
            return;
        }
        carrierOnItsWay = true;
        findCarrierSpot(owner, CARRIER_ATTEMPTS);
    }

    /** Looks for solid ground outside the walls. */
    private void findCarrierSpot(Alliance owner, int attempts) {
        if (attempts <= 0) {
            carrierOnItsWay = false;
            lastCarrier = System.currentTimeMillis();
            plugin.getLogger().warning("Found no place for a charge carrier around the crystal in " + region.getName());
            return;
        }
        World world = region.getWorld();
        Location center = getLocation();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        double angle = random.nextDouble(2 * Math.PI);
        double distance = random.nextDouble(config().carrierMinDistance(), config().carrierMaxDistance() + 0.01);
        int x = (int) Math.floor(center.getX() + Math.cos(angle) * distance), z = (int) Math.floor(center.getZ() + Math.sin(angle) * distance);
        world.getChunkAtAsync(x >> 4, z >> 4).thenAccept(chunk -> {
            Block ground = world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            boolean usable = plugin.getRegionManager().getRegionByLocation(ground.getLocation()) == region && ground.isSolid() && !ground.isLiquid()
                    && region.getStructures(WarCastleStructure.class).values().stream().noneMatch(castle -> castle.containsColumn(x, z));
            if (!usable) {
                findCarrierSpot(owner, attempts - 1);
                return;
            }
            carrierOnItsWay = false;
            if (region.getAlliance() != owner) {
                return;
            }
            lastCarrier = System.currentTimeMillis();
            // Without players near, the chunk would unload and take the carrier with it
            world.addPluginChunkTicket(x >> 4, z >> 4, plugin);
            carrier = new CrystalChargeCarrier(world, ground.getLocation().add(0.5, 1, 0.5), region, owner);
            for (FPlayer fPlayer : plugin.getFPlayerCache().getCachedUsers()) {
                if (fPlayer.isOnline() && fPlayer.getCurrentRegion() == region && fPlayer.getWarAlliance() == owner) {
                    plugin.getWarHud().notice(fPlayer.getPlayer(), WarIcon.CRYSTAL, Component.translatable("factions.war.carrier.appeared"));
                }
            }
        });
    }

    /* Visuals */

    private void updateVisuals(boolean open) {
        if (!isLoaded(getCenterPosition())) {
            hideCrystal();
            return;
        }
        Location location = getLocation();
        if (model == null && crystal == null && CrystalModel.isAvailable()) {
            model = new CrystalModel(location);
        }
        Alliance owner = region.getAlliance();
        if (model != null && !model.update(energy, owner == null ? Color.WHITE : Color.fromRGB(owner.getColor().value()))) {
            model = null;
        }
        if (model == null) {
            showPlainCrystal(location);
        }
        // Without it, nothing is in the way of builders
        boolean attackable = open && !isDepleted();
        if (body != null && (!attackable || body.isRemoved())) {
            body.discard();
            body = null;
        }
        if (body == null && attackable) {
            body = new CrystalBody(location, WIDTH, HEIGHT);
            body.getBukkitEntity().getPersistentDataContainer().set(WarObjectives.CRYSTAL_KEY, PersistentDataType.STRING, name);
            body.spawn();
        }
    }

    private void showPlainCrystal(Location location) {
        if (isDepleted()) {
            if (crystal != null) {
                crystal.remove();
                crystal = null;
            }
        } else if (crystal == null || !crystal.isValid()) {
            crystal = location.getWorld().spawn(location, EnderCrystal.class, entity -> {
                entity.setShowingBottom(false);
                entity.setInvulnerable(true);
                entity.setPersistent(false);
                entity.getPersistentDataContainer().set(WarObjectives.CRYSTAL_KEY, PersistentDataType.STRING, name);
            });
        }
    }

    private void showHit() {
        if (model != null) {
            model.hit();
        }
        Location middle = getLocation().add(0, BURST_HEIGHT, 0);
        Visuals.crumbs(middle, Material.AMETHYST_BLOCK, 14, 0.45, 0.7);
        // The emptier it is, the lower it sounds
        middle.getWorld().playSound(middle, org.bukkit.Sound.BLOCK_AMETHYST_BLOCK_HIT, SoundCategory.BLOCKS, 1.2f, (float) (0.6 + 0.8 * energy));
    }

    private void hideCrystal() {
        if (model != null) {
            model.remove();
            model = null;
        }
        if (crystal != null) {
            crystal.remove();
            crystal = null;
        }
        if (body != null) {
            body.discard();
            body = null;
        }
    }

    private void removeCarrier() {
        if (carrier == null) {
            return;
        }
        region.getWorld().removePluginChunkTicket(carrier.getHomeChunkX(), carrier.getHomeChunkZ(), plugin);
        carrier.discard();
        carrier = null;
    }

    @Override
    public void hide() {
        hideCrystal();
        removeCarrier();
    }

    @Override
    public void restore() {
        removeCarrier();
        hitClock.clear();
        lastCarrier = 0;
        if (energy < 1) {
            energy = 1;
            markChanged();
        }
    }

    @Override
    public void onTemporaryOccupy(@NotNull Alliance alliance) {
        restore();
    }

    /** For tests in game. */
    public void forceDeplete() {
        drain(1, null);
    }

    @Override
    protected void loadState(@NotNull ConfigurationSection state) {
        energy = Math.clamp(state.getDouble("energy", 1), 0, 1);
    }

    @Override
    protected void saveState(@NotNull ConfigurationSection state) {
        state.set("energy", energy);
    }

    /* Getters */

    public @NotNull Location getLocation() {
        Position center = getCenterPosition();
        return new Location(region.getWorld(), center.blockX() + 0.5, center.blockY(), center.blockZ() + 0.5);
    }

    public @NotNull BoundingBox getBoundingBox() {
        return BoundingBox.of(getLocation().add(0, HEIGHT / 2, 0), WIDTH / 2, HEIGHT / 2, WIDTH / 2);
    }

    /** @return where the golem with the charge is right now, null if there is none */
    public @Nullable Location getCarrierLocation() {
        return carrier == null || !carrier.isAlive() || carrier.isRemoved() ? null : carrier.getBukkitEntity().getLocation();
    }

    public @NotNull SiegeMeter getMeter() {
        Alliance owner = region.getAlliance();
        return new SiegeMeter(WarIcon.CRYSTAL, Component.translatable("factions.war.hud.crystal"), energy, owner == null ? WarHudStyle.TEXT : owner.getColor());
    }

    public double getEnergy() {
        return energy;
    }

    @Override
    public @NotNull HitClock getHitClock() {
        return hitClock;
    }

    public int getPercent() {
        return (int) Math.ceil(energy * 100);
    }

    public boolean isDepleted() {
        return energy <= 0;
    }
}

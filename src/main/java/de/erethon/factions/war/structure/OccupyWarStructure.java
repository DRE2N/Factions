package de.erethon.factions.war.structure;

import org.bukkit.Bukkit;
import de.erethon.factions.war.hud.WarIcon;
import de.erethon.factions.war.hud.WarHudStyle;
import de.erethon.factions.war.hud.SiegeMeter;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.war.WarObjectiveUpgrade;
import de.erethon.factions.war.WarScoreType;
import de.erethon.factions.war.campaign.TrackEvent;
import de.erethon.factions.war.entities.ObjectiveGuard;
import com.destroystokyo.paper.MaterialTags;
import io.papermc.paper.math.Position;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The circle that decides who holds a region.
 *
 * @author Fyreum
 */
public class OccupyWarStructure extends WarStructure {

    private static final int ANIMATION_TICKS = 4, ANIMATION_STEPS = 5;
    private static final double LIGHT_HEIGHT = 3;
    private static final int GUARDS_PER_LEVEL = 2;
    private static final long GUARD_RETURN_MILLIS = 60_000;

    private final CaptureProgress<Alliance> progress = new CaptureProgress<>();
    private final Set<Alliance> activeAlliances = new HashSet<>();
    private final List<ObjectiveGuard> guards = new ArrayList<>();
    private long nextGuard;
    private boolean contested;
    /** Only with Hecate. */
    private CaptureCircle light;

    public OccupyWarStructure(@NotNull WarRegion region, @NotNull ConfigurationSection config) {
        super(region, config);
    }

    public OccupyWarStructure(@NotNull WarRegion region, @NotNull ConfigurationSection config, @NotNull Position a, @NotNull Position b) {
        super(region, config, a, b);
    }

    /** The area is round, whatever the corners say. */
    @Override
    public boolean containsPosition(double x, double y, double z) {
        double radiusX = (xRange.getMaximumInteger() - xRange.getMinimumInteger() + 1) / 2.0;
        double radiusZ = (zRange.getMaximumInteger() - zRange.getMinimumInteger() + 1) / 2.0;
        double offsetX = (x - xRange.getMinimumInteger() - radiusX) / radiusX;
        double offsetZ = (z - zRange.getMinimumInteger() - radiusZ) / radiusZ;
        return offsetX * offsetX + offsetZ * offsetZ <= 1 && y >= yRange.getMinimumInteger() - 1 && y <= yRange.getMaximumInteger() + 1;
    }

    @Override
    public void tick(@NotNull List<FPlayer> fighters, boolean open) {
        List<FPlayer> inside = new ArrayList<>();
        Map<Alliance, Integer> players = new HashMap<>();
        for (FPlayer fighter : fighters) {
            Location location = fighter.getPlayer().getLocation();
            if (containsPosition(location.getX(), location.getY(), location.getZ())) {
                inside.add(fighter);
                players.merge(fighter.getWarAlliance(), 1, Integer::sum);
            }
        }
        activeAlliances.clear();
        activeAlliances.addAll(players.keySet());
        if (!open) {
            progress.reset();
            hide();
            return;
        }
        postGuards();
        contested = false;
        if (isLocked()) {
            progress.reset();
            showLight();
            return;
        }
        CaptureProgress.Outcome outcome = progress.advance(players, region.getAlliance(), getDuration(), config()::captureSpeed);
        if (!inside.isEmpty()) {
            inside.forEach(fighter -> fighter.getWarStats().incrementCapturingTime(1000));
        }
        switch (outcome) {
            case CAPTURED -> {
                capture(inside);
                return;
            }
            case REPELLED -> awardHold();
            default -> {
            }
        }
        contested = outcome == CaptureProgress.Outcome.CONTESTED;
        showLight();
    }

    /** @return whether nobody can take the circle right now */
    private boolean isLocked() {
        return region.getRegionalWarTracker().isProtected() || !region.getRegionalWarTracker().isCaptureUnlocked();
    }

    private double getDuration() {
        return config().captureSeconds(region.getRegionalWarTracker().getTier());
    }

    private void capture(List<FPlayer> inside) {
        Alliance winner = progress.attacker();
        progress.reset();
        for (FPlayer fighter : inside) {
            if (fighter.getWarAlliance() == winner) {
                region.getRegionalWarTracker().addContribution(fighter.getFaction(), "captures_assisted", 1);
                plugin.getWarCampaign().award(fighter, TrackEvent.CAPTURE);
            }
        }
        hide();
        winner.temporaryOccupy(region);
    }

    /** Scores a successful defense when an attack that came close enough has been pushed back to zero. */
    private void awardHold() {
        double peak = progress.takePeak();
        Alliance owner = region.getAlliance();
        var scoring = plugin.getScoringConfig();
        if (owner == null || !plugin.getCurrentWarPhase().isInfluencingScoring() || scoring.getHoldScore() <= 0
                || peak < scoring.getHoldMinProgress() * getDuration()) {
            return;
        }
        plugin.getWar().getScore().add(owner, scoring.getHoldScore(), WarScoreType.DEFENSE);
    }

    /* What players see */

    public @NotNull SiegeMeter getMeter() {
        Alliance attacker = progress.attacker();
        return new SiegeMeter(WarIcon.FLAG, Component.translatable("factions.war.hud.circle"), getShare(),
                attacker == null ? WarHudStyle.MUTED : attacker.getColor());
    }

    /** @return what the viewer should know about the circle, null if there is nothing */
    public @Nullable Component getStatus(@NotNull FPlayer viewer) {
        boolean inside = containsPosition(viewer.getPlayer().getLocation());
        if (isLocked()) {
            if (!inside || viewer.getWarAlliance() == region.getAlliance()) {
                return null;
            }
            return Component.translatable(region.getRegionalWarTracker().isProtected() ? "factions.war.hud.protected" : "factions.war.hud.locked");
        }
        Alliance attacker = progress.attacker();
        if (contested) {
            return Component.translatable("factions.war.hud.contested");
        }
        return attacker == null ? null : Component.translatable("factions.war.hud.capturing", attacker.getColoredShortName());
    }

    private void showLight() {
        if (!isLoaded(getCenterPosition()) || !CaptureCircle.isAvailable()) {
            return;
        }
        if (light == null) {
            double radiusX = (xRange.getMaximumInteger() - xRange.getMinimumInteger() + 1) / 2.0;
            double radiusZ = (zRange.getMaximumInteger() - zRange.getMinimumInteger() + 1) / 2.0;
            Location middle = new Location(region.getWorld(), xRange.getMinimumInteger() + radiusX, yRange.getMinimumInteger() + 0.1, zRange.getMinimumInteger() + radiusZ);
            light = new CaptureCircle(middle, (radiusX + radiusZ) / 2, LIGHT_HEIGHT);
        }
        CaptureCircle.State state = region.getRegionalWarTracker().isProtected() ? CaptureCircle.State.PROTECTED
                : isLocked() ? CaptureCircle.State.LOCKED : CaptureCircle.State.OPEN;
        light.update(colorOf(region.getAlliance()), state);
        light.fill(progress.attacker() == null ? null : colorOf(progress.attacker()), getShare());
        if (progress.attacker() != null) {
            CaptureCircle shown = light;
            for (int step = 0; step < ANIMATION_STEPS; step++) {
                Bukkit.getScheduler().runTaskLater(plugin, shown::animate, (long) step * ANIMATION_TICKS);
            }
        }
    }

    private static Color colorOf(@Nullable Alliance alliance) {
        return alliance == null ? Color.WHITE : Color.fromRGB(alliance.getColor().value());
    }

    private void postGuards() {
        Alliance owner = region.getAlliance();
        int wanted = owner == null ? 0 : GUARDS_PER_LEVEL * region.getRegionalWarTracker().getUpgradeLevel(WarObjectiveUpgrade.OBJECTIVE_GUARDS);
        if (guards.stream().anyMatch(guard -> !guard.isAlive() || guard.isRemoved())) {
            guards.removeIf(guard -> !guard.isAlive() || guard.isRemoved());
            nextGuard = System.currentTimeMillis() + GUARD_RETURN_MILLIS;
        }
        if (guards.size() >= wanted || System.currentTimeMillis() < nextGuard || !isLoaded(getCenterPosition())) {
            return;
        }
        Position center = getCenterPosition();
        ObjectiveGuard guard = new ObjectiveGuard(region.getWorld(), center.x() + 0.5, yRange.getMinimumInteger() + 0.1, center.z() + 0.5, region, owner, this);
        guard.makeMilitia(1);
        guards.add(guard);
    }

    private void dismissGuards() {
        guards.forEach(ObjectiveGuard::discard);
        guards.clear();
        nextGuard = 0;
    }

    @Override
    public void hide() {
        dismissGuards();
        contested = false;
        if (light != null) {
            light.close();
            light = null;
        }
    }

    @Override
    public void onTemporaryOccupy(@NotNull Alliance alliance) {
        progress.reset();
        dismissGuards();
        paintFloor(alliance);
    }

    /** Concrete in the circle shows whose it is. */
    private void paintFloor(Alliance alliance) {
        if (!isLoaded(getCenterPosition())) {
            return;
        }
        Material concrete = AllianceBlocks.concrete(alliance.getColor());
        for (int x = xRange.getMinimumInteger(); x <= xRange.getMaximumInteger(); x++) {
            for (int z = zRange.getMinimumInteger(); z <= zRange.getMaximumInteger(); z++) {
                for (int y = yRange.getMinimumInteger() - 1; y <= yRange.getMinimumInteger(); y++) {
                    if (MaterialTags.CONCRETES.isTagged(region.getWorld().getType(x, y, z))) {
                        region.getWorld().setType(x, y, z, concrete);
                    }
                }
            }
        }
    }

    @Override
    public void restore() {
        progress.reset();
    }

    @Override
    protected void loadState(@NotNull ConfigurationSection state) {
    }

    @Override
    protected void saveState(@NotNull ConfigurationSection state) {
    }

    /** Alliances with players in the circle. */
    public @NotNull Set<Alliance> getActiveAlliances() {
        return activeAlliances;
    }

    /** @return the alliance that has made progress here, null if there is none */
    public @Nullable Alliance getAttacker() {
        return progress.attacker();
    }

    /** @return how much of the circle the attacker has, from 0 to 1 */
    private double getShare() {
        return Math.clamp(progress.seconds() / getDuration(), 0, 1);
    }

    public double getProgressPercent() {
        return getShare() * 100;
    }
}

package de.erethon.factions.war.structure;

import com.magmaguy.freeminecraftmodels.customentity.VFXEntity;
import com.magmaguy.freeminecraftmodels.customentity.core.Bone;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * How a crystal looks. It is pale by itself and gets the colour of its alliance, loses splinters and light with its
 * energy, and flashes when it is hit. Only to be used while Daedalus is there, see {@link #isAvailable()}.
 */
public final class CrystalModel {

    private static final String WHOLE = "war_crystal";
    private static final String CHARGE = "war_crystal_charge";
    private static final double WORN = 0.66, BROKEN = 0.33;
    /** An almost empty crystal still shines this much. */
    private static final double FAINTEST = 0.45;
    private static final int FLASH_TICKS = 3;
    /** The model needs that long to shake. More hits only make it flash. */
    private static final long SHAKE_MILLIS = 500;
    private static final Map<UUID, VFXEntity> CHARGES = new ConcurrentHashMap<>();

    private final Location location;
    private VFXEntity model;
    private String shown;
    private Color color = Color.WHITE;
    /** What the players see right now. */
    private Color painted;
    private long flash;
    private long lastShake;

    CrystalModel(@NotNull Location location) {
        this.location = location;
    }

    public static boolean isAvailable() {
        return Bukkit.getPluginManager().isPluginEnabled("Daedalus");
    }

    /** @return false if the model does not exist */
    boolean update(double energy, @NotNull Color alliance) {
        String wanted = energy <= 0 ? WHOLE + "_empty" : energy <= BROKEN ? WHOLE + "_broken" : energy <= WORN ? WHOLE + "_worn" : WHOLE;
        color = energy <= 0 ? Color.WHITE : shade(alliance, FAINTEST + (1 - FAINTEST) * energy);
        if (model == null || model.isRemoved() || !wanted.equals(shown)) {
            VFXEntity next = VFXEntity.create(wanted, location);
            if (next == null) {
                return false;
            }
            next.setIntangible(true);
            if (model != null && !model.isRemoved()) {
                next.getSkeleton().getSkeletonWatchers().refresh();
                if (energy <= 0 && model.hasAnimation("death")) {
                    model.removeWithDeathAnimation();
                } else {
                    model.remove();
                }
            }
            model = next;
            shown = wanted;
            painted = null;
        }
        if (!color.equals(painted) && System.currentTimeMillis() - flash > FLASH_TICKS * 50) {
            paint(model, color);
            painted = color;
        }
        return true;
    }

    void hit() {
        if (model == null || model.isRemoved()) {
            return;
        }
        long now = System.currentTimeMillis();
        flash = now;
        paint(model, Color.WHITE);
        painted = Color.WHITE;
        if (now - lastShake > SHAKE_MILLIS) {
            lastShake = now;
            model.playAnimation("hit", false, false);
        }
        VFXEntity hit = model;
        Bukkit.getScheduler().runTaskLater(de.erethon.factions.Factions.get(), () -> {
            if (hit == model && !hit.isRemoved()) {
                paint(hit, color);
                painted = color;
            }
        }, FLASH_TICKS);
    }

    void remove() {
        if (model != null) {
            model.remove();
            model = null;
        }
    }

    /** @return false if the model does not exist */
    public static boolean giveCharge(@NotNull Player player, @NotNull Color alliance) {
        takeCharge(player);
        VFXEntity charge = VFXEntity.createMounted(CHARGE, player);
        if (charge == null) {
            return false;
        }
        charge.setIntangible(true);
        paint(charge, shade(alliance, 1));
        CHARGES.put(player.getUniqueId(), charge);
        return true;
    }

    public static void takeCharge(@NotNull Player player) {
        VFXEntity charge = CHARGES.remove(player.getUniqueId());
        if (charge != null) {
            charge.remove();
        }
    }

    /** Colours what is made of crystal and leaves the stone and the metal below it as they are. */
    private static void paint(@Nullable VFXEntity model, Color color) {
        if (model == null) {
            return;
        }
        for (Map.Entry<String, Bone> bone : model.getSkeleton().getBoneMap().entrySet()) {
            if (bone.getKey().equals("core") || bone.getKey().equals("orbit") || bone.getKey().startsWith("shard_")) {
                bone.getValue().setHorseLeatherArmorColor(color);
            }
        }
    }

    /** Lighter than the pure colour, because everything darker in the crystal gets lost otherwise. */
    private static Color shade(Color alliance, double light) {
        Color soft = alliance.mixColors(alliance, Color.WHITE);
        return Color.fromRGB((int) (soft.getRed() * light), (int) (soft.getGreen() * light), (int) (soft.getBlue() * light));
    }
}

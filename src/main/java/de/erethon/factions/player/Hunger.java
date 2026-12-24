package de.erethon.factions.player;

import de.erethon.factions.Factions;
import de.erethon.factions.region.WarRegion;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExhaustionEvent;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/** Slows down hunger everywhere and turns it off in war zones, as set in {@code hunger.yml}. */
public final class Hunger implements Listener {

    public record Settings(double rate, boolean offInWarZones) {

        public static @NotNull Settings load(@NotNull ConfigurationSection config) {
            return new Settings(Math.clamp(config.getDouble("rate", 0.25), 0, 2), config.getBoolean("offInWarZones", true));
        }

        public static @NotNull List<String> validate(@NotNull ConfigurationSection config) {
            List<String> errors = new ArrayList<>();
            if (!config.isInt("rate") && !config.isDouble("rate")) {
                errors.add("rate must be a number.");
            } else if (config.getDouble("rate") < 0 || config.getDouble("rate") > 2) {
                errors.add("rate must be between 0 and 2.");
            }
            if (!config.isBoolean("offInWarZones")) {
                errors.add("offInWarZones must be true or false.");
            }
            return errors;
        }

        /** @return the share of normal hunger a player gets */
        public double rate(boolean inWarZone) {
            return inWarZone && offInWarZones ? 0 : rate;
        }
    }

    private final Factions plugin;
    private Settings settings;

    public Hunger(@NotNull Factions plugin, @NotNull Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
    }

    public void setSettings(@NotNull Settings settings) {
        this.settings = settings;
    }

    @EventHandler(ignoreCancelled = true)
    private void onExhaustion(EntityExhaustionEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        double rate = plugin.getHomeService() != null && plugin.getHomeService().keepsFed(player) ? 0 : settings.rate(isInWarZone(player));
        if (rate <= 0) {
            event.setCancelled(true);
        } else {
            event.setExhaustion((float) (event.getExhaustion() * rate));
        }
    }

    /** Someone who arrives starving must not lose health to it during the war. */
    @EventHandler(ignoreCancelled = true)
    private void onStarve(EntityDamageEvent event) {
        if (event.getCause() == EntityDamageEvent.DamageCause.STARVATION && event.getEntity() instanceof Player player
                && settings.offInWarZones() && isInWarZone(player)) {
            event.setCancelled(true);
        }
    }

    private boolean isInWarZone(Player player) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        return fPlayer != null && fPlayer.getCurrentRegion() instanceof WarRegion;
    }
}

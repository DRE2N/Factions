package de.erethon.factions.region.deadlands;

import de.erethon.hecate.Hecate;
import de.erethon.hecate.mastery.MasteryConfig.Effect;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/** What masteries and trials from Hecate mean in the Dead Lands. Does nothing without Hecate. */
final class DeadLandsMasteries {

    private static final String SOURCE_TRIAL = "dead_lands_source";

    private DeadLandsMasteries() {
    }

    private static boolean isAvailable() {
        return Bukkit.getPluginManager().isPluginEnabled("Hecate");
    }

    static boolean isWarded(@NotNull Player player) {
        return isAvailable() && Access.has(player, Effect.WARDED);
    }

    /** The fog around a sealed source only kills where players can learn to walk through it. */
    static boolean isLethalFor(@NotNull Player player) {
        return isAvailable() && Access.canLearnDeadwalker() && !Access.has(player, Effect.DEADWALKER);
    }

    static void completeSourceTrial(@NotNull Player player) {
        if (isAvailable()) {
            Access.completeSourceTrial(player);
        }
    }

    /** Own class, so that Hecate classes are only loaded if the plugin is there. */
    private static final class Access {
        static boolean has(Player player, Effect effect) {
            var masteries = Hecate.getInstance().getMasteryManager();
            return masteries != null && masteries.hasEffect(player, effect);
        }

        static boolean canLearnDeadwalker() {
            var masteries = Hecate.getInstance().getMasteryManager();
            return masteries != null && masteries.isEnabled() && masteries.getConfig().masteries().values().stream()
                    .anyMatch(mastery -> mastery.effect() == Effect.DEADWALKER && !mastery.hidden());
        }

        static void completeSourceTrial(Player player) {
            var traits = Hecate.getInstance().getTraitManager();
            if (traits != null) {
                traits.completeTrial(player, SOURCE_TRIAL);
            }
        }
    }
}

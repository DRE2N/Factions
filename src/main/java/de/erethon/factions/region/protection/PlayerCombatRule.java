package de.erethon.factions.region.protection;

import de.erethon.factions.Factions;
import de.erethon.factions.entity.Relation;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionMode;
import de.erethon.hecate.arenas.ArenaFights;
import de.erethon.spellbook.api.Hostility;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

/**
 * Whether one player may fight another. Damage and everything else a skill does to a player, such as pulls, stuns
 * and slows, get their answer here, so that the two cannot drift apart.
 */
public final class PlayerCombatRule implements Hostility.Rule {

    public enum Verdict {
        ALLOWED,
        /** The defender stands on land without fights between players, or the two are not at odds. */
        PROTECTED,
        /** Enemies, but the war is in a phase without fights. */
        WRONG_PHASE
    }

    private static final PlayerCombatRule INSTANCE = new PlayerCombatRule();

    private PlayerCombatRule() {
    }

    /** Safe to call again after a reload. */
    public static void register() {
        Hostility.removeRule(INSTANCE);
        Hostility.addRule(INSTANCE);
    }

    /** Opponents in a running arena match fight each other, whatever their alliances are and wherever the arena is. */
    public static boolean areArenaOpponents(Player attacker, Player defender) {
        return Bukkit.getPluginManager().isPluginEnabled("Hecate") && Arenas.areOpponents(attacker, defender);
    }

    /** On its own, so that the class of Hecate is only needed with Hecate. */
    private static final class Arenas {
        private static boolean areOpponents(Player attacker, Player defender) {
            return ArenaFights.areOpponents(attacker, defender);
        }
    }

    public static Verdict judge(FPlayer attacker, FPlayer defender) {
        if (areArenaOpponents(attacker.getPlayer(), defender.getPlayer())) {
            return Verdict.ALLOWED;
        }
        return judge(attacker, defender, defender.getCurrentRegion());
    }

    /** @param defenderRegion where the defender, or the body they left behind, is */
    public static Verdict judge(FPlayer attacker, FPlayer defender, @Nullable Region defenderRegion) {
        if (defenderRegion != null) {
            RegionMode mode = defenderRegion.getMode();
            if (mode == RegionMode.PVE || mode == RegionMode.SAFE_ZONE) {
                return Verdict.PROTECTED;
            }
        }
        Relation relation = attacker.getRelation(defender);
        if (!relation.canAttack()) {
            return Verdict.PROTECTED;
        }
        if (relation == Relation.ENEMY && !Factions.get().getCurrentWarPhase().isAllowPvP()) {
            return Verdict.WRONG_PHASE;
        }
        return Verdict.ALLOWED;
    }

    /** Creatures are not judged here: a monster may pull a player anywhere, and what players do to creatures is damage. */
    @Override
    public boolean allows(LivingEntity actor, LivingEntity target) {
        if (!(actor instanceof Player attacker)) {
            return true;
        }
        Factions plugin = Factions.get();
        FPlayer loggedOut = target instanceof Player ? null : plugin.getLoggedOutPlayers().getPlayerOf(target);
        if (loggedOut == null && !(target instanceof Player)) {
            return true;
        }
        if (plugin.getFConfig().isExcludedWorld(attacker.getWorld())) {
            return true;
        }
        FPlayer fAttacker = plugin.getFPlayerCache().getByPlayer(attacker);
        Verdict verdict = loggedOut != null ? judge(fAttacker, loggedOut, plugin.getRegionManager().getRegionByLocation(target.getLocation()))
                : judge(fAttacker, plugin.getFPlayerCache().getByPlayer((Player) target));
        return verdict == Verdict.ALLOWED;
    }
}

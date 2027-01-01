package de.erethon.factions.region.protection;

import de.erethon.factions.Factions;
import de.erethon.factions.entity.Relation;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionMode;
import de.erethon.spellbook.api.Hostility;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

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

    public static Verdict judge(FPlayer attacker, FPlayer defender) {
        Region defenderRegion = defender.getCurrentRegion();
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
        if (!(actor instanceof Player attacker) || !(target instanceof Player defender)) {
            return true;
        }
        Factions plugin = Factions.get();
        if (plugin.getFConfig().isExcludedWorld(attacker.getWorld())) {
            return true;
        }
        return judge(plugin.getFPlayerCache().getByPlayer(attacker), plugin.getFPlayerCache().getByPlayer(defender)) == Verdict.ALLOWED;
    }
}

package de.erethon.factions.entity;

import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.faction.Faction;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.jetbrains.annotations.NotNull;

/**
 * @author Fyreum
 */
public enum Relation {

    /**
     * Both parties are part of the same alliance, but are either in separate factions or none.
     * If both parties are in separate factions, the other one has authorised the first to build on its territory.
     */
    ALLY(true, false, NamedTextColor.DARK_PURPLE),
    /**
     * Both parties are in separate alliances and factions.
     */
    ENEMY(false, true, NamedTextColor.RED),
    /**
     * Both parties are in the same faction.
     */
    FACTION(true, false, NamedTextColor.GREEN),
    /**
     * One or both of the parties are not part of any alliance or faction.
     */
    NEUTRAL(true, true, NamedTextColor.WHITE),
    /**
     * Both parties are part of the same alliance, but are in separate factions.
     */
    PROTECTED_ALLY(false, false, NamedTextColor.DARK_PURPLE),

    ;

    private final boolean build, attack;
    private final TextColor color;

    Relation(boolean build, boolean attack, TextColor color) {
        this.build = build;
        this.attack = attack;
        this.color = color;
    }

    public boolean canBuild() {
        return build;
    }

    /** Owned land is closed to players without an alliance, although they are neutral to everybody. */
    public boolean canBuildOn(boolean owned, boolean hasAlliance) {
        return build && (hasAlliance || !owned);
    }

    public boolean canAttack() {
        return attack;
    }

    public @NotNull TextColor getColor() {
        return color;
    }

    /* Statics */

    /** The alliance a player fights for: the hiring alliance while they are under a mercenary contract. */
    private static Alliance warAlliance(FEntity entity) {
        if (entity instanceof de.erethon.factions.player.FPlayer fPlayer) {
            de.erethon.factions.war.landsturm.Mercenaries mercenaries = de.erethon.factions.Factions.get().getMercenaries();
            if (mercenaries != null) {
                return mercenaries.getWarAlliance(fPlayer);
            }
        }
        return entity.getAlliance();
    }

    public static @NotNull Relation getRelation(@NotNull FEntity entity, FEntity other) {
        return getRelation(entity, other, warAlliance(entity), warAlliance(other));
    }

    /**
     * Whether the entity may build on the land. A town belongs to its members and to those of its alliance it has authorised. On land without a town, a mercenary
     * builds where their own alliance lets them, not where the hiring one would.
     */
    public static boolean canBuildOn(@NotNull FEntity entity, @NotNull FEntity land) {
        if (land.hasFaction()) {
            Faction town = land.getFaction();
            Faction builder = entity.getFaction();
            return canBuildInTown(builder == town, entity.hasAlliance() && entity.getAlliance() == town.getAlliance(),
                    builder != null && town.isAuthorisedBuilder(builder));
        }
        return getRelation(entity, land, entity.getAlliance(), land.getAlliance()).canBuildOn(land.hasFaction(), entity.hasAlliance());
    }

    /** What a town has allowed another ends as soon as they are not in the same alliance anymore. */
    static boolean canBuildInTown(boolean member, boolean sameAlliance, boolean authorised) {
        return member || sameAlliance && authorised;
    }

    private static @NotNull Relation getRelation(FEntity entity, FEntity other, Alliance alliance, Alliance allianceOther) {
        if (alliance == null || allianceOther == null) {
            return NEUTRAL;
        }
        if (alliance != allianceOther) {
            return ENEMY;
        }
        if (alliance != entity.getAlliance() || allianceOther != other.getAlliance()) {
            return ALLY; // a mercenary and their employer
        }
        Faction faction = entity.getFaction();
        Faction factionOther = other.getFaction();
        if (faction == null) {
            return factionOther == null ? ALLY : PROTECTED_ALLY;
        }
        if (factionOther == null) {
            return ALLY;
        }
        if (faction == factionOther) {
            return FACTION;
        }
        return factionOther.isAuthorisedBuilder(faction) ? ALLY : PROTECTED_ALLY;
    }
}

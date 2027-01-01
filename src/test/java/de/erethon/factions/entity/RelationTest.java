package de.erethon.factions.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RelationTest {

    @Test
    void nobodyBuildsInATownWithoutAnAlliance() {
        assertFalse(Relation.NEUTRAL.canBuildOn(true, false));
    }

    @Test
    void openLandStaysOpenWithoutAnAlliance() {
        assertTrue(Relation.NEUTRAL.canBuildOn(false, false));
    }

    @Test
    void membersBuildInTheirTownAndOthersOfTheAllianceDoNot() {
        assertTrue(Relation.FACTION.canBuildOn(true, true));
        assertFalse(Relation.PROTECTED_ALLY.canBuildOn(true, true));
        assertFalse(Relation.ENEMY.canBuildOn(true, true));
    }

    @Test
    void aTownDecidesWhoOfItsAllianceBuildsThere() {
        assertTrue(Relation.canBuildInTown(true, false, false), "member without an alliance");
        assertTrue(Relation.canBuildInTown(false, true, true), "authorised ally");
        assertFalse(Relation.canBuildInTown(false, true, false), "ally");
        assertFalse(Relation.canBuildInTown(false, false, true), "authorised, but in another alliance by now");
        assertFalse(Relation.canBuildInTown(false, false, false), "stranger");
    }

    @Test
    void theAllianceBuildsOnItsOpenLand() {
        assertTrue(Relation.ALLY.canBuildOn(false, true));
        assertFalse(Relation.ENEMY.canBuildOn(false, true));
    }
}

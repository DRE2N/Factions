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
    void theAllianceBuildsOnItsOpenLand() {
        assertTrue(Relation.ALLY.canBuildOn(false, true));
        assertFalse(Relation.ENEMY.canBuildOn(false, true));
    }
}

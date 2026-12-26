package de.erethon.factions.building;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FSetTagTest {

    @Test
    void requirementsSeeReloadedMaterials() {
        FSetTag vegetables = new FSetTag("VEGETABLES", Set.of(Material.CARROT));
        BlockRequirement requirement = new BlockRequirement(vegetables, 30);
        assertFalse(requirement.matches(Material.CARROTS));
        vegetables.setMaterials(Set.of(Material.CARROTS, Material.POTATOES, Material.BEETROOTS));
        assertTrue(requirement.matches(Material.CARROTS));
        assertTrue(requirement.matches(Material.POTATOES));
        assertFalse(requirement.matches(Material.CARROT));
    }
}

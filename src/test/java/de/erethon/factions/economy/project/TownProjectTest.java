package de.erethon.factions.economy.project;

import de.erethon.factions.economy.resource.Resource;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TownProjectTest {

    /** The treasury pays exactly the reward, and no goods are asked for without pay. */
    @Test
    void rewardIsSplitCompletely() {
        Map<Resource, Integer> goods = Map.of(Resource.GRAIN, 1000, Resource.WOOD, 1, Resource.STONE, 7);
        for (long reward = 3; reward < 500; reward++) {
            Map<Resource, Long> shares = TownProjects.share(goods, reward);
            assertEquals(reward, shares.values().stream().mapToLong(Long::longValue).sum());
            assertTrue(shares.values().stream().allMatch(share -> share >= 1));
        }
    }

    @Test
    void survivesARestart() throws Exception {
        TownProject project = new TownProject(UUID.randomUUID(), 4, "Straße: \"Nord\"", "# Zweck", new TownProject.Place("Erethon", 1.5, 70, -3.5, UUID.randomUUID()),
                List.of("kitchen", "infirmary"), Map.of(Resource.GRAIN, 90, Resource.WOOD, 10), 1234L);
        UUID much = UUID.randomUUID();
        UUID little = UUID.randomUUID();
        project.deliver(much, "Much", Resource.GRAIN, 90);
        project.deliver(little, "Little", Resource.WOOD, 4);
        assertTrue(project.vote(little, "infirmary"));
        project = TownProject.load(project.save());
        assertEquals("Straße: \"Nord\"", project.title());
        assertEquals("infirmary", project.voteOf(little));
        assertEquals(List.of(much), project.helpers(0.05));
        assertTrue(!project.isComplete());
        project.deliver(much, "Much", Resource.WOOD, 6);
        assertTrue(project.isComplete());
        project.begin(9999L);
        project = TownProject.load(project.save());
        assertEquals("infirmary", project.service());
        assertEquals(9999L, project.ends());
    }
}

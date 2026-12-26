package de.erethon.factions.building;

import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuildSiteStrayPanelTest {

    private final Location site = new Location(null, 3948, 15.5, -2343);

    @Test
    void panelsOfTheSiteMatchWithAndWithoutChests() {
        assertTrue(BuildSite.isPanelPosition(site, new Location(null, 3948, 15.5, -2343)));
        assertTrue(BuildSite.isPanelPosition(site, new Location(null, 3948, 16.75, -2343)));
    }

    @Test
    void panelsOfNeighboursDoNotMatch() {
        assertFalse(BuildSite.isPanelPosition(site, new Location(null, 3948, 15.5, -2346)));
        assertFalse(BuildSite.isPanelPosition(site, new Location(null, 3949, 15.5, -2343)));
        assertFalse(BuildSite.isPanelPosition(site, new Location(null, 3948, 18.5, -2343)));
    }
}

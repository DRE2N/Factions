package de.erethon.factions.building.effects;

import de.erethon.factions.building.BuildSite;
import de.erethon.factions.building.BuildingEffect;
import de.erethon.factions.building.BuildingEffectData;
import de.erethon.factions.region.RegionPOIContainer;
import de.erethon.factions.region.RegionPOIType;
import de.erethon.factions.util.FLogger;
import io.papermc.paper.math.Position;
import org.bukkit.Location;
import org.jetbrains.annotations.NotNull;

public class SetFHome extends BuildingEffect {

    RegionPOIContainer container;

    public SetFHome(@NotNull BuildingEffectData data, BuildSite site) {
        super(data, site);
    }

    @Override
    public void apply() {
        if (site.getNamedPositions().containsKey("fhome")) {
            Position pos = site.getNamedPositions().get("fhome");
            if (pos == null) {
                FLogger.WARN.log("SetFHome effect requires a named position 'fhome' in the build site " + site.getBuilding().getId() + ".");
                return;
            }
            faction.setFHome(new Location(site.getInteractive().getWorld(), pos.x(), pos.y(), pos.z()));
            container = new RegionPOIContainer(pos, site);
            site.getRegion().addPOI(RegionPOIType.F_HOME, container);
        }
    }

    @Override
    public void remove() {
        if (container == null) {
            return; // Never set a home, so the faction keeps the one it has
        }
        faction.setFHome(null);
        site.getRegion().removePOI(RegionPOIType.F_HOME, container);
    }
}

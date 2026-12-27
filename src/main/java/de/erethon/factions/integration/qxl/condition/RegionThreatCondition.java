package de.erethon.factions.integration.qxl.condition;

import de.erethon.factions.region.Region;
import de.erethon.factions.region.living.LivingRegions;
import de.erethon.factions.region.living.Threat;
import de.erethon.questsxl.common.Quester;
import de.erethon.questsxl.common.doc.QLoadableDoc;
import de.erethon.questsxl.common.doc.QParamDoc;
import de.erethon.questsxl.common.script.QConfig;

import java.util.Locale;

@QLoadableDoc(
        value = "region_threat",
        description = "Checks how much enemies have taken over the region the player or event is in. Regions that are not active are calm.",
        shortExample = "region_threat: min=threatened",
        longExample = {
                "region_threat:",
                "  min: uneasy",
                "  max: threatened",
        }
)
public class RegionThreatCondition extends FBaseCondition {

    @QParamDoc(name = "min", description = "The lowest threat. One of `calm`, `uneasy`, `threatened`, `occupied`", def = "calm")
    private Threat min;
    @QParamDoc(name = "max", description = "The highest threat. One of `calm`, `uneasy`, `threatened`, `occupied`", def = "occupied")
    private Threat max;

    @Override
    public boolean checkInternal(Quester quester) {
        LivingRegions living = factions.getLivingRegions();
        Region region = quester.getLocation() == null ? null : factions.getRegionManager().getRegionByLocation(quester.getLocation());
        Threat threat = living == null || !living.isActive(region) ? Threat.CALM : living.threat(region);
        return threat.compareTo(min) >= 0 && threat.compareTo(max) <= 0 ? success(quester) : fail(quester);
    }

    @Override
    public void load(QConfig cfg) {
        super.load(cfg);
        min = Threat.valueOf(cfg.getString("min", "calm").toUpperCase(Locale.ROOT));
        max = Threat.valueOf(cfg.getString("max", "occupied").toUpperCase(Locale.ROOT));
    }
}

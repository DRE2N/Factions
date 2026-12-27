package de.erethon.factions.integration.qxl.condition;

import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.PvERegion;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.living.Influence.Standing;
import de.erethon.factions.region.living.LivingRegions;
import de.erethon.questsxl.common.Quester;
import de.erethon.questsxl.common.doc.QLoadableDoc;
import de.erethon.questsxl.common.doc.QParamDoc;
import de.erethon.questsxl.common.script.QConfig;
import de.erethon.questsxl.player.QPlayer;

import java.util.Locale;

@QLoadableDoc(
        value = "region_standing",
        description = "Checks what the alliance of the player has reached in the region they are in. Use it for traders and people who only talk to those they know.",
        shortExample = "region_standing: min=tolerated",
        longExample = {
                "region_standing:",
                "  min: present",
        }
)
public class RegionStandingCondition extends FBaseCondition {

    @QParamDoc(name = "min", description = "The standing the alliance needs. One of `stranger`, `tolerated`, `present`, `dominant`", required = true)
    private Standing min;

    @Override
    public boolean checkInternal(Quester quester) {
        LivingRegions living = factions.getLivingRegions();
        if (living == null || !(quester instanceof QPlayer qPlayer)) return fail(quester);
        FPlayer fPlayer = factions.getFPlayerCache().getByPlayer(qPlayer.getPlayer());
        Region region = factions.getRegionManager().getRegionByLocation(qPlayer.getPlayer().getLocation());
        return fPlayer != null && region instanceof PvERegion pve && living.standing(pve, fPlayer.getAlliance()).compareTo(min) >= 0 ? success(quester) : fail(quester);
    }

    @Override
    public void load(QConfig cfg) {
        super.load(cfg);
        min = Standing.valueOf(cfg.getString("min").toUpperCase(Locale.ROOT));
    }
}

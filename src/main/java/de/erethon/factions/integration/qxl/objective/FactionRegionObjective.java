package de.erethon.factions.integration.qxl.objective;

import de.erethon.factions.event.FPlayerCrossRegionEvent;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.Region;
import de.erethon.questsxl.common.doc.QLoadableDoc;
import de.erethon.questsxl.common.doc.QParamDoc;
import de.erethon.questsxl.common.script.QConfig;
import de.erethon.questsxl.common.script.QTranslatable;
import de.erethon.questsxl.component.objective.ActiveObjective;
import de.erethon.questsxl.player.QPlayer;
import org.bukkit.entity.Player;

@QLoadableDoc(
        value = "faction_region",
        description = "Objective completed when the player enters a specific faction region.",
        shortExample = "faction_region: region=Arvisburg",
        longExample = {
                "faction_region:",
                "  region: Theanor"
        })
public class FactionRegionObjective extends FBaseObjective<FPlayerCrossRegionEvent> {

    @QParamDoc(name = "region", description = "The name of the faction region the player must enter.", required = true)
    private Region region;

    @Override
    protected QTranslatable getDefaultDisplayText(Player player) {
        return QTranslatable.fromString("en=Enter Region " + region.getName() + "; de=Betrete Region " + region.getName());
    }

    @Override
    public Class<FPlayerCrossRegionEvent> getEventType() {
        return FPlayerCrossRegionEvent.class;
    }

    @Override
    public void onStart(ActiveObjective active) {
        super.onStart(active);
        checkPresence(active);
    }

    @Override
    public void onResume(ActiveObjective active) {
        super.onResume(active);
        checkPresence(active);
    }

    /** Who is already in the region does not cross its border. A tick later, because the stage is still starting. */
    private void checkPresence(ActiveObjective active) {
        if (!(active.getHolder() instanceof QPlayer holder)) return;
        active.getRuntimeScope().later(() -> {
            Player player = holder.getPlayer();
            if (player == null || !player.isOnline()) return;
            FPlayer fPlayer = getFPlayer(holder);
            if (fPlayer == null || !region.equals(fPlayer.getLastRegion()) || !conditions(player)) return;
            checkCompletion(active, this, holder);
        }, 1);
    }

    @Override
    public void check(ActiveObjective activeObjective, FPlayerCrossRegionEvent fPlayerCrossRegionEvent) {
        if  (!conditions(fPlayerCrossRegionEvent.getFPlayer().getPlayer())) return;
        if (fPlayerCrossRegionEvent.getNewRegion() != null && fPlayerCrossRegionEvent.getNewRegion().equals(region)) {
            checkCompletion(activeObjective, this, getQPlayer(fPlayerCrossRegionEvent.getFPlayer()));
        }
    }

    @Override
    public void load(QConfig cfg) {
        super.load(cfg);
        String regionName = cfg.getString("region");
        region = factions.getRegionManager().getRegionByName(regionName);
        if  (region == null) {
            throw new RuntimeException("Region " + regionName + " does not exist. (FactionRegionObjective in " + id() + ")");
        }
    }
}

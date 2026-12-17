package de.erethon.factions.integration.qxl.action;

import de.erethon.factions.player.FPlayer;
import de.erethon.questsxl.common.Quester;
import de.erethon.questsxl.common.doc.QLoadableDoc;
import de.erethon.questsxl.common.doc.QParamDoc;
import de.erethon.questsxl.common.script.QConfig;

@QLoadableDoc(
        value = "rescue_resident",
        description = "The player has rescued a resident, who then helps them with resting in inns and can move into their town. "
                + "Residents are set up under \"Hearth & Residents\". Nothing happens if the player has rescued them before.",
        shortExample = "rescue_resident: resident=miner",
        longExample = {
                "rescue_resident:",
                "  resident: miner",
        }
)
public class RescueResidentAction extends FBaseAction {

    @QParamDoc(name = "resident", description = "The ID of the resident.", required = true)
    private String resident;

    @Override
    public void playInternal(Quester quester) {
        if (!conditions(quester)) return;
        FPlayer fPlayer = getFPlayer(quester);
        if (fPlayer != null) {
            factions.getHomeService().rescue(fPlayer, resident);
        }
        onFinish(quester);
    }

    @Override
    public void load(QConfig cfg) {
        super.load(cfg);
        resident = cfg.getString("resident");
        if (resident == null || resident.isBlank()) {
            throw new IllegalArgumentException("rescue_resident needs a resident ID.");
        }
    }
}

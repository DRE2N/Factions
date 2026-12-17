package de.erethon.factions.integration.qxl.action;

import de.erethon.questsxl.common.Quester;
import de.erethon.questsxl.common.doc.QLoadableDoc;
import de.erethon.questsxl.common.doc.QParamDoc;
import de.erethon.questsxl.common.script.QConfig;
import de.erethon.questsxl.player.QPlayer;

@QLoadableDoc(
        value = "scaled_level",
        description = "Scales the player to a fixed level for a scripted fight, for example every class at level 5 in the prologue. "
                + "PvP regions still use their own level. Use level 0 to end it; it also ends on logout.",
        shortExample = "scaled_level: level=5",
        longExample = {
                "scaled_level:",
                "  level: 0",
        }
)
public class ScaledLevelAction extends FBaseAction {

    @QParamDoc(name = "level", description = "The level to scale to, or 0 to return to the normal level.", def = "0")
    private int level;

    @Override
    public void playInternal(Quester quester) {
        if (!conditions(quester)) return;
        if (quester instanceof QPlayer qPlayer && qPlayer.getPlayer() != null) {
            factions.getFPlayerListener().setQuestScaledLevel(qPlayer.getPlayer(), level);
        }
        onFinish(quester);
    }

    @Override
    public void load(QConfig cfg) {
        super.load(cfg);
        level = cfg.getInt("level", 0);
        if (level < 0 || level > 100) {
            throw new IllegalArgumentException("scaled_level needs a level between 0 and 100.");
        }
    }
}

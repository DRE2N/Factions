package de.erethon.factions.integration.qxl.action;

import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.player.FPlayer;
import de.erethon.questsxl.common.Quester;
import de.erethon.questsxl.common.doc.QLoadableDoc;
import de.erethon.questsxl.common.doc.QParamDoc;
import de.erethon.questsxl.common.script.QConfig;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

@QLoadableDoc(
        value = "alliance_status",
        description = "Tells the player how many active players an alliance has, whether joining it grants the recruit bonus "
                + "or it is crowded, and how alliance switching works. Writes to the chat. In a dialogue, use %alliance_2_active% and %alliance_2_note% in the text instead.",
        shortExample = "alliance_status: alliance=2",
        longExample = {
                "alliance_status:",
                "  alliance: 2",
        }
)
public class AllianceStatusAction extends FBaseAction {

    @QParamDoc(name = "alliance", description = "The ID of the alliance to describe.")
    private int allianceId;

    @Override
    public void playInternal(Quester quester) {
        if (!conditions(quester)) return;
        FPlayer fPlayer = getFPlayer(quester);
        Alliance alliance = allianceCache.getById(allianceId);
        Player player = fPlayer == null ? null : fPlayer.getPlayer();
        if (player != null && alliance != null) {
            for (Component line : factions.getAllianceChoice().statusLines(player, fPlayer, alliance)) {
                player.sendMessage(line);
            }
        }
        onFinish(quester);
    }

    @Override
    public void load(QConfig cfg) {
        super.load(cfg);
        allianceId = cfg.getInt("alliance", -1);
        if (allianceId < 0) {
            throw new IllegalArgumentException("alliance_status needs an alliance ID.");
        }
    }
}

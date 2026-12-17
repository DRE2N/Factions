package de.erethon.factions.integration.qxl.action;

import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.war.campaign.WarCouncil;
import de.erethon.questsxl.common.Quester;
import de.erethon.questsxl.common.doc.QLoadableDoc;
import de.erethon.questsxl.common.doc.QParamDoc;
import de.erethon.questsxl.common.script.QConfig;

@QLoadableDoc(
        value = "faction_war_council",
        description = "Meta reward: gives an alliance a buff for its next war night. guard_health makes objective guards tougher, "
                + "repairs lets castle repairs save supplies. The strength is set in war/campaign.yml under council. "
                + "Use it on success only; there is never a penalty for failing.",
        shortExample = "faction_war_council: buff=guard_health; alliance=0",
        longExample = {
                "faction_war_council:",
                "  buff: repairs",
                "  alliance: 1",
        }
)
public class FactionWarCouncilAction extends FBaseAction {

    @QParamDoc(name = "buff", description = "guard_health or repairs.", required = true)
    private WarCouncil.Buff buff;
    @QParamDoc(name = "alliance", description = "The alliance that gets the buff. Leave it out to use the player's alliance.", def = "-1")
    private int allianceId = -1;

    @Override
    public void playInternal(Quester quester) {
        if (!conditions(quester)) return;
        Factions plugin = Factions.get();
        Alliance alliance = allianceId >= 0 ? plugin.getAllianceCache().getById(allianceId) : null;
        if (alliance == null && allianceId < 0) {
            FPlayer fPlayer = getFPlayer(quester);
            alliance = fPlayer == null ? null : fPlayer.getAlliance();
        }
        if (alliance != null && plugin.getWarCampaign() != null) {
            plugin.getWarCampaign().grantCouncil(alliance, buff);
        }
        onFinish(quester);
    }

    @Override
    public void load(QConfig cfg) {
        super.load(cfg);
        buff = WarCouncil.Buff.parse(cfg.getString("buff", null));
        if (buff == null) {
            throw new IllegalArgumentException("faction_war_council needs buff: guard_health or repairs.");
        }
        allianceId = cfg.getInt("alliance", -1);
    }
}

package de.erethon.factions.integration.qxl.action;

import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.war.campaign.CampaignConfig;
import de.erethon.questsxl.common.Quester;
import de.erethon.questsxl.common.doc.QLoadableDoc;
import de.erethon.questsxl.common.doc.QParamDoc;
import de.erethon.questsxl.common.script.QConfig;

@QLoadableDoc(
        value = "faction_war_effort",
        description = "Alliance meta reward: adds goods to the war effort board of the player's alliance and/or grants extra "
                + "war effort tiers. It ignores the daily town limit. Use it for world events, alliance quests and seasonal goals.",
        shortExample = "faction_war_effort: tiers=1",
        longExample = {
                "faction_war_effort:",
                "  resource: weapons",
                "  amount: 200",
        }
)
public class FactionWarEffortAction extends FBaseAction {

    @QParamDoc(name = "resource", description = "The board good to add (a resource ID or supplies). Leave it out to only grant tiers.")
    private String good;
    @QParamDoc(name = "amount", description = "How much of the good to add.", def = "0")
    private int amount;
    @QParamDoc(name = "tiers", description = "Extra war effort tiers to grant.", def = "0")
    private int tiers;

    @Override
    public void playInternal(Quester quester) {
        if (!conditions(quester)) return;
        FPlayer fPlayer = getFPlayer(quester);
        if (fPlayer == null) return;
        Alliance alliance = fPlayer.getAlliance();
        if (alliance != null) {
            Factions.get().getWarCampaign().grantMeta(alliance, good, amount, tiers);
        }
        onFinish(quester);
    }

    @Override
    public void load(QConfig cfg) {
        super.load(cfg);
        String id = cfg.getString("resource", null);
        if (id != null) {
            if (id.equalsIgnoreCase(CampaignConfig.SUPPLIES)) {
                good = CampaignConfig.SUPPLIES;
            } else if (Resource.getById(id.toLowerCase()) != null) {
                good = Resource.getById(id.toLowerCase()).getId();
            } else {
                throw new IllegalArgumentException("Unknown faction resource: " + id);
            }
        }
        amount = cfg.getInt("amount", 0);
        tiers = cfg.getInt("tiers", 0);
        if (amount < 0 || tiers < 0 || (amount == 0 && tiers == 0)) {
            throw new IllegalArgumentException("faction_war_effort needs a positive amount or tiers.");
        }
        if (amount > 0 && good == null) {
            throw new IllegalArgumentException("faction_war_effort needs a resource when it adds an amount.");
        }
    }
}

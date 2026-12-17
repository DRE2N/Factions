package de.erethon.factions.integration.qxl.action;

import de.erethon.factions.economy.FStorage;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import de.erethon.questsxl.common.Quester;
import de.erethon.questsxl.common.doc.QLoadableDoc;
import de.erethon.questsxl.common.doc.QParamDoc;
import de.erethon.questsxl.common.script.QConfig;

@QLoadableDoc(
        value = "faction_resource",
        description = "Adds resources to, or removes them from, the storage of the player's faction. "
                + "Added resources are capped at the storage limit. Removing more than the faction has empties the stock.",
        shortExample = "faction_resource: resource=stone; amount=200",
        longExample = {
                "faction_resource:",
                "  resource: weapons",
                "  amount: 50",
        }
)
public class FactionResourceAction extends FBaseAction {

    @QParamDoc(name = "resource", description = "The resource to change.", required = true)
    private Resource resource;
    @QParamDoc(name = "amount", description = "How much to add. Use a negative number to remove resources.", required = true)
    private int amount;

    @Override
    public void playInternal(Quester quester) {
        if (!conditions(quester)) return;
        FPlayer fPlayer = getFPlayer(quester);
        if (fPlayer == null) return;
        Faction faction = fPlayer.getFaction();
        if (faction == null) return;
        FStorage storage = faction.getStorage();
        if (amount > 0) {
            storage.addResource(resource, amount);
        } else if (amount < 0) {
            storage.removeResource(resource, Math.min(-amount, storage.getResource(resource)));
        }
        onFinish(quester);
    }

    @Override
    public void load(QConfig cfg) {
        super.load(cfg);
        String id = cfg.getString("resource", null);
        if (id == null) {
            throw new IllegalArgumentException("faction_resource needs a resource.");
        }
        try {
            resource = Resource.valueOf(id.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown faction resource: " + id);
        }
        amount = cfg.getInt("amount", 0);
    }
}

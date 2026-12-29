package de.erethon.factions.integration.qxl.action;

import de.erethon.factions.war.hud.WarIcon;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.war.WarUpgradeConfig;
import de.erethon.questsxl.common.Quester;
import de.erethon.questsxl.common.doc.QLoadableDoc;
import de.erethon.questsxl.common.doc.QParamDoc;
import de.erethon.questsxl.common.script.QConfig;
import net.kyori.adventure.text.Component;

@QLoadableDoc(
        value = "faction_war_supply",
        description = "Adds war supply to the war chest of the player's alliance (the war effort from PvE). "
                + "Without a resource it adds repair supplies. Each player can add at most warChest.dailyPlayerCap "
                + "goods per day (logistics.yml); the chest's capacity also limits it. Faction leaders send the chest to the front.",
        shortExample = "faction_war_supply: amount=20",
        longExample = {
                "faction_war_supply:",
                "  resource: weapons",
                "  amount: 10",
        }
)
public class FactionWarSupplyAction extends FBaseAction {

    @QParamDoc(name = "resource", description = "The war good to add. Leave it out for repair supplies.", def = "supplies")
    private Resource resource;
    @QParamDoc(name = "amount", description = "How much to add. Must be positive.", required = true)
    private int amount;

    @Override
    public void playInternal(Quester quester) {
        if (!conditions(quester)) return;
        FPlayer fPlayer = getFPlayer(quester);
        if (fPlayer == null) return;
        Alliance alliance = fPlayer.getAlliance();
        if (alliance != null) {
            int allowed = fPlayer.takeWarSupplyAllowance(amount, Factions.get().getLogisticsConfig().getWarChestDailyPlayerCap());
            int added = alliance.getWarChest().add(resource, allowed);
            fPlayer.refundWarSupplyAllowance(allowed - added);
            if (added > 0) {
                alliance.saveData();
                Factions.get().getWarHud().answer(fPlayer.getPlayer(), WarIcon.CART, FMessage.WAR_CHEST_SUPPLIED.message(Component.text(added),
                        resource == null ? Component.text(WarUpgradeConfig.SUPPLIES) : resource.displayName(),
                        Component.text(alliance.getName())));
            } else if (allowed > 0) {
                Factions.get().getWarHud().answer(fPlayer.getPlayer(), WarIcon.CART, FMessage.WAR_CHEST_FULL.message());
            } else {
                Factions.get().getWarHud().answer(fPlayer.getPlayer(), WarIcon.CART, FMessage.WAR_CHEST_DAILY_CAP.message(String.valueOf(Factions.get().getLogisticsConfig().getWarChestDailyPlayerCap())));
            }
        }
        onFinish(quester);
    }

    @Override
    public void load(QConfig cfg) {
        super.load(cfg);
        String id = cfg.getString("resource", null);
        if (id != null && !id.equalsIgnoreCase(WarUpgradeConfig.SUPPLIES)) {
            try {
                resource = Resource.valueOf(id.toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Unknown faction resource: " + id);
            }
        }
        amount = cfg.getInt("amount", 0);
        if (amount <= 0) {
            throw new IllegalArgumentException("faction_war_supply needs a positive amount.");
        }
    }
}

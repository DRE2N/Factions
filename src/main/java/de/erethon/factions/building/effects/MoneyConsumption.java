package de.erethon.factions.building.effects;

import de.erethon.factions.building.BuildSite;
import de.erethon.factions.building.BuildingEffect;
import de.erethon.factions.building.BuildingEffectData;
import de.erethon.factions.economy.FEconomy;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.CompletableFuture;

public class MoneyConsumption extends BuildingEffect {

    private final int amount;
    private final boolean shouldDisableBuilding;

    private boolean buildingIsDisabled = false;
    /** For the payday that is going on. */
    private @Nullable CompletableFuture<Boolean> payment;

    public MoneyConsumption(@NotNull BuildingEffectData data, BuildSite site) {
        super(data, site);
        amount = data.getInt("amount");
        shouldDisableBuilding = data.getBoolean("disableBuilding", true);
    }

    @Override
    public @NotNull CompletableFuture<?> payUpkeep() {
        payment = amount == 0 ? CompletableFuture.completedFuture(true) : faction.getFAccount().withdraw(amount, FEconomy.TAX_CURRENCY, "Payday for " + site.getName(), site.getUuid());
        return payment;
    }

    @Override
    public void onPayday() {
        if (payment == null) {
            return; // Finished while the others were paying
        }
        boolean paid = !payment.isCompletedExceptionally() && payment.getNow(false);
        payment = null;
        if (buildingIsDisabled) {
            buildingIsDisabled = false;
            enableOtherEffects();
        }
        if (!paid && shouldDisableBuilding) {
            disableOtherEffects();
            buildingIsDisabled = true;
        }
    }
}

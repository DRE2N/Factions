package de.erethon.factions.economy;


import org.jetbrains.annotations.NotNull;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * @author Fyreum
 */
public class FAccountDummy implements FAccount {

    public static final FAccountDummy INSTANCE = new FAccountDummy();

    @Override
    public boolean canAfford(double amount) {
        return true;
    }

    @Override
    public boolean canAfford(double amount, String currencyId) {
        return true;
    }

    @Override
    public @NotNull CompletableFuture<Boolean> deposit(double amount, String currencyId, String logReason, UUID initiator) {
        return CompletableFuture.completedFuture(false);
    }

    @Override
    public @NotNull CompletableFuture<Boolean> withdraw(double amount, String currencyId, String logReason, UUID initiator) {
        return CompletableFuture.completedFuture(false);
    }

    @Override
    public @NotNull CompletableFuture<Boolean> transfer(@NotNull FAccount to, double amount, String currencyId, String logReason, UUID initiator) {
        return CompletableFuture.completedFuture(false);
    }

    @Override
    public double getBalance(String currencyId) {
        return 0;
    }

    @Override
    public void ensureAccount(String currencyId) {
    }

    @Override
    public void setBalance(double amount, String currencyId) {

    }


    @Override
    public String getFormatted(double amount) {
        return String.valueOf(amount);
    }
}

package de.erethon.factions.economy;


import org.jetbrains.annotations.NotNull;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * @author Fyreum
 */
public interface FAccount {

    /**
     * @param amount the amount of money to check for
     */
    boolean canAfford(double amount);

    boolean canAfford(double amount, String currencyId);

    /** @return false if there was nothing to move. Fails if the economy refuses */
    @NotNull CompletableFuture<Boolean> deposit(double amount, String currencyId, String logReason, UUID initiator);

    /**
     * The money can not be spent again from now on, but it is only gone once this is done. Use {@link Payments} for what depends on it.
     *
     * @return false if there was nothing to move. Fails if the account does not have enough or the economy refuses
     */
    @NotNull CompletableFuture<Boolean> withdraw(double amount, String currencyId, String logReason, UUID initiator);

    /** Like {@link #withdraw}, but the money arrives in the other account in the same step. */
    @NotNull CompletableFuture<Boolean> transfer(@NotNull FAccount to, double amount, String currencyId, String logReason, UUID initiator);

    double getBalance(String currencyId);

    void ensureAccount(String currencyId);

    /**
     * @param amount the amount of money to set
     */
    void setBalance(double amount, String currencyId);

    String getFormatted(double amount);
}

package de.erethon.factions.economy;


import java.util.UUID;

/**
 * @author Fyreum
 */
public interface FAccount {

    /**
     * @param amount the amount of money to check for
     */
    boolean canAfford(double amount);

    boolean canAfford(double amount, String currencyId);

    /** @return false if there was nothing to move */
    boolean deposit(double amount, String currencyId, String logReason, UUID initiator);

    /** @return false if there was nothing to move. Fails if the account does not have enough */
    boolean withdraw(double amount, String currencyId, String logReason, UUID initiator);

    double getBalance(String currencyId);

    void ensureAccount(String currencyId);

    /**
     * @param amount the amount of money to set
     */
    void setBalance(double amount, String currencyId);

    String getFormatted(double amount);
}

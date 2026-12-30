package de.erethon.factions.economy;

import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.faction.Faction;
import org.jetbrains.annotations.NotNull;

import java.util.UUID;

/**
 * @author Fyreum
 */
public class FAccountImpl implements FAccount {

    final AccountBook book = Factions.get().getAccountBook();

    protected final UUID accountId;

    /**
     * @param faction the faction to create an account for
     */
    public FAccountImpl(@NotNull Faction faction) {
        this(faction.getUniqueId());
    }

    /**
     * @param alliance the alliance to create an account for
     */
    public FAccountImpl(@NotNull Alliance alliance) {
        this(alliance.getUniqueId());
    }

    /**
     * @param name the name to create an account fo
     */
    public FAccountImpl(UUID accountId) {
        this.accountId = accountId;
    }

    /** What actually moves: accounts only hold whole units, and the economy refuses to move nothing. */
    static long rounded(double amount) {
        return amount < 0 ? -Math.round(-amount) : Math.round(amount);
    }

    @Override
    public boolean canAfford(double amount) {
        return canAfford(amount, FEconomy.TAX_CURRENCY);
    }

    @Override
    public boolean canAfford(double amount, String currencyId) {
        return book.getBalance(accountId, currencyId) >= rounded(amount);
    }

    @Override
    public boolean deposit(double amount, String currencyId, String logReason, UUID initiator) {
        if (rounded(amount) == 0) {
            return false;
        }
        if (amount < 0) {
            return withdraw(-amount, currencyId, logReason, initiator);
        }
        book.deposit(accountId, currencyId, rounded(amount), logReason);
        return true;
    }

    @Override
    public boolean withdraw(double amount, String currencyId, String logReason, UUID initiator) {
        if (rounded(amount) == 0) {
            return false;
        }
        if (amount < 0) {
            return deposit(-amount, currencyId, logReason, initiator);
        }
        book.withdraw(accountId, currencyId, rounded(amount), logReason);
        return true;
    }

    @Override
    public double getBalance(String currencyId) {
        return book.getBalance(accountId, currencyId);
    }

    @Override
    public void ensureAccount(String currencyId) {
        book.prepare(accountId, currencyId);
    }

    @Override
    public void setBalance(double amount, String currencyId) {
        double current = getBalance(currencyId);
        if (current > 0) {
            withdraw(current, currencyId, "Set balance for " + accountId, null);
        }
        if (amount > 0) {
            deposit(amount, currencyId, "Set balance for " + accountId, null);
        }
    }

    @Override
    public String getFormatted(double amount) {
        return Math.round(amount) + " " + FEconomy.TAX_CURRENCY;
    }

}

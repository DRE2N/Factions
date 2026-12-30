package de.erethon.factions.economy;

import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.faction.Faction;
import org.jetbrains.annotations.NotNull;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * @author Fyreum
 */
public class FAccountImpl implements FAccount {

    private final AccountBook book;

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
        this(accountId, Factions.get().getAccountBook());
    }

    FAccountImpl(UUID accountId, AccountBook book) {
        this.accountId = accountId;
        this.book = book;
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
    public @NotNull CompletableFuture<Boolean> deposit(double amount, String currencyId, String logReason, UUID initiator) {
        if (rounded(amount) == 0) {
            return CompletableFuture.completedFuture(false);
        }
        if (amount < 0) {
            return withdraw(-amount, currencyId, logReason, initiator);
        }
        return book.deposit(accountId, currencyId, rounded(amount), logReason);
    }

    @Override
    public @NotNull CompletableFuture<Boolean> withdraw(double amount, String currencyId, String logReason, UUID initiator) {
        if (rounded(amount) == 0) {
            return CompletableFuture.completedFuture(false);
        }
        if (amount < 0) {
            return deposit(-amount, currencyId, logReason, initiator);
        }
        return book.withdraw(accountId, currencyId, rounded(amount), logReason);
    }

    @Override
    public @NotNull CompletableFuture<Boolean> transfer(@NotNull FAccount to, double amount, String currencyId, String logReason, UUID initiator) {
        if (rounded(amount) <= 0 || !(to instanceof FAccountImpl receiver)) {
            return CompletableFuture.completedFuture(false);
        }
        return book.transfer(accountId, receiver.accountId, currencyId, rounded(amount), logReason);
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
        CompletableFuture<Boolean> emptied = current > 0 ? withdraw(current, currencyId, "Set balance for " + accountId, null)
                : CompletableFuture.completedFuture(false);
        if (amount > 0) {
            emptied.thenRun(() -> deposit(amount, currencyId, "Set balance for " + accountId, null));
        }
    }

    @Override
    public String getFormatted(double amount) {
        return Math.round(amount) + " " + FEconomy.TAX_CURRENCY;
    }

}

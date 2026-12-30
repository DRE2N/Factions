package de.erethon.factions.economy;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The money of factions and alliances, so that nobody has to wait for the economy to answer.
 * A booking counts here at once and reaches the economy in the background. Those of one account go there one after the other, in the order they
 * were made. Money that others move, such as deposits of players, makes the account read its balance again.
 * Can be used from any thread. Only the first look at an account that was not {@link #prepare prepared} waits.
 */
public class AccountBook {

    /** The part of the economy this needs. All calls return at once. */
    public interface Bank {

        @NotNull CompletableFuture<Long> balance(@NotNull UUID owner, @NotNull String currency);

        @NotNull CompletableFuture<?> deposit(@NotNull UUID owner, @NotNull String currency, long amount, @NotNull String reason);

        @NotNull CompletableFuture<?> withdraw(@NotNull UUID owner, @NotNull String currency, long amount, @NotNull String reason);
    }

    private record Key(UUID owner, String currency) {
    }

    private static final class Account {

        private final Key key;
        private boolean known;
        /** What the economy has. */
        private long booked;
        /** The sum of the bookings on their way there. */
        private long pending;
        private CompletableFuture<Void> last = CompletableFuture.completedFuture(null);
        private boolean readQueued;
        private @Nullable Throwable readError;
        /** The booking the economy is working on. */
        private long currentAmount;
        private @Nullable String currentReason;

        private Account(Key key) {
            this.key = key;
        }
    }

    private final Bank bank;
    private final Consumer<String> errors;
    private final Map<Key, Account> accounts = new ConcurrentHashMap<>();

    public AccountBook(@NotNull Bank bank, @NotNull Consumer<String> errors) {
        this.bank = bank;
        this.errors = errors;
    }

    /** Reads the balance in the background, so that it is known once it is needed. */
    public void prepare(@NotNull UUID owner, @NotNull String currency) {
        Account account = account(owner, currency);
        synchronized (account) {
            if (!account.known) {
                read(account);
            }
        }
    }

    public long getBalance(@NotNull UUID owner, @NotNull String currency) {
        Account account = known(owner, currency);
        synchronized (account) {
            return account.booked + account.pending;
        }
    }

    public void deposit(@NotNull UUID owner, @NotNull String currency, long amount, @NotNull String reason) {
        book(known(owner, currency), amount, reason);
    }

    /** @throws IllegalStateException if there is not enough */
    public void withdraw(@NotNull UUID owner, @NotNull String currency, long amount, @NotNull String reason) {
        book(known(owner, currency), -amount, reason);
    }

    private void book(Account account, long amount, String reason) {
        synchronized (account) {
            long balance = account.booked + account.pending;
            if (amount < 0 && balance + amount < 0) {
                throw new IllegalStateException("Not enough money for '" + reason + "': " + balance + " of " + -amount);
            }
            account.pending += amount;
            account.last = account.last.thenCompose(done -> send(account, amount, reason));
        }
    }

    private CompletableFuture<Void> send(Account account, long amount, String reason) {
        synchronized (account) {
            account.currentAmount = amount;
            account.currentReason = reason;
        }
        UUID owner = account.key.owner;
        String currency = account.key.currency;
        return call(() -> amount > 0 ? bank.deposit(owner, currency, amount, reason) : bank.withdraw(owner, currency, -amount, reason)).handle((done, error) -> {
            synchronized (account) {
                account.currentReason = null;
                account.pending -= amount;
                if (error == null) {
                    account.booked += amount;
                } else {
                    read(account);
                }
            }
            if (error != null) {
                errors.accept("The economy refused to book " + amount + " " + currency + " for " + owner + " (" + reason + "): " + error);
            }
            return null;
        });
    }

    /** Queued behind the bookings made so far, so the answer includes exactly those. The caller holds the lock of the account. */
    private void read(Account account) {
        if (account.readQueued) {
            return;
        }
        account.readQueued = true;
        account.last = account.last.thenCompose(done -> {
            synchronized (account) {
                account.readQueued = false; // What happens from now on may not be in the answer
            }
            return call(() -> bank.balance(account.key.owner, account.key.currency)).<Void>handle((balance, error) -> {
                synchronized (account) {
                    account.readError = error;
                    if (error == null) {
                        account.booked = (Long) balance;
                        account.known = true;
                    }
                }
                if (error != null) {
                    errors.accept("Could not read the balance of " + account.key.owner + " in " + account.key.currency + ": " + error);
                }
                return null;
            });
        });
    }

    @SuppressWarnings("unchecked")
    private static CompletableFuture<Object> call(Supplier<CompletableFuture<?>> call) {
        try {
            return (CompletableFuture<Object>) call.get();
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    /** Has to be told about every change of a balance in the economy, no matter who made it. */
    public void onChange(@NotNull UUID owner, @NotNull String currency, long amount, @Nullable String reason) {
        Account account = accounts.get(new Key(owner, currency));
        if (account == null) {
            return;
        }
        synchronized (account) {
            if (account.currentReason != null && account.currentAmount == amount && Objects.equals(account.currentReason, reason)) {
                account.currentReason = null; // The booking from here
            } else {
                read(account);
            }
        }
    }

    private Account account(UUID owner, String currency) {
        return accounts.computeIfAbsent(new Key(owner, currency), Account::new);
    }

    private Account known(UUID owner, String currency) {
        Account account = account(owner, currency);
        CompletableFuture<Void> reading;
        synchronized (account) {
            if (account.known) {
                return account;
            }
            read(account);
            reading = account.last;
        }
        reading.join();
        synchronized (account) {
            if (!account.known) {
                throw new CompletionException(account.readError);
            }
        }
        return account;
    }

    /**
     * Waits until the economy has all bookings.
     *
     * @return false if some were still missing after the given time
     */
    public boolean awaitBookings(long millis) {
        long deadline = System.currentTimeMillis() + millis;
        for (Account account : accounts.values()) {
            CompletableFuture<Void> last;
            synchronized (account) {
                last = account.last;
            }
            try {
                last.get(Math.max(1, deadline - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                return false;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            } catch (java.util.concurrent.ExecutionException e) {
                errors.accept("A booking for " + account.key.owner + " failed: " + e.getCause());
            }
        }
        return true;
    }
}

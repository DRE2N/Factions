package de.erethon.factions.economy;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Works off its calls only when told to, like a busy database. */
class SlowBank implements AccountBook.Bank {

    static final String HERONE = "herone";

    final Map<UUID, Long> money = new HashMap<>();
    /** The first half of the owner's id, the amount and the reason. */
    final List<String> bookings = new ArrayList<>();
    private final Deque<Runnable> work = new ArrayDeque<>();
    private AccountBook book;
    boolean slow, broken;

    AccountBook bookFor(Consumer<String> errors) {
        return book = new AccountBook(this, errors);
    }

    private <T> CompletableFuture<T> later(Supplier<T> action) {
        CompletableFuture<T> result = new CompletableFuture<>();
        Runnable run = () -> {
            try {
                result.complete(action.get());
            } catch (RuntimeException e) {
                result.completeExceptionally(e);
            }
        };
        if (slow) {
            work.add(run);
        } else {
            run.run();
        }
        return result;
    }

    void workOff() {
        while (!work.isEmpty()) {
            work.poll().run();
        }
    }

    void change(UUID owner, long amount, String reason) {
        long balance = money.getOrDefault(owner, 0L);
        if (broken || balance + amount < 0) {
            throw new IllegalStateException("Only " + balance);
        }
        money.put(owner, balance + amount);
        bookings.add(owner.getMostSignificantBits() + ":" + amount + ":" + reason);
        book.onChange(owner, HERONE, amount, reason);
    }

    long total() {
        return money.values().stream().mapToLong(Long::longValue).sum();
    }

    @Override
    public @NotNull CompletableFuture<Long> balance(@NotNull UUID owner, @NotNull String currency) {
        return later(() -> {
            bookings.add(owner.getMostSignificantBits() + ":read");
            return money.getOrDefault(owner, 0L);
        });
    }

    @Override
    public @NotNull CompletableFuture<?> deposit(@NotNull UUID owner, @NotNull String currency, long amount, @NotNull String reason) {
        return later(() -> {
            change(owner, amount, reason);
            return null;
        });
    }

    @Override
    public @NotNull CompletableFuture<?> withdraw(@NotNull UUID owner, @NotNull String currency, long amount, @NotNull String reason) {
        return later(() -> {
            change(owner, -amount, reason);
            return null;
        });
    }

    @Override
    public @NotNull CompletableFuture<?> transfer(@NotNull UUID from, @NotNull UUID to, @NotNull String currency, long amount, @NotNull String reason) {
        return later(() -> {
            change(from, -amount, reason);
            change(to, amount, reason);
            return null;
        });
    }
}

package de.erethon.factions.economy;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccountBookTest {

    private static final String HERONE = "herone";
    private static final UUID TOWN = new UUID(1, 1), ALLIANCE = new UUID(2, 2);

    /** Works off its calls only when told to, like a busy database. */
    private static class SlowBank implements AccountBook.Bank {

        private final Map<UUID, Long> money = new HashMap<>();
        private final List<String> bookings = new ArrayList<>();
        private final Deque<Runnable> work = new ArrayDeque<>();
        private AccountBook book;
        private boolean slow, broken;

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
    }

    private final SlowBank bank = new SlowBank();
    private final List<String> errors = new ArrayList<>();
    private final AccountBook book = bank.book = new AccountBook(bank, errors::add);

    AccountBookTest() {
        bank.money.put(TOWN, 100L);
        book.prepare(TOWN, HERONE);
        book.prepare(ALLIANCE, HERONE);
        bank.bookings.clear();
        bank.slow = true;
    }

    @Test
    void bookingsCountAtOnceAndArriveInOrder() {
        book.withdraw(TOWN, HERONE, 30, "upkeep");
        book.deposit(TOWN, HERONE, 5, "tax");
        book.withdraw(TOWN, HERONE, 75, "alliance");
        book.deposit(ALLIANCE, HERONE, 75, "from town");
        assertEquals(0, book.getBalance(TOWN, HERONE));
        assertEquals(75, book.getBalance(ALLIANCE, HERONE));
        assertEquals(100, bank.money.get(TOWN));
        assertFalse(book.awaitBookings(1));

        bank.workOff();
        assertTrue(book.awaitBookings(1));
        assertEquals(List.of("1:-30:upkeep", "1:5:tax", "1:-75:alliance"), bank.bookings.stream().filter(booking -> booking.startsWith("1")).toList());
        assertEquals(0, bank.money.get(TOWN));
        assertEquals(0, book.getBalance(TOWN, HERONE));
        assertEquals(75, book.getBalance(ALLIANCE, HERONE));
        assertTrue(errors.isEmpty());
    }

    @Test
    void nobodySpendsTheSameMoneyTwice() {
        book.withdraw(TOWN, HERONE, 60, "first");
        assertThrows(IllegalStateException.class, () -> book.withdraw(TOWN, HERONE, 60, "second"));
        bank.workOff();
        assertEquals(40, bank.money.get(TOWN));
    }

    @Test
    void moneyFromOthersIsNoticedAlongWithOwnBookings() {
        book.withdraw(TOWN, HERONE, 60, "own");
        bank.change(TOWN, 500, "Deposit by a player");
        book.withdraw(TOWN, HERONE, 10, "own again");
        bank.workOff();
        assertEquals(530, bank.money.get(TOWN));
        assertEquals(530, book.getBalance(TOWN, HERONE));
        book.deposit(TOWN, HERONE, 1, "own");
        bank.workOff();
        assertEquals(531, book.getBalance(TOWN, HERONE));
        // Only the foreign change made it read again.
        assertEquals(1, bank.bookings.stream().filter("1:read"::equals).count());
    }

    @Test
    void refusedBookingsAreTakenBack() {
        bank.broken = true;
        book.withdraw(TOWN, HERONE, 60, "own");
        assertEquals(40, book.getBalance(TOWN, HERONE));
        bank.workOff();
        assertEquals(100, book.getBalance(TOWN, HERONE));
        assertEquals(1, errors.size());
    }

    @Test
    void unknownAccountsAreReadFirst() {
        bank.slow = false;
        UUID other = new UUID(3, 3);
        bank.money.put(other, 7L);
        assertEquals(7, book.getBalance(other, HERONE));
        book.withdraw(other, HERONE, 7, "all");
        assertEquals(0, bank.money.get(other));
    }
}

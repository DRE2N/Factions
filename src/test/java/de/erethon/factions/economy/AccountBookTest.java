package de.erethon.factions.economy;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccountBookTest {

    private static final String HERONE = SlowBank.HERONE;
    private static final UUID TOWN = new UUID(1, 1), ALLIANCE = new UUID(2, 2);

    private final SlowBank bank = new SlowBank();
    private final List<String> errors = new ArrayList<>();
    private final AccountBook book = bank.bookFor(errors::add);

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
        assertTrue(book.withdraw(TOWN, HERONE, 60, "second").isCompletedExceptionally());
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
        CompletableFuture<Boolean> booking = book.withdraw(TOWN, HERONE, 60, "own");
        assertEquals(40, book.getBalance(TOWN, HERONE));
        assertFalse(booking.isDone());
        long[] balance = new long[1];
        booking.whenComplete((done, error) -> balance[0] = book.getBalance(TOWN, HERONE));
        bank.workOff();
        assertTrue(booking.isCompletedExceptionally());
        assertEquals(100, balance[0]); // Whoever hears about it already sees the right balance
        assertEquals(100, book.getBalance(TOWN, HERONE));
        assertEquals(1, errors.size());
    }

    @Test
    void transfersMoveEverythingOrNothing() {
        CompletableFuture<Boolean> first = book.transfer(TOWN, ALLIANCE, HERONE, 60, "taxes");
        CompletableFuture<Boolean> second = book.transfer(TOWN, ALLIANCE, HERONE, 40, "more taxes");
        assertEquals(0, book.getBalance(TOWN, HERONE));
        bank.change(TOWN, -50, "Somebody else");
        bank.workOff();
        assertTrue(first.isCompletedExceptionally());
        assertTrue(second.join());
        assertEquals(10, bank.money.get(TOWN));
        assertEquals(40, bank.money.get(ALLIANCE));
        assertEquals(10, book.getBalance(TOWN, HERONE));
        assertEquals(40, book.getBalance(ALLIANCE, HERONE));
    }

    @Test
    void depositsArriveWithoutAKnownBalance() {
        UUID other = new UUID(3, 3);
        bank.money.put(other, 7L);
        book.deposit(other, HERONE, 5, "taxes");
        bank.workOff();
        bank.slow = false;
        assertEquals(12, bank.money.get(other));
        assertEquals(12, book.getBalance(other, HERONE));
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

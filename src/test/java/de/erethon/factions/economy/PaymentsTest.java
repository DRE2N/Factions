package de.erethon.factions.economy;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static de.erethon.factions.economy.SlowBank.HERONE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentsTest {

    private static final UUID TOWN = new UUID(1, 1);

    private final SlowBank bank = new SlowBank();
    private final AccountBook book = bank.bookFor(error -> {
    });
    private final List<Throwable> errors = new ArrayList<>();
    private final Payments payments = new Payments(errors::add);
    private final FAccount town = new FAccountImpl(TOWN, book);
    private final List<String> events = new ArrayList<>();
    private boolean possible = true;

    PaymentsTest() {
        bank.money.put(TOWN, 100L);
        book.prepare(TOWN, HERONE);
        bank.slow = true;
    }

    private void buy(double price) {
        payments.buy(town, price, HERONE, "region", null, () -> {
            if (possible) events.add("given");
            return possible;
        }, () -> events.add("again"), () -> events.add("refused"));
    }

    @Test
    void nothingIsGivenBeforeTheMoneyIsTaken() {
        buy(60);
        payments.tick();
        assertTrue(events.isEmpty());
        assertTrue(payments.isBusy());

        bank.workOff();
        assertTrue(events.isEmpty()); // Not on the thread of the economy
        payments.tick();
        assertEquals(List.of("given"), events);
        assertEquals(40, bank.money.get(TOWN));
        assertFalse(payments.isBusy());
    }

    @Test
    void aRefusedWithdrawalGivesNothing() {
        buy(60);
        bank.change(TOWN, -90, "Somebody else was faster");
        bank.workOff();
        payments.tick();
        assertEquals(List.of("refused"), events);
        assertEquals(10, bank.money.get(TOWN));
        assertEquals(10, book.getBalance(TOWN, HERONE));
    }

    @Test
    void aFailedWithdrawalGivesNothing() {
        bank.broken = true;
        buy(60);
        bank.workOff();
        bank.broken = false;
        payments.tick();
        assertEquals(List.of("refused"), events);
        assertEquals(100, bank.money.get(TOWN));
        assertEquals(100, book.getBalance(TOWN, HERONE));
    }

    @Test
    void whoeverHasTooLittleIsRefusedRightAway() {
        buy(101);
        assertEquals(List.of("refused"), events);
        bank.workOff();
        assertEquals(100, bank.money.get(TOWN));
    }

    @Test
    void theMoneyGoesBackIfItIsTooLate() {
        possible = false;
        buy(60);
        bank.workOff();
        payments.tick();
        assertEquals(List.of("again"), events);
        assertEquals(100, book.getBalance(TOWN, HERONE));
        bank.workOff();
        assertEquals(100, bank.money.get(TOWN));
    }

    @Test
    void freeThingsAreGivenRightAwayAndNothingGoesBack() {
        buy(0);
        assertEquals(List.of("given"), events);
        possible = false;
        buy(0);
        bank.workOff();
        assertEquals(List.of("given", "again"), events);
        assertEquals(100, bank.money.get(TOWN));
    }

    @Test
    void theShutdownFinishesEverythingThatFollows() {
        CompletableFuture<Void> first = new CompletableFuture<>(), second = new CompletableFuture<>();
        payments.after(first, error -> {
            events.add("first");
            payments.after(second, next -> events.add("second"));
        });
        assertFalse(payments.finish(1));
        first.complete(null);
        Thread.ofVirtual().start(() -> second.complete(null));
        assertTrue(payments.finish(10_000));
        assertEquals(List.of("first", "second"), events);
    }

    @Test
    void aProblemDoesNotBlockTheOthers() {
        CompletableFuture<Void> booking = new CompletableFuture<>();
        payments.after(booking, error -> {
            throw new IllegalStateException("broken region");
        });
        payments.after(booking, error -> events.add("other"));
        booking.complete(null);
        payments.tick();
        assertEquals(List.of("other"), events);
        assertEquals(1, errors.size());
        assertFalse(payments.isBusy());
    }
}

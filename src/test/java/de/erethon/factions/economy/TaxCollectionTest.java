package de.erethon.factions.economy;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static de.erethon.factions.economy.SlowBank.HERONE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaxCollectionTest {

    private static final UUID TOWN = new UUID(1, 1), ALLIANCE = new UUID(2, 2);

    private final SlowBank bank = new SlowBank();
    private final AccountBook book = bank.bookFor(error -> {
    });
    private final Payments payments = new Payments(error -> {
        throw new AssertionError(error);
    });
    private final FAccount town = new FAccountImpl(TOWN, book), alliance = new FAccountImpl(ALLIANCE, book);
    private double debt;
    private boolean paid;

    private void start(long balance, double debt) {
        this.debt = debt;
        bank.money.put(TOWN, balance);
        bank.money.put(ALLIANCE, 0L);
        book.prepare(TOWN, HERONE);
        book.prepare(ALLIANCE, HERONE);
        bank.bookings.clear();
        bank.slow = true;
        new TaxCollection(payments, town, "Town", alliance, "Alliance", new TaxCollection.Town() {
            @Override
            public double getDebt() {
                return TaxCollectionTest.this.debt;
            }

            @Override
            public void debtPaid(double amount) {
                TaxCollectionTest.this.debt -= amount;
            }

            @Override
            public void share(double amount, @NotNull String what) {
                alliance.deposit(amount, HERONE, what, null);
            }

            @Override
            public void paid(double amount) {
                paid = true;
            }

            @Override
            public void owes(double amount, double missing) {
                TaxCollectionTest.this.debt += missing;
            }
        }).collect(50);
    }

    private void finish() {
        while (payments.isBusy()) {
            bank.workOff();
            payments.tick();
        }
        bank.workOff();
    }

    private List<String> bookings() {
        return bank.bookings.stream().filter(booking -> !booking.endsWith("read")).toList();
    }

    @Test
    void theAllianceGetsItOnceTheTownPaid() {
        start(100, 20);
        payments.tick();
        assertTrue(bookings().isEmpty());
        assertEquals(0, book.getBalance(ALLIANCE, HERONE));
        finish();
        assertEquals(List.of("1:-20:Pay off tax debt for Alliance", "2:20:Tax debt", "1:-50:Alliance taxes for Alliance", "2:50:Taxes"), bookings());
        assertEquals(30, bank.money.get(TOWN));
        assertEquals(0, debt);
        assertTrue(paid);
    }

    @Test
    void aFailedWithdrawalMovesNothing() {
        bank.broken = false;
        start(100, 20);
        bank.broken = true;
        bank.workOff();
        payments.tick();
        bank.workOff();
        bank.broken = false; // Works again, too late for this payday
        finish();
        assertTrue(bookings().isEmpty());
        assertEquals(100, bank.money.get(TOWN));
        assertEquals(0, bank.money.get(ALLIANCE));
        assertEquals(20, debt);
        assertFalse(paid);
    }

    @Test
    void aRefusedWithdrawalTakesWhatIsLeft() {
        start(100, 0);
        bank.change(TOWN, -70, "Somebody else was faster");
        finish();
        assertEquals(0, bank.money.get(TOWN));
        assertEquals(30, bank.money.get(ALLIANCE));
        assertEquals(20, debt);
        assertFalse(paid);
    }

    @Test
    void aRefusedWithdrawalOfAnEmptyTownOnlyMakesDebt() {
        start(100, 0);
        bank.change(TOWN, -100, "Somebody else was faster");
        finish();
        assertEquals(0, bank.total());
        assertEquals(50, debt);
    }

    @Test
    void aTownThatCanNotPayItsDebtGivesEverything() {
        start(15, 20);
        finish();
        assertEquals(List.of("1:-15:Pay off tax debt for Alliance", "2:15:Tax debt"), bookings());
        assertEquals(55, debt);
        assertEquals(15, bank.total());
    }

    @Test
    void partOfTheTaxesMovesInOneStep() {
        start(30, 0);
        finish();
        assertEquals(List.of("1:-30:Partial taxes from Town", "2:30:Partial taxes from Town"), bookings());
        assertEquals(20, debt);
    }
}

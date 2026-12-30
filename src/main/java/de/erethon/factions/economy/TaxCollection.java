package de.erethon.factions.economy;

import org.jetbrains.annotations.NotNull;

/**
 * Moves the taxes of one town to its alliance, first what it still owes and then those of today.
 * Each step waits until the economy has confirmed the one before. If it refuses a payment because somebody else was faster, the town pays with
 * what is left. If it does not work at all, nothing moves and nobody owes more.
 */
class TaxCollection {

    /** What the payments mean for the town and its alliance. */
    interface Town {

        double getDebt();

        void debtPaid(double amount);

        /** The town has paid this, so now the alliance and the empire get their shares. */
        void share(double amount, @NotNull String what);

        void paid(double amount);

        /** @param missing what the town could not pay today */
        void owes(double amount, double missing);
    }

    private final Payments payments;
    private final FAccount account;
    private final String name;
    private final FAccount allianceAccount;
    private final String allianceName;
    private final Town town;

    TaxCollection(Payments payments, FAccount account, String name, FAccount allianceAccount, String allianceName, Town town) {
        this.payments = payments;
        this.account = account;
        this.name = name;
        this.allianceAccount = allianceAccount;
        this.allianceName = allianceName;
        this.town = town;
    }

    void collect(double amount) {
        double debt = town.getDebt();
        double balance = account.getBalance(FEconomy.TAX_CURRENCY);
        if (balance <= 0 || debt <= 0) {
            taxes(amount);
            return;
        }
        double paid = account.canAfford(debt) ? debt : balance;
        payments.after(account.withdraw(paid, FEconomy.TAX_CURRENCY, "Pay off tax debt for " + allianceName, null), error -> {
            if (error == null) {
                town.share(paid, "Tax debt");
                town.debtPaid(paid);
            }
            taxes(amount);
        });
    }

    private void taxes(double amount) {
        if (!account.canAfford(amount)) {
            part(amount);
            return;
        }
        payments.after(account.withdraw(amount, FEconomy.TAX_CURRENCY, "Alliance taxes for " + allianceName, null), error -> {
            if (error == null) {
                town.share(amount, "Taxes");
                town.paid(amount);
            } else if (!account.canAfford(amount)) {
                part(amount);
            }
        });
    }

    /** Everything the town has. */
    private void part(double amount) {
        double balance = account.getBalance(FEconomy.TAX_CURRENCY);
        if (balance <= 0) {
            town.owes(amount, amount);
            return;
        }
        payments.after(account.transfer(allianceAccount, balance, FEconomy.TAX_CURRENCY, "Partial taxes from " + name, null), error -> {
            if (error == null) {
                town.owes(amount, amount - balance);
            } else if (account.getBalance(FEconomy.TAX_CURRENCY) < balance) {
                part(amount);
            }
        });
    }
}

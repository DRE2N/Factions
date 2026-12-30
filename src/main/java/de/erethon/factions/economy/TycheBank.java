package de.erethon.factions.economy;

import de.erethon.tyche.EconomyService;
import de.erethon.tyche.events.BalanceChangeEvent;
import de.erethon.tyche.models.OwnerType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.jetbrains.annotations.NotNull;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Connects the {@link AccountBook} with Tyche. */
public class TycheBank implements AccountBook.Bank {

    private final EconomyService economy;

    public TycheBank(@NotNull EconomyService economy) {
        this.economy = economy;
    }

    @Override
    public @NotNull CompletableFuture<Long> balance(@NotNull UUID owner, @NotNull String currency) {
        return economy.getBalance(owner, OwnerType.FACTION, currency);
    }

    @Override
    public @NotNull CompletableFuture<?> deposit(@NotNull UUID owner, @NotNull String currency, long amount, @NotNull String reason) {
        return economy.deposit(owner, OwnerType.FACTION, currency, amount, reason, null);
    }

    @Override
    public @NotNull CompletableFuture<?> withdraw(@NotNull UUID owner, @NotNull String currency, long amount, @NotNull String reason) {
        return economy.withdraw(owner, OwnerType.FACTION, currency, amount, reason, null);
    }

    @Override
    public @NotNull CompletableFuture<?> transfer(@NotNull UUID from, @NotNull UUID to, @NotNull String currency, long amount, @NotNull String reason) {
        return economy.transfer(from, OwnerType.FACTION, to, OwnerType.FACTION, currency, amount, reason, null);
    }

    /** Tyche calls the event after the money was moved, usually on one of its own threads. */
    public record ChangeListener(@NotNull AccountBook book) implements Listener {

        @EventHandler(priority = EventPriority.MONITOR)
        public void onChange(BalanceChangeEvent event) {
            if (event.getType() == OwnerType.FACTION) {
                book.onChange(event.getUUID(), event.getCurrency(), event.getAmount(), event.getReason());
            }
        }
    }
}

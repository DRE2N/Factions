package de.erethon.factions.economy;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Whatever depends on a booking happens here, once the economy has answered. So nobody gets anything for money that was never taken.
 * Everything runs on the main thread, and is also finished when the server stops. Only use this from the main thread.
 */
public class Payments {

    private final Consumer<Throwable> errors;
    private final BlockingQueue<Runnable> answered = new LinkedBlockingQueue<>();
    /** Bookings somebody waits for. */
    private int open;

    public Payments(@NotNull Consumer<Throwable> errors) {
        this.errors = errors;
    }

    /** @param next gets the error, or null if the booking is stored. Runs right away if that is already known */
    public void after(@NotNull CompletableFuture<?> booking, @NotNull Consumer<@Nullable Throwable> next) {
        if (booking.isDone()) {
            next.accept(booking.<Throwable>handle((done, error) -> error).join());
            return;
        }
        open++;
        booking.whenComplete((done, error) -> answered.add(() -> next.accept(error)));
    }

    /**
     * Takes the money and then hands over what it was for. The money goes back if that is not possible anymore.
     *
     * @param give    checks again whether everything is still as it was when the price was made, as that was a moment ago. Changes nothing and
     *                returns false if not
     * @param again   called after the money went back
     * @param refused called if no money was taken
     */
    public void buy(@NotNull FAccount account, double price, @NotNull String currency, @NotNull String reason, @Nullable UUID initiator,
                    @NotNull BooleanSupplier give, @NotNull Runnable again, @NotNull Runnable refused) {
        CompletableFuture<Boolean> payment = account.withdraw(price, currency, reason, initiator);
        after(payment, error -> {
            if (error != null) {
                refused.run();
            } else if (!give.getAsBoolean()) {
                if (payment.join()) {
                    account.deposit(price, currency, "Refund: " + reason, initiator);
                }
                again.run();
            }
        });
    }

    public boolean isBusy() {
        return open > 0;
    }

    /** Goes on with everything that was answered. Call this once per tick. */
    public void tick() {
        Runnable next;
        while ((next = answered.poll()) != null) {
            run(next);
        }
    }

    /**
     * Waits for the open bookings and does what depends on them, including what follows from that.
     *
     * @return false if some were still missing after the given time
     */
    public boolean finish(long millis) {
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
        try {
            while (open > 0) {
                Runnable next = answered.poll(Math.max(0, end - System.nanoTime()), TimeUnit.NANOSECONDS);
                if (next == null) {
                    return false;
                }
                run(next);
            }
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private void run(Runnable next) {
        try {
            next.run();
        } catch (Exception | LinkageError e) {
            errors.accept(e);
        } finally {
            open--;
        }
    }
}

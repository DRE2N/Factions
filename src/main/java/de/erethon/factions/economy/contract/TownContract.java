package de.erethon.factions.economy.contract;

import de.erethon.factions.economy.resource.Resource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * A town asks for goods and pays for them. Its reward lies on an account under the ID of the contract.
 *
 * @param alliance  gets what is left of the reward if the town no longer exists
 * @param amount    units in the storage of the town
 * @param delivered units that have arrived
 * @param reward    herones for the whole amount
 * @param paid      herones that have been paid out
 * @param project   the town project the goods are for, or null if they go into the storage
 */
public record TownContract(@NotNull UUID id, int faction, int alliance, @NotNull UUID author, @NotNull Resource resource, int amount, int delivered,
                           long reward, long paid, long expires, @Nullable UUID project) {

    /** Units that are still missing. */
    public int open() {
        return amount - delivered;
    }

    public long unpaid() {
        return reward - paid;
    }

    /** Herones for the next units. All deliveries together get exactly the reward, however small they are. */
    public long pay(int units) {
        return Math.clamp(reward * (delivered + units) / amount - paid, 0, unpaid());
    }

    /** With this much more delivered and paid, or less for negative numbers. */
    public @NotNull TownContract with(int units, long pay) {
        return new TownContract(id, faction, alliance, author, resource, amount, delivered + units, reward, paid + pay, expires, project);
    }
}

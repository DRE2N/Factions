package de.erethon.factions.economy;

import de.erethon.factions.economy.resource.Resource;
import org.jetbrains.annotations.NotNull;

import java.util.EnumMap;
import java.util.Map;

/** The goods produced in one economy cycle, before what is left of them goes into the storage. */
final class CycleGoods {

    private final Map<Resource, Integer> left = new EnumMap<>(Resource.class);
    private final Map<Resource, Integer> used = new EnumMap<>(Resource.class);

    /** Only whole units count, but 10 stays 10 when the calculation says 9.9999999. */
    void produce(@NotNull Resource resource, double amount) {
        left.merge(resource, (int) Math.max(0, Math.floor(amount + 1e-6)), Integer::sum);
    }

    /** @return how much has to come from the storage because the production was not enough */
    int use(@NotNull Resource resource, int amount) {
        int fresh = Math.min(amount, left(resource));
        left.merge(resource, -fresh, Integer::sum);
        used.merge(resource, fresh, Integer::sum);
        return amount - fresh;
    }

    int left(@NotNull Resource resource) {
        return left.getOrDefault(resource, 0);
    }

    int used(@NotNull Resource resource) {
        return used.getOrDefault(resource, 0);
    }
}

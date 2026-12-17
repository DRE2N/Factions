package de.erethon.factions.war.logistics;

import de.erethon.factions.Factions;
import de.erethon.factions.economy.resource.Resource;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The alliance war chest (Kriegskasse): war goods and repair supplies collected from town donations,
 * PvE rewards and disbanded towns. Faction leaders send it to a front depot by caravan.
 * A {@code null} resource always means repair supplies.
 */
public final class WarChest {

    private final Map<Resource, Integer> goods = new EnumMap<>(Resource.class);
    private int supplies;
    private int destinationRegionId = -1;
    private java.util.function.IntSupplier capacityBonus = () -> 0;

    public void load(@Nullable ConfigurationSection section) {
        goods.clear();
        supplies = 0;
        destinationRegionId = -1;
        if (section == null) {
            return;
        }
        supplies = Math.max(0, section.getInt("supplies", 0));
        destinationRegionId = section.getInt("destination", -1);
        ConfigurationSection stored = section.getConfigurationSection("goods");
        if (stored != null) {
            for (String key : stored.getKeys(false)) {
                Resource resource = Resource.getById(key);
                int amount = stored.getInt(key);
                if (resource != null && amount > 0) {
                    goods.put(resource, amount);
                }
            }
        }
    }

    public @NotNull Map<String, Object> serialize() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("supplies", supplies);
        data.put("destination", destinationRegionId);
        Map<String, Object> stored = new LinkedHashMap<>();
        goods.forEach((resource, amount) -> stored.put(resource.getId(), amount));
        data.put("goods", stored);
        return data;
    }

    public int get(@Nullable Resource resource) {
        return resource == null ? supplies : goods.getOrDefault(resource, 0);
    }

    /** Base capacity from war/logistics.yml plus the alliance's war effort tier bonus. */
    public int getCapacity() {
        return Factions.get().getLogisticsConfig().getWarChestCapacity() + Math.max(0, capacityBonus.getAsInt());
    }

    public void setCapacityBonus(@NotNull java.util.function.IntSupplier capacityBonus) {
        this.capacityBonus = capacityBonus;
    }

    public int getRoom(@Nullable Resource resource) {
        return Math.max(0, getCapacity() - get(resource));
    }

    /**
     * Adds as much as fits.
     *
     * @return the amount that was added
     */
    public int add(@Nullable Resource resource, int amount) {
        int accepted = Math.min(Math.max(0, amount), getRoom(resource));
        if (accepted > 0) {
            set(resource, get(resource) + accepted);
        }
        return accepted;
    }

    /**
     * Removes up to the amount.
     *
     * @return the amount that was removed
     */
    public int remove(@Nullable Resource resource, int amount) {
        int removed = Math.min(Math.max(0, amount), get(resource));
        if (removed > 0) {
            set(resource, get(resource) - removed);
        }
        return removed;
    }

    private void set(@Nullable Resource resource, int amount) {
        if (resource == null) {
            supplies = amount;
        } else if (amount <= 0) {
            goods.remove(resource);
        } else {
            goods.put(resource, amount);
        }
    }

    public @NotNull Map<Resource, Integer> getGoods() {
        return Map.copyOf(goods);
    }

    public boolean isEmpty() {
        return supplies <= 0 && goods.isEmpty();
    }

    public int getDestinationRegionId() {
        return destinationRegionId;
    }

    public void setDestinationRegionId(int destinationRegionId) {
        this.destinationRegionId = destinationRegionId;
    }
}

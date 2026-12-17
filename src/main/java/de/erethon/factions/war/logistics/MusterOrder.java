package de.erethon.factions.war.logistics;

import de.erethon.factions.economy.resource.Resource;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A faction's standing supply order: which front objective to supply and, per good,
 * which share of the town stock leaves with every automatic caravan.
 */
public final class MusterOrder {

    private int destinationRegionId = -1;
    private final Map<Resource, Integer> shares = new EnumMap<>(Resource.class);
    private int suppliesShare = 0;
    private long lastDispatch = 0;

    public void load(@Nullable ConfigurationSection section) {
        shares.clear();
        if (section == null) {
            return;
        }
        destinationRegionId = section.getInt("destination", -1);
        suppliesShare = clampShare(section.getInt("supplies", 0));
        lastDispatch = section.getLong("lastDispatch", 0);
        ConfigurationSection sharesSection = section.getConfigurationSection("shares");
        if (sharesSection != null) {
            for (String key : sharesSection.getKeys(false)) {
                Resource resource = Resource.getById(key);
                int share = clampShare(sharesSection.getInt(key));
                if (resource != null && share > 0) {
                    shares.put(resource, share);
                }
            }
        }
    }

    public @NotNull Map<String, Object> serialize() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("destination", destinationRegionId);
        data.put("supplies", suppliesShare);
        data.put("lastDispatch", lastDispatch);
        Map<String, Object> sharesData = new LinkedHashMap<>();
        shares.forEach((resource, share) -> sharesData.put(resource.getId(), share));
        data.put("shares", sharesData);
        return data;
    }

    private static int clampShare(int share) {
        return Math.max(0, Math.min(100, share));
    }

    public boolean hasCargo() {
        return suppliesShare > 0 || !shares.isEmpty();
    }

    public int getDestinationRegionId() {
        return destinationRegionId;
    }

    public void setDestinationRegionId(int destinationRegionId) {
        this.destinationRegionId = destinationRegionId;
    }

    public int getShare(@NotNull Resource resource) {
        return shares.getOrDefault(resource, 0);
    }

    public void setShare(@NotNull Resource resource, int share) {
        share = clampShare(share);
        if (share == 0) {
            shares.remove(resource);
        } else {
            shares.put(resource, share);
        }
    }

    public @NotNull Map<Resource, Integer> getShares() {
        return Collections.unmodifiableMap(shares);
    }

    public int getSuppliesShare() {
        return suppliesShare;
    }

    public void setSuppliesShare(int suppliesShare) {
        this.suppliesShare = clampShare(suppliesShare);
    }

    public long getLastDispatch() {
        return lastDispatch;
    }

    public void setLastDispatch(long lastDispatch) {
        this.lastDispatch = lastDispatch;
    }
}

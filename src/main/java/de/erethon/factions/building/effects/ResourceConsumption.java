package de.erethon.factions.building.effects;

import de.erethon.factions.Factions;
import de.erethon.factions.building.BuildSite;
import de.erethon.factions.building.BuildingEffect;
import de.erethon.factions.building.BuildingEffectData;
import de.erethon.factions.economy.resource.Resource;
import net.kyori.adventure.text.Component;
import org.jetbrains.annotations.NotNull;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

public class ResourceConsumption extends BuildingEffect implements ResourceChainEffect {

    private final Map<Resource, Integer> consumption = new HashMap<>();
    private final boolean shouldDisableBuilding;
    private final Map<Resource, Integer> used = new EnumMap<>(Resource.class);
    private double share = 1;

    public ResourceConsumption(@NotNull BuildingEffectData data, BuildSite site) {
        super(data, site);
        for (String key : data.getConfigurationSection("consumption").getKeys(false)) {
            Resource resource = Resource.valueOf(key.toUpperCase());
            consumption.put(resource, data.getInt("consumption." + key));
        }
        shouldDisableBuilding = data.getBoolean("disableBuilding", true);
    }

    @Override
    public void onPrePayday() {
        consume();
    }

    private void consume() {
        used.clear();
        double before = share;
        Map<Resource, Integer> needed = getConsumedResources();
        share = share(needed, faction.getStorage()::getResource, shouldDisableBuilding);
        site.limitInputShare(share);
        for (Map.Entry<Resource, Integer> entry : needed.entrySet()) {
            int amount = amount(entry.getValue(), share);
            if (amount > 0 && faction.getStorage().removeResource(entry.getKey(), amount)) {
                used.put(entry.getKey(), amount);
            }
        }
        if (share < 1 || share != before) {
            site.updateHolo();
        }
    }

    /** The part of the needed goods that is there, set by the scarcest one. Nothing if the building needs all of them. */
    static double share(@NotNull Map<Resource, Integer> needed, @NotNull ToIntFunction<Resource> stock, boolean needsAll) {
        double share = 1;
        for (Map.Entry<Resource, Integer> entry : needed.entrySet()) {
            if (entry.getValue() > 0) {
                share = Math.min(share, Math.max(0, stock.applyAsInt(entry.getKey())) / (double) entry.getValue());
            }
        }
        return needsAll && share < 1 ? 0 : share;
    }

    /** Rounds up, but not because of the inaccuracy of the share. */
    static int amount(int needed, double share) {
        return (int) Math.ceil(needed * share - 1e-6);
    }

    @Override
    public @NotNull Map<Resource, Integer> getConsumedResources() {
        return Map.copyOf(ModifyProduction.consumed(site, consumption));
    }

    @Override
    public @NotNull Map<Resource, Integer> getUsedResources() {
        return Map.copyOf(used);
    }

    @Override
    public @NotNull List<Component> getStatusLines() {
        if (share >= 1) {
            return List.of();
        }
        if (share > 0) {
            return List.of(Component.translatable("factions.building.storage.resource_input_partial",
                    Component.text(Math.max(1, (int) (share * 100)))));
        }
        return List.of(Component.translatable("factions.building.storage.resource_input_missing"));
    }

    @Override
    public @NotNull List<Component> getDetailLines() {
        List<Component> lines = new java.util.ArrayList<>();
        lines.add(Component.translatable("factions.building.effect.resource_consumption",
                Component.text(formatResources(getConsumedResources()))));
        lines.addAll(getStatusLines());
        return lines;
    }

    private String formatResources(@NotNull Map<Resource, Integer> resources) {
        return resources.entrySet().stream()
                .map(entry -> entry.getKey().getId() + " -" + entry.getValue())
                .collect(Collectors.joining(", "));
    }
}

package de.erethon.factions.building.effects;

import de.erethon.factions.building.BuildSite;
import de.erethon.factions.building.BuildingEffect;
import de.erethon.factions.building.BuildingEffectData;
import de.erethon.factions.economy.resource.Resource;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;

import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Changes how much the buildings of the town make and use. Shares are added to the amounts of the other building:
 * 0.5 is half more, -0.5 is half less. Less consumption with the same production changes the ratio of a building.
 * The shares of several buildings add up.
 */
public class ModifyProduction extends BuildingEffect {

    /** IDs of the buildings it works for, empty for all. */
    private final Set<String> buildings;
    private final Map<Resource, Double> production;
    private final Map<Resource, Double> consumption;
    private boolean active;

    public ModifyProduction(@NotNull BuildingEffectData data, BuildSite site) {
        super(data, site);
        buildings = buildings(data);
        production = shares(data, "production");
        consumption = shares(data, "consumption");
    }

    @Override
    public void apply() {
        active = true;
    }

    @Override
    public void remove() {
        active = false;
    }

    public static @NotNull Set<String> buildings(@NotNull BuildingEffectData data) {
        return data.getStringList("buildings").stream().map(id -> id.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
    }

    public static @NotNull Map<Resource, Double> shares(@NotNull BuildingEffectData data, @NotNull String path) {
        Map<Resource, Double> shares = new EnumMap<>(Resource.class);
        ConfigurationSection section = data.getConfigurationSection(path);
        if (section != null) {
            for (String key : section.getKeys(false)) {
                Resource resource = Resource.getById(key.toLowerCase(Locale.ROOT));
                if (resource != null) {
                    shares.put(resource, section.getDouble(key));
                }
            }
        }
        return shares;
    }

    private double share(String building, Resource resource, boolean produced) {
        if (!active || !buildings.isEmpty() && !buildings.contains(building.toLowerCase(Locale.ROOT))) {
            return 0;
        }
        return (produced ? production : consumption).getOrDefault(resource, 0.0);
    }

    static double factor(@NotNull Collection<BuildingEffect> effects, @NotNull String building, @NotNull Resource resource, boolean produced) {
        double factor = 1;
        for (BuildingEffect effect : effects) {
            if (effect instanceof ModifyProduction modifier) {
                factor += modifier.share(building, resource, produced);
            }
        }
        return Math.max(0, factor);
    }

    /** What the amounts a building makes are multiplied with. */
    public static double productionFactor(@NotNull BuildSite site, @NotNull Resource resource) {
        return site.getFaction() == null ? 1 : factor(site.getFaction().getBuildingEffects(), site.getBuilding().getId(), resource, true);
    }

    /** What the amounts a building uses are multiplied with. */
    public static double consumptionFactor(@NotNull BuildSite site, @NotNull Resource resource) {
        return site.getFaction() == null ? 1 : factor(site.getFaction().getBuildingEffects(), site.getBuilding().getId(), resource, false);
    }

    public static @NotNull Map<Resource, Integer> produced(@NotNull BuildSite site, @NotNull Map<Resource, Integer> amounts) {
        Map<Resource, Integer> result = new HashMap<>();
        amounts.forEach((resource, amount) -> result.put(resource, scaled(amount, productionFactor(site, resource))));
        return result;
    }

    public static @NotNull Map<Resource, Integer> consumed(@NotNull BuildSite site, @NotNull Map<Resource, Integer> amounts) {
        Map<Resource, Integer> result = new HashMap<>();
        amounts.forEach((resource, amount) -> result.put(resource, scaled(amount, consumptionFactor(site, resource))));
        return result;
    }

    /** Whole goods. A small amount does not disappear just because it is rounded. */
    static int scaled(int amount, double factor) {
        int scaled = (int) Math.round(amount * factor);
        return scaled == 0 && amount > 0 && factor > 0 ? 1 : scaled;
    }
}

package de.erethon.factions.building.effects;

import de.erethon.factions.building.BuildSite;
import de.erethon.factions.building.BuildingEffectData;
import de.erethon.factions.building.attributes.FactionResourceAttribute;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.util.FLogger;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.ToIntFunction;

public class BlockDependentResourceProduction extends ResourceProduction {

    private final Map<Material, Double> productionPerBlock = new HashMap<>();
    private final int maximumCountedBlocks;

    public BlockDependentResourceProduction(@NotNull BuildingEffectData data, BuildSite site) {
        super(data, site);
        for (String key : data.getConfig().getConfigurationSection("blockModifiers").getKeys(false)) {
            Material material = Material.valueOf(key.toUpperCase());
            productionPerBlock.put(material, data.getDouble("blockModifiers." + key, 1.0));
        }
        maximumCountedBlocks = data.getInt("maximumCountedBlocks", 200);
    }

    @Override
    public void onPayday() {
        produce();
    }

    protected void produce() {
        if (!site.hasResourceInputsAvailable()) {
            return;
        }
        Map<Resource, Double> toBeAdded = amounts();
        FLogger.ECONOMY.detail("Producing resources for " + site.getBuilding().getId() + " with " + productionPerBlock.size() + " block modifiers");
        for (Map.Entry<Resource, Double> entry : toBeAdded.entrySet()) {
            FactionResourceAttribute attribute = faction.getOrCreateAttribute(
                    entry.getKey().name(),
                    FactionResourceAttribute.class,
                    () -> new FactionResourceAttribute(entry.getKey(), 0)
            );
            double amount = entry.getValue() * site.getInputShare();
            FLogger.ECONOMY.detail("Adding " + entry.getKey().name() + " to " + attribute + " with amount " + amount + " from " + site.getBuilding().getId());
            attribute.setBaseValue(attribute.getBaseValue() + amount);
        }
    }

    /** What a building with this effect makes per day with the given blocks, before any bonus of the town. */
    public static @NotNull Map<Resource, Double> amounts(@NotNull BuildingEffectData data, @NotNull ToIntFunction<Material> blockCounts) {
        Map<Resource, Integer> production = new HashMap<>();
        ConfigurationSection goods = data.getConfigurationSection("production");
        if (goods != null) {
            for (String key : goods.getKeys(false)) {
                Resource resource = Resource.getById(key.toLowerCase(Locale.ROOT));
                if (resource != null) {
                    production.put(resource, goods.getInt(key));
                }
            }
        }
        Map<Material, Double> perBlock = new HashMap<>();
        ConfigurationSection blocks = data.getConfigurationSection("blockModifiers");
        if (blocks != null) {
            for (String key : blocks.getKeys(false)) {
                Material material = Material.matchMaterial(key);
                if (material != null) {
                    perBlock.put(material, blocks.getDouble(key, 1.0));
                }
            }
        }
        return amounts(production, perBlock, data.getInt("maximumCountedBlocks", 200), blockCounts);
    }

    private Map<Resource, Double> amounts() {
        Map<Resource, Double> amounts = amounts(production, productionPerBlock, maximumCountedBlocks, site::getBlockCount);
        amounts.replaceAll((resource, amount) -> amount * ModifyProduction.productionFactor(site, resource));
        return amounts;
    }

    private static Map<Resource, Double> amounts(Map<Resource, Integer> production, Map<Material, Double> perBlock, int maximum,
                                                 ToIntFunction<Material> blockCounts) {
        Map<Resource, Double> amounts = new HashMap<>();
        perBlock.forEach((material, modifier) -> {
            int blockCount = Math.min(blockCounts.applyAsInt(material), maximum);
            production.forEach((resource, amount) -> amounts.merge(resource, blockCount * modifier * amount, Double::sum));
        });
        return amounts;
    }

    @Override
    public @NotNull List<Component> getStatusLines() {
        return List.of(Component.translatable("factions.building.hologram.efficiency",
                Component.text(getEfficiencyPercent())));
    }

    @Override
    public @NotNull List<Component> getDetailLines() {
        Map<Resource, Long> amounts = new HashMap<>();
        amounts().forEach((resource, amount) -> amounts.put(resource, Math.round(amount)));
        return List.of(
                Component.translatable("factions.building.effect.block_efficiency", Component.text(getEfficiencyPercent())),
                Component.translatable("factions.building.effect.resource_production", Component.text(formatResources(amounts)))
        );
    }

    private int getEfficiencyPercent() {
        if (maximumCountedBlocks <= 0) {
            return 100;
        }
        return Math.min(100, (int) Math.round((getCountedBlocks() * 100.0) / maximumCountedBlocks));
    }

    private int getCountedBlocks() {
        int blockCount = 0;
        for (Material material : productionPerBlock.keySet()) {
            blockCount += site.getBlockCount(material);
            if (blockCount >= maximumCountedBlocks) {
                return maximumCountedBlocks;
            }
        }
        return blockCount;
    }

}

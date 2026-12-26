package de.erethon.factions.buildpalette;

import de.erethon.factions.economy.resource.Resource;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A family of building blocks that a town hands out from its storage at the builder's depot.
 * One stack of any block in the palette costs {@code unitsPerStack} of the palette resource.
 *
 * @param id               file name without extension
 * @param displayName      shown in the depot
 * @param icon             icon in the depot overview
 * @param resource         faction storage resource the blocks are paid from
 * @param unitsPerStack    resource units removed per stack of blocks
 * @param stackSize        blocks handed out per withdrawal (1-64)
 * @param dailyFreeStacks  stacks each member may take per day without paying herones
 * @param heronesPerStack  herones a member pays into the town treasury per stack after the free stacks
 * @param requiredBuilding building ID the town needs before the palette is open, or null
 * @param blocks           blocks members can choose from
 * @param prices           prices of blocks that do not cost the same as the rest
 */
public record BuildPalette(@NotNull String id, @NotNull String displayName, @NotNull Material icon,
                           @NotNull Resource resource, int unitsPerStack, int stackSize, int dailyFreeStacks,
                           long heronesPerStack, @Nullable String requiredBuilding, @NotNull List<Material> blocks,
                           @NotNull Map<Material, Price> prices) {

    /** The cost of one stack, in units of the resource and in herones after the free stacks. */
    public record Price(int units, long herones) {
    }

    public @NotNull Price price(@NotNull Material block) {
        return prices.getOrDefault(block, new Price(unitsPerStack, heronesPerStack));
    }

    public static @NotNull BuildPalette load(@NotNull String id, @NotNull ConfigurationSection config) {
        List<String> errors = validate(config);
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException(String.join("; ", errors));
        }
        Resource resource = Resource.getById(config.getString("resource", ""));
        List<Material> blocks = new ArrayList<>();
        for (String raw : config.getStringList("blocks")) {
            blocks.add(Material.matchMaterial(raw));
        }
        int units = config.getInt("unitsPerStack", 1);
        long herones = config.getLong("heronesPerStack", 0);
        Map<Material, Price> prices = new HashMap<>();
        ConfigurationSection priceConfig = config.getConfigurationSection("blockPrices");
        if (priceConfig != null) {
            for (String raw : priceConfig.getKeys(false)) {
                prices.put(Material.matchMaterial(raw), new Price(priceConfig.getInt(raw + ".unitsPerStack", units),
                        priceConfig.getLong(raw + ".heronesPerStack", herones)));
            }
        }
        String required = config.getString("requiredBuilding", "");
        Material icon = config.contains("icon") ? Material.matchMaterial(config.getString("icon", "")) : blocks.getFirst();
        return new BuildPalette(id,
                config.getString("displayName", id),
                icon,
                resource,
                units,
                config.getInt("stackSize", 64),
                config.getInt("dailyFreeStacks", 0),
                herones,
                required == null || required.isBlank() ? null : required,
                List.copyOf(blocks),
                Map.copyOf(prices));
    }

    /**
     * Checks a palette definition without loading it. Hermes calls this before publishing.
     *
     * @return readable problems, empty when the definition is valid
     */
    public static @NotNull List<String> validate(@NotNull ConfigurationSection config) {
        List<String> errors = new ArrayList<>();
        String resourceId = config.getString("resource", "");
        if (resourceId == null || resourceId.isBlank()) {
            errors.add("resource is required");
        } else if (Resource.getById(resourceId) == null) {
            errors.add("unknown resource '" + resourceId + "'");
        }
        List<String> blocks = config.getStringList("blocks");
        if (blocks.isEmpty()) {
            errors.add("blocks must list at least one block");
        }
        if (blocks.size() > 45) {
            errors.add("blocks can list at most 45 blocks");
        }
        for (String raw : blocks) {
            Material material = Material.matchMaterial(raw);
            if (material == null) {
                errors.add("unknown block '" + raw + "'");
            } else if (!material.isBlock() || !material.isItem()) {
                errors.add("'" + raw + "' is not a placeable block");
            }
        }
        if (config.contains("icon") && Material.matchMaterial(config.getString("icon", "")) == null) {
            errors.add("unknown icon '" + config.getString("icon") + "'");
        }
        checkRange(config, "unitsPerStack", 1, 1, 10000, errors);
        checkRange(config, "stackSize", 64, 1, 64, errors);
        checkRange(config, "dailyFreeStacks", 0, 0, 10000, errors);
        checkRange(config, "heronesPerStack", 0, 0, 1_000_000, errors);
        validatePrices(config, blocks, errors);
        return errors;
    }

    static void validatePrices(ConfigurationSection config, List<String> blocks, List<String> errors) {
        if (!config.contains("blockPrices")) {
            return;
        }
        ConfigurationSection prices = config.getConfigurationSection("blockPrices");
        if (prices == null) {
            errors.add("blockPrices must list blocks with their prices");
            return;
        }
        List<Material> known = blocks.stream().map(Material::matchMaterial).toList();
        for (String raw : prices.getKeys(false)) {
            Material material = Material.matchMaterial(raw);
            if (material == null || !known.contains(material)) {
                errors.add("blockPrices has '" + raw + "', which is not a block of this palette");
                continue;
            }
            ConfigurationSection price = prices.getConfigurationSection(raw);
            if (price == null) {
                errors.add("the price of '" + raw + "' needs unitsPerStack or heronesPerStack");
                continue;
            }
            List<String> priceErrors = new ArrayList<>();
            checkRange(price, "unitsPerStack", 1, 1, 10000, priceErrors);
            checkRange(price, "heronesPerStack", 0, 0, 1_000_000, priceErrors);
            priceErrors.forEach(error -> errors.add(raw + ": " + error));
        }
    }

    private static void checkRange(ConfigurationSection config, String key, long def, long min, long max, List<String> errors) {
        if (config.contains(key) && !config.isInt(key) && !config.isLong(key)) {
            errors.add(key + " must be a whole number");
            return;
        }
        long value = config.getLong(key, def);
        if (value < min || value > max) {
            errors.add(String.format(Locale.ROOT, "%s must be between %d and %d", key, min, max));
        }
    }
}

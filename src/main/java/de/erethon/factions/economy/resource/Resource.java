package de.erethon.factions.economy.resource;

import net.kyori.adventure.text.Component;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * @author Malfrador
 */
public enum Resource {

    // Food - base resources
    GRAIN,
    FRUIT,
    VEGETABLES,
    FISH,
    COWS,
    PIGS,
    SHEEP,
    CHICKENS,
    // Food - processed
    BREAD,
    MEAT,
    CHEESE,
    BEER,
    WINE,
    // Goods - base resources
    IRON,
    COPPER,
    WAX,
    BARRELS,
    GOLD,
    COAL,
    STONE,
    WOOD,
    // Goods - processed
    TOOLS,
    CLOTH,
    LEATHER,
    // Luxury Goods - base resources
    SILK,
    SPICES,
    SALT,
    // Luxury Goods - processed
    JEWELRY,
    FURNITURE,
    // Building Materials
    SAND,
    QUARTZ,
    CALCITE,
    GRAVEL,
    CLAY,
    BRICKS,
    GLASS,
    // Culture, Religion, Science
    BOOKS,
    PAPER,
    INK,
    CANDLES,
    MITHRIL,
    // Military resources
    HORSES,
    SIEGE_EQUIPMENT,
    WEAPONS,
    ARMOR;

    /**
     * No longer part of the economy: nothing produces or consumes these. They stay in the enum
     * because saved storages and older configs still name them, but menus and editors leave them out.
     */
    private static final Set<Resource> RETIRED = Set.of(COWS, PIGS, SHEEP, CHICKENS, GOLD, TOOLS, CLOTH, SILK, SPICES,
            JEWELRY, FURNITURE, BOOKS, PAPER, INK);
    private static final List<Resource> ACTIVE = Arrays.stream(values()).filter(resource -> !resource.isRetired()).toList();

    private static volatile Set<Resource> hidden = Set.of();

    /** All resources that players and content authors should see, in display order. */
    public static @NotNull List<Resource> active() {
        return ACTIVE;
    }

    public boolean isRetired() {
        return RETIRED.contains(this);
    }

    /** Whether players do not see it: it is retired, or the server hides it in war/economy.yml as it is not finished. */
    public boolean isHidden() {
        return isRetired() || hidden.contains(this);
    }

    /** Takes over the hidden goods from war/economy.yml. */
    public static void hide(@NotNull Set<Resource> resources) {
        hidden = Set.copyOf(resources);
    }

    /** The active ones that players see. */
    public static @NotNull List<Resource> visible() {
        return ACTIVE.stream().filter(resource -> !resource.isHidden()).toList();
    }

    public static @Nullable Resource getById(@NotNull String id) {
        try {
            return valueOf((id.equalsIgnoreCase("fruits") ? "FRUIT" : id).toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public @NotNull String getId() {
        return name().toLowerCase();
    }

    public Component displayName() {
        return Component.translatable("factions.economy.resource." + getId());
    }

}

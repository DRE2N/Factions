package de.erethon.factions.buildpalette;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.CookingRecipe;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.StonecuttingRecipe;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * What blocks from the builder's depot are worth in town goods, also after crafting, smelting or cutting them.
 * Whoever hands items in must never get more units for them than the depot takes for the same items.
 */
public final class BlockConversion {

    /** Longer chains of recipes do not make anything cheaper that players could use. */
    private static final int ROUNDS = 16;

    /** Something that turns one of each ingredient into a result. */
    public record Step(@NotNull List<? extends Collection<Material>> ingredients, @NotNull Material result, int amount) {
    }

    private BlockConversion() {
    }

    /** The fewest units each item can be had for, out of the prices of the palettes. */
    public static @NotNull Map<Material, Double> cheapest(@NotNull Collection<BuildPalette> palettes, @NotNull Collection<Step> steps) {
        Map<Material, Double> units = new EnumMap<>(Material.class);
        for (BuildPalette palette : palettes) {
            for (Material block : palette.blocks()) {
                units.merge(block, (double) palette.price(block).units() / palette.stackSize(), Math::min);
            }
        }
        boolean changed = true;
        for (int round = 0; round < ROUNDS && changed; round++) {
            changed = false;
            for (Step step : steps) {
                double cost = 0;
                for (Collection<Material> choices : step.ingredients()) {
                    cost += choices.stream().mapToDouble(choice -> units.getOrDefault(choice, Double.POSITIVE_INFINITY)).min().orElse(Double.POSITIVE_INFINITY);
                }
                cost /= step.amount();
                if (cost < units.getOrDefault(step.result(), Double.POSITIVE_INFINITY) - 1e-9) {
                    units.put(step.result(), cost);
                    changed = true;
                }
            }
        }
        return units;
    }

    /** How many of an item one unit has to cost at least, 1 if the depot has nothing to do with it. */
    public static int leastItemsPerUnit(@NotNull Material item, @NotNull Map<Material, Double> cheapest) {
        Double units = cheapest.get(item);
        return units == null || units <= 0 ? 1 : (int) Math.max(1, Math.ceil(1 / units - 1e-9));
    }

    /** Everything players can turn blocks into on this server. */
    public static @NotNull List<Step> serverSteps() {
        List<Step> steps = new ArrayList<>();
        // Stone breaks into cobblestone.
        steps.add(new Step(List.of(List.of(Material.STONE)), Material.COBBLESTONE, 1));
        for (Iterator<Recipe> recipes = Bukkit.recipeIterator(); recipes.hasNext(); ) {
            Recipe recipe = recipes.next();
            List<RecipeChoice> choices = switch (recipe) {
                case ShapedRecipe shaped -> {
                    List<RecipeChoice> used = new ArrayList<>();
                    for (String row : shaped.getShape()) {
                        for (char slot : row.toCharArray()) used.add(shaped.getChoiceMap().get(slot));
                    }
                    yield used;
                }
                case ShapelessRecipe shapeless -> shapeless.getChoiceList();
                case CookingRecipe<?> cooking -> List.of(cooking.getInputChoice());
                case StonecuttingRecipe cutting -> List.of(cutting.getInputChoice());
                default -> List.of();
            };
            List<List<Material>> ingredients = choices.stream().filter(java.util.Objects::nonNull).map(BlockConversion::materials).toList();
            if (!ingredients.isEmpty()) steps.add(new Step(ingredients, recipe.getResult().getType(), Math.max(1, recipe.getResult().getAmount())));
        }
        return steps;
    }

    /** Items that need more than their material, such as those of other plugins, do not come from the depot. */
    private static List<Material> materials(RecipeChoice choice) {
        return choice instanceof RecipeChoice.MaterialChoice materials ? materials.getChoices() : List.of();
    }
}

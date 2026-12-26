package de.erethon.factions.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.items.HRarity;
import de.erethon.hephaestus.jobs.crafting.JobRecipe;
import de.erethon.hephaestus.jobs.crafting.RecipeIngredient;
import de.erethon.hephaestus.jobs.crafting.RecipeResult;
import io.papermc.paper.adventure.PaperAdventure;
import net.kyori.adventure.text.Component;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;

/** Items and recipes the way the website shows them. Only use it while Hephaestus is there. */
final class WebItems {

    private final Hephaestus hephaestus = Hephaestus.INSTANCE;
    private final Locale locale;
    private final WebIcons icons;

    WebItems(@NotNull Locale locale, @NotNull WebIcons icons) {
        this.locale = locale;
        this.icons = icons;
    }

    /** An item that exists, with the tooltip it has in the game. */
    @NotNull JsonObject item(@NotNull ItemStack stack) {
        HItemStack item = HItemStack.getFromStack(stack);
        JsonObject json = item(item.getItem() == null ? "minecraft:air" : item.getItem().getKey().toString(), stack.getCount(), item.getItemLevel(), item.getRarity());
        json.addProperty("name", WebTexts.plain(PaperAdventure.asAdventure(stack.getHoverName()), locale));
        // A renamed item keeps the name its owner gave it.
        json.addProperty("translate", stack.has(DataComponents.CUSTOM_NAME) ? null : translate(item.getItem()));
        Identifier model = stack.get(DataComponents.ITEM_MODEL);
        if (model != null && icons.has(model.toString())) {
            json.addProperty("icon", model.toString());
        }
        JsonArray lore = new JsonArray();
        for (net.minecraft.network.chat.Component line : stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines()) {
            lore.add(WebTexts.line(PaperAdventure.asAdventure(line), locale));
        }
        json.add("lore", lore);
        return json;
    }

    /** An item as its definition describes it. */
    @NotNull JsonObject item(@NotNull String id, int amount, int level, HRarity rarity) {
        Identifier key = Identifier.tryParse(id);
        HItem item = key == null ? null : hephaestus.getLibrary().get(key);
        JsonObject json = new JsonObject();
        json.addProperty("id", id);
        json.addProperty("name", name(id, item));
        json.addProperty("translate", translate(item));
        json.addProperty("icon", icon(id, item));
        json.addProperty("amount", amount);
        if (item == null || !item.isVanilla()) {
            json.addProperty("category", text(id, "category"));
            json.addProperty("flavour", text(id, "flavour"));
            if (level > 0) json.addProperty("level", level);
            if (rarity != null) {
                json.addProperty("rarity", rarity.name().toLowerCase(Locale.ROOT));
                json.addProperty("rarityName", WebTexts.plain(Component.translatable(rarity.getTranslationKey()), locale));
                json.addProperty("color", rarity.getColor().asHexString());
            }
        }
        return json;
    }

    /** The server only knows the English names of Minecraft, so whoever shows the item has to look this one up. */
    private String translate(HItem item) {
        return item != null && item.isVanilla() && text(item.getKey().toString(), "name") == null ? item.getBaseItem().getDescriptionId() : null;
    }

    private String name(String id, HItem item) {
        String name = text(id, "name");
        if (name != null) return name;
        return item == null ? id : WebTexts.plain(Component.translatable(item.getBaseItem().getDescriptionId()), locale);
    }

    private String text(String id, String part) {
        String key = "hephaestus.item." + id.replace(':', '.') + "." + part;
        return hephaestus.getTranslationManager().getTranslationRegistry().contains(key)
                ? WebTexts.plain(Component.translatable(key), locale) : null;
    }

    /** What the item looks like, or the item of Minecraft it is made from if it has no flat picture. */
    private String icon(String id, HItem item) {
        if (item == null) return id;
        String model = String.valueOf(item.getEffectiveItemModel());
        return item.isVanilla() || icons.has(model) ? model : item.getBaseItemKey().toString();
    }

    @NotNull JsonObject recipe(@NotNull JobRecipe recipe, int crafted) {
        RecipeResult result = recipe.getDisplayResult();
        JsonObject json = new JsonObject();
        json.addProperty("id", recipe.getId());
        json.addProperty("level", recipe.getRequiredLevel());
        json.addProperty("crafted", crafted);
        if (result != null) {
            json.add("result", item(result.getItemId(), result.getAmount(), result.getItemLevel(), result.getRarity()));
        }
        JsonArray ingredients = new JsonArray();
        for (RecipeIngredient ingredient : recipe.getIngredients()) {
            JsonArray options = new JsonArray();
            if (ingredient.isChoice()) {
                ingredient.getChoice().getOptions().forEach(option -> options.add(item(option.getItemId(), ingredient.getAmount(), 0, null)));
            } else {
                options.add(item(ingredient.getItemId(), ingredient.getAmount(), 0, null));
            }
            ingredients.add(options);
        }
        json.add("ingredients", ingredients);
        return json;
    }

    /** Whether the item is something a character fights with. */
    static boolean isWeapon(@NotNull ItemStack stack) {
        HItem item = HItemStack.getFromStack(stack).getItem();
        return item != null && item.getTags() != null && item.getTags().stream().anyMatch(tag -> tag.contains("weapon"));
    }
}

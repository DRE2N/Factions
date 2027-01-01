package de.erethon.factions.economy;

import de.erethon.factions.economy.EconomyRules.Delivery;
import de.erethon.hephaestus.items.HItemUtil;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** The items a town takes for its goods, vanilla or from Hephaestus. */
public final class DeliveryItems {

    private DeliveryItems() {
    }

    public static boolean matches(@Nullable ItemStack stack, @NotNull Delivery delivery) {
        if (stack == null || stack.isEmpty()) return false;
        if (!hasOwnItems()) return stack.getType() == delivery.vanilla();
        return delivery.accepted().stream().anyMatch(id -> Access.matches(id, stack));
    }

    public static int count(@NotNull Player player, @NotNull Delivery delivery) {
        int count = 0;
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (matches(stack, delivery)) count += stack.getAmount();
        }
        return count;
    }

    public static void take(@NotNull Player player, @NotNull Delivery delivery, int amount) {
        ItemStack[] contents = player.getInventory().getStorageContents();
        for (int slot = 0; slot < contents.length && amount > 0; slot++) {
            ItemStack stack = contents[slot];
            if (!matches(stack, delivery)) continue;
            int taken = Math.min(amount, stack.getAmount());
            stack.setAmount(stack.getAmount() - taken);
            amount -= taken;
        }
        player.getInventory().setStorageContents(contents);
    }

    /** Gives the configured item, and drops what does not fit. */
    public static void give(@NotNull Player player, @NotNull Delivery delivery, int amount) {
        for (int left = amount; left > 0; ) {
            ItemStack stack = create(delivery.id(), 1);
            if (stack == null) return;
            stack.setAmount(Math.min(left, stack.getMaxStackSize()));
            left -= stack.getAmount();
            player.getInventory().addItem(stack).values().forEach(rest -> player.getWorld().dropItemNaturally(player.getLocation(), rest));
        }
    }

    /** @return null if there is no such item */
    public static @Nullable ItemStack create(@NotNull String id, int amount) {
        if (hasOwnItems()) return Access.create(id, amount);
        Material material = Delivery.vanilla(id);
        return material == null ? null : new ItemStack(material, amount);
    }

    static boolean hasOwnItems() {
        return Bukkit.getPluginManager().isPluginEnabled("Hephaestus");
    }

    private static final class Access {
        static boolean matches(String id, ItemStack stack) {
            return HItemUtil.matchesItemId(id, stack);
        }

        static ItemStack create(String id, int amount) {
            return HItemUtil.createItemStack(id, amount);
        }
    }
}

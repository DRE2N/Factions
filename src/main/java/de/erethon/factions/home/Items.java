package de.erethon.factions.home;

import de.erethon.hephaestus.items.HItemUtil;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

/** Counts and takes items by their Hephaestus or Minecraft ID. */
public final class Items {

    private Items() {
    }

    public static int count(@NotNull Player player, @NotNull String id) {
        int count = 0;
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (matches(stack, id)) count += stack.getAmount();
        }
        return count;
    }

    public static void take(@NotNull Player player, @NotNull String id, int amount) {
        ItemStack[] contents = player.getInventory().getStorageContents();
        for (int slot = 0; slot < contents.length && amount > 0; slot++) {
            ItemStack stack = contents[slot];
            if (!matches(stack, id)) continue;
            int taken = Math.min(amount, stack.getAmount());
            stack.setAmount(stack.getAmount() - taken);
            amount -= taken;
        }
        player.getInventory().setStorageContents(contents);
    }

    private static boolean matches(ItemStack stack, String id) {
        if (stack == null || stack.isEmpty()) return false;
        String own = Bukkit.getPluginManager().isPluginEnabled("Hephaestus") ? Access.id(stack) : null;
        return id.equals(own == null ? stack.getType().getKey().toString() : own);
    }

    private static final class Access {
        static String id(ItemStack stack) {
            Object id = HItemUtil.getItemId(stack);
            return id == null ? null : id.toString();
        }
    }
}

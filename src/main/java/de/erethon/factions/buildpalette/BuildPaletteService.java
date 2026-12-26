package de.erethon.factions.buildpalette;

import de.erethon.factions.Factions;
import de.erethon.factions.economy.FEconomy;
import de.erethon.factions.economy.FStorage;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.util.FLogger;
import de.erethon.tyche.EconomyService;
import de.erethon.tyche.models.OwnerType;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Hands out palette blocks from a town's storage. Each member gets a number of free stacks per day;
 * after that the member pays herones into the town treasury for every stack.
 */
public final class BuildPaletteService {

    private static final Set<UUID> PENDING = new HashSet<>();

    private BuildPaletteService() {
    }

    public enum Status {
        OPEN, MISSING_BUILDING, MISSING_NODE, NO_STOCK
    }

    public static @NotNull Status status(@NotNull Faction faction, @NotNull BuildPalette palette, @NotNull BuildPalette.Price cost) {
        if (palette.requiredBuilding() != null && !faction.hasBuilding(palette.requiredBuilding())) {
            return Status.MISSING_BUILDING;
        }
        de.erethon.factions.Factions plugin = de.erethon.factions.Factions.get();
        if (plugin != null && plugin.getWarCampaign() != null && !plugin.getWarCampaign().isPaletteOpen(faction, palette.id())) {
            return Status.MISSING_NODE;
        }
        if (!faction.getStorage().canAfford(palette.resource(), cost.units())) {
            return Status.NO_STOCK;
        }
        return Status.OPEN;
    }

    /**
     * Withdraws one stack. Calls {@code done} on the main thread once the withdrawal finished or failed.
     */
    public static void withdraw(@NotNull Player player, @NotNull Faction faction, @NotNull BuildPalette palette,
                                @NotNull Material block, @NotNull Runnable done) {
        UUID uuid = player.getUniqueId();
        if (!palette.blocks().contains(block) || !faction.isMember(uuid) || PENDING.contains(uuid)) {
            return;
        }
        BuildPalette.Price cost = palette.price(block);
        Status status = status(faction, palette, cost);
        if (status == Status.MISSING_BUILDING) {
            player.sendMessage(Component.translatable("factions.depot.missingBuilding",
                    Component.translatable("factions.building.buildings." + palette.requiredBuilding() + ".name")));
            return;
        }
        if (status == Status.MISSING_NODE) {
            player.sendMessage(Component.translatable("factions.depot.missingNode", nodeNames(palette)));
            return;
        }
        if (status == Status.NO_STOCK) {
            player.sendMessage(Component.translatable("factions.depot.noStock", palette.resource().displayName()));
            return;
        }
        BuildPaletteManager manager = BuildPaletteManager.get();
        if (manager.getFreeStacksLeft(uuid, palette) > 0) {
            faction.getStorage().removeResource(palette.resource(), cost.units());
            manager.recordFreeStack(uuid, palette);
            give(player, block, palette.stackSize());
            de.erethon.factions.Factions.get().getWarCampaign().award(de.erethon.factions.Factions.get().getFPlayerCache().getByPlayer(player), de.erethon.factions.war.campaign.TrackEvent.PALETTE_STACK);
            done.run();
            return;
        }
        Factions plugin = Factions.get();
        long price = cost.herones();
        if (price <= 0 || !plugin.hasEconomyProvider()) {
            player.sendMessage(Component.translatable("factions.depot.noFreeStacks"));
            return;
        }
        EconomyService economy = plugin.getEconomyService();
        String reason = "Builder's depot: " + palette.id() + " for " + faction.getName();
        PENDING.add(uuid);
        economy.transfer(uuid, OwnerType.PLAYER, faction.getUniqueId(), OwnerType.FACTION, FEconomy.TAX_CURRENCY, price, reason, uuid)
                .whenComplete((transaction, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
                    PENDING.remove(uuid);
                    if (error != null) {
                        player.sendMessage(Component.translatable("factions.depot.cannotPay", Component.text(price)));
                        done.run();
                        return;
                    }
                    FStorage storage = faction.getStorage();
                    if (!storage.canAfford(palette.resource(), cost.units())) {
                        refund(economy, faction, uuid, price, reason);
                        player.sendMessage(Component.translatable("factions.depot.noStock", palette.resource().displayName()));
                        done.run();
                        return;
                    }
                    storage.removeResource(palette.resource(), cost.units());
                    give(player, block, palette.stackSize());
                    de.erethon.factions.Factions.get().getWarCampaign().award(de.erethon.factions.Factions.get().getFPlayerCache().getByPlayer(player), de.erethon.factions.war.campaign.TrackEvent.PALETTE_STACK);
                    player.sendMessage(Component.translatable("factions.depot.paid", Component.text(price)));
                    done.run();
                }));
    }

    /** @return the node types whose capture opens the palette, joined for display */
    public static @NotNull Component nodeNames(@NotNull BuildPalette palette) {
        return Component.text(String.join(", ", de.erethon.factions.Factions.get().getWarCampaign().getPaletteNodes(palette.id())));
    }

    private static void refund(EconomyService economy, Faction faction, UUID player, long price, String reason) {
        economy.transfer(faction.getUniqueId(), OwnerType.FACTION, player, OwnerType.PLAYER, FEconomy.TAX_CURRENCY, price, "Refund: " + reason, player)
                .exceptionally(error -> {
                    FLogger.ERROR.log("Failed to refund " + price + " herones to " + player + ": " + error.getMessage());
                    return null;
                });
    }

    private static void give(Player player, Material block, int amount) {
        ItemStack stack = new ItemStack(block, amount);
        for (ItemStack leftover : player.getInventory().addItem(stack).values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), leftover);
        }
    }
}

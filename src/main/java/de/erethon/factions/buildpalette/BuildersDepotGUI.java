package de.erethon.factions.buildpalette;

import de.erethon.factions.Factions;
import de.erethon.factions.faction.Faction;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Chest menu for the builder's depot: first the palettes, then the blocks of one palette. */
public class BuildersDepotGUI implements InventoryHolder, Listener {

    private static final int BACK_SLOT = 49;

    private final Player player;
    private final Faction faction;
    private final Inventory inventory;
    private final Map<Integer, BuildPalette> paletteSlots = new HashMap<>();
    private final Map<Integer, Material> blockSlots = new HashMap<>();
    private BuildPalette current;

    public BuildersDepotGUI(@NotNull Player player, @NotNull Faction faction) {
        this.player = player;
        this.faction = faction;
        this.inventory = Bukkit.createInventory(this, 54, Component.translatable("factions.depot.title"));
        Bukkit.getPluginManager().registerEvents(this, Factions.get());
        showPalettes();
    }

    public void open() {
        player.openInventory(inventory);
    }

    private void showPalettes() {
        current = null;
        inventory.clear();
        paletteSlots.clear();
        blockSlots.clear();
        BuildPaletteManager manager = BuildPaletteManager.get();
        int slot = 10;
        for (BuildPalette palette : manager.getPalettes()) {
            if (slot >= 44) break;
            inventory.setItem(slot, paletteIcon(palette));
            paletteSlots.put(slot, palette);
            slot += (slot % 9 == 7) ? 3 : 1;
        }
        if (paletteSlots.isEmpty()) {
            inventory.setItem(22, item(Material.BARRIER, Component.translatable("factions.depot.empty")));
        }
    }

    private void showBlocks(BuildPalette palette) {
        current = palette;
        inventory.clear();
        paletteSlots.clear();
        blockSlots.clear();
        int slot = 0;
        for (Material block : palette.blocks()) {
            if (slot >= 45) break;
            ItemStack stack = item(block, Component.translatable(block.translationKey()), costLines(palette).toArray(Component[]::new));
            inventory.setItem(slot, stack);
            blockSlots.put(slot++, block);
        }
        inventory.setItem(BACK_SLOT, item(Material.ARROW, Component.translatable("factions.gui.back")));
    }

    private ItemStack paletteIcon(BuildPalette palette) {
        List<Component> lore = new ArrayList<>(costLines(palette));
        BuildPaletteService.Status status = BuildPaletteService.status(faction, palette);
        if (status == BuildPaletteService.Status.MISSING_BUILDING) {
            lore.add(Component.translatable("factions.depot.missingBuilding",
                    Component.translatable("factions.building.buildings." + palette.requiredBuilding() + ".name")).color(NamedTextColor.RED));
        } else if (status == BuildPaletteService.Status.MISSING_NODE) {
            lore.add(Component.translatable("factions.depot.missingNode", BuildPaletteService.nodeNames(palette)).color(NamedTextColor.RED));
        } else if (status == BuildPaletteService.Status.NO_STOCK) {
            lore.add(Component.translatable("factions.depot.noStock", palette.resource().displayName()).color(NamedTextColor.RED));
        }
        return item(palette.icon(), Component.text(palette.displayName(), NamedTextColor.GOLD), lore.toArray(Component[]::new));
    }

    private List<Component> costLines(BuildPalette palette) {
        BuildPaletteManager manager = BuildPaletteManager.get();
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("factions.depot.stock", palette.resource().displayName(),
                Component.text(faction.getStorage().getResource(palette.resource())),
                Component.text(faction.getStorage().getResourceLimit(palette.resource()))).color(NamedTextColor.GRAY));
        lines.add(Component.translatable("factions.depot.cost", Component.text(palette.unitsPerStack()),
                palette.resource().displayName(), Component.text(palette.stackSize())).color(NamedTextColor.GRAY));
        lines.add(Component.translatable("factions.depot.free", Component.text(manager.getFreeStacksLeft(player.getUniqueId(), palette)),
                Component.text(palette.dailyFreeStacks())).color(NamedTextColor.GREEN));
        if (palette.heronesPerStack() > 0) {
            lines.add(Component.translatable("factions.depot.price", Component.text(palette.heronesPerStack())).color(NamedTextColor.YELLOW));
        }
        return lines;
    }

    private ItemStack item(Material material, Component name, Component... lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(name.decoration(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        List<Component> lines = new ArrayList<>();
        for (Component line : lore) {
            lines.add(line.decoration(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        }
        meta.lore(lines);
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (event.getInventory().getHolder() != this) {
            return;
        }
        event.setCancelled(true);
        if (event.getClickedInventory() != inventory) {
            return;
        }
        int slot = event.getSlot();
        if (current == null) {
            BuildPalette palette = paletteSlots.get(slot);
            if (palette != null) showBlocks(palette);
            return;
        }
        if (slot == BACK_SLOT) {
            showPalettes();
            return;
        }
        Material block = blockSlots.get(slot);
        if (block == null) {
            return;
        }
        BuildPalette palette = current;
        BuildPaletteService.withdraw(player, faction, palette, block, () -> {
            if (current == palette && player.getOpenInventory().getTopInventory() == inventory) {
                showBlocks(palette);
            }
        });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() == this) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder() == this) {
            HandlerList.unregisterAll(this);
        }
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }
}

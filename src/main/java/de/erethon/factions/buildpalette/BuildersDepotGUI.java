package de.erethon.factions.buildpalette;

import de.erethon.factions.Factions;
import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.faction.Faction;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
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
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * The town's store of building blocks: palettes in the top row, the blocks of the chosen one below, and what a
 * stack costs at the bottom. The title draws the painted panel from tools/depot_art.py over the chest.
 */
public class BuildersDepotGUI implements InventoryHolder, Listener {

    private static final int SIZE = 54;
    private static final int COLUMNS = 9;
    private static final int BLOCKS_PER_PAGE = 36;
    private static final int PREVIOUS_SLOT = 45;
    private static final int STOCK_SLOT = 49;
    private static final int NEXT_SLOT = 53;

    private static final TextColor TITLE_COLOR = TextColor.color(0xF1ECE2);
    private static final TextColor TEXT_COLOR = TextColor.color(0xC3C9C8);
    private static final TextColor GOOD_COLOR = TextColor.color(0x9CC48A);
    private static final TextColor BAD_COLOR = TextColor.color(0xE8604C);
    private static final Key PANEL_FONT = Key.key("factions", "depot");
    private static final Key TITLE_FONT = Key.key("factions", "depot_title");
    private static final int WIDTH = 176;
    private static final int TILE_ROWS = 6;
    private static final int TILE_COLUMNS = 4;
    private static final int TITLE_X = 8;
    private static final int TITLE_INDENT = 11;
    private static final int SLOT_WIDTH = 18;
    private static final int MARKER_WIDTH = 22;
    private static final int MARKER_OVERLAP = 3;

    private final Player player;
    private final Faction faction;
    private final List<BuildPalette> palettes;
    /** How many palettes fit next to the button that turns their page, if there is one. */
    private final int palettesPerPage;
    private Inventory inventory;
    private int selected;
    private int page;

    public BuildersDepotGUI(@NotNull Player player, @NotNull Faction faction) {
        this.player = player;
        this.faction = faction;
        this.palettes = List.copyOf(BuildPaletteManager.get().getPalettes());
        this.palettesPerPage = palettes.size() > COLUMNS ? COLUMNS - 1 : COLUMNS;
        createInventory();
    }

    public void open() {
        if (palettes.isEmpty()) {
            player.sendMessage(text("empty"));
            return;
        }
        Bukkit.getPluginManager().registerEvents(this, Factions.get());
        player.openInventory(inventory);
    }

    /** The marker behind the chosen palette is part of the title, so every choice needs a new window. */
    private void select(int palette) {
        selected = palette;
        page = 0;
        createInventory();
        player.openInventory(inventory);
    }

    private void createInventory() {
        inventory = Bukkit.createInventory(this, SIZE, title());
        fill();
    }

    private void fill() {
        inventory.clear();
        if (palettes.isEmpty()) {
            return;
        }
        int first = selected / palettesPerPage * palettesPerPage;
        for (int i = first; i < Math.min(first + palettesPerPage, palettes.size()); i++) {
            BuildPalette palette = palettes.get(i);
            inventory.setItem(i - first, item(ItemStack.of(palette.icon()), Component.text(palette.displayName()), costLines(palette, usualPrice(palette))));
        }
        if (palettes.size() > palettesPerPage) {
            inventory.setItem(COLUMNS - 1, icon("next", text("more"), List.of()));
        }

        BuildPalette palette = palettes.get(selected);
        List<Component> cost = costLines(palette, usualPrice(palette));
        List<Material> blocks = blocks(palette);
        for (int i = 0; i < BLOCKS_PER_PAGE && page * BLOCKS_PER_PAGE + i < blocks.size(); i++) {
            Material block = blocks.get(page * BLOCKS_PER_PAGE + i);
            inventory.setItem(COLUMNS + i, item(ItemStack.of(block), Component.translatable(block.translationKey()),
                    costLines(palette, palette.price(block))));
        }
        if (page > 0) {
            inventory.setItem(PREVIOUS_SLOT, icon("previous", text("previous"), List.of()));
        }
        inventory.setItem(STOCK_SLOT, icon("stock", Component.text(palette.displayName()), cost));
        if ((page + 1) * BLOCKS_PER_PAGE < blocks.size()) {
            inventory.setItem(NEXT_SLOT, icon("next", text("next"), List.of()));
        }
    }

    private static List<Material> blocks(BuildPalette palette) {
        return new ArrayList<>(palette.blocks());
    }

    private static BuildPalette.Price usualPrice(BuildPalette palette) {
        return new BuildPalette.Price(palette.unitsPerStack(), palette.heronesPerStack());
    }

    private List<Component> costLines(BuildPalette palette, BuildPalette.Price price) {
        List<Component> lines = new ArrayList<>();
        lines.add(text("stock", palette.resource().displayName(), Component.text(faction.getStorage().getResource(palette.resource())),
                Component.text(faction.getStorage().getResourceLimit(palette.resource()))));
        lines.add(text("cost", Component.text(price.units()), palette.resource().displayName(), Component.text(palette.stackSize())));
        lines.add(text("free", Component.text(BuildPaletteManager.get().getFreeStacksLeft(player.getUniqueId(), palette)),
                Component.text(palette.dailyFreeStacks())).color(GOOD_COLOR));
        if (price.herones() > 0) {
            lines.add(text("price", Component.text(price.herones())));
        }
        switch (BuildPaletteService.status(faction, palette, price)) {
            case MISSING_BUILDING -> lines.add(text("missingBuilding",
                    Component.translatable("factions.building.buildings." + palette.requiredBuilding() + ".name")).color(BAD_COLOR));
            case MISSING_NODE -> lines.add(text("missingNode", BuildPaletteService.nodeNames(palette)).color(BAD_COLOR));
            case NO_STOCK -> lines.add(text("noStock", palette.resource().displayName()).color(BAD_COLOR));
            default -> {
            }
        }
        return lines;
    }

    private Component text(String key, Component... arguments) {
        return FDialogFactory.localize(player, Component.translatable("factions.depot." + key, arguments));
    }

    /* Look */

    private Component title() {
        StringBuilder glyphs = new StringBuilder(move(-TITLE_X));
        for (int row = 0; row < TILE_ROWS; row++) {
            for (int column = 0; column < TILE_COLUMNS; column++) {
                // Bitmap glyphs advance one pixel past their art
                glyphs.append((char) (0xE000 + row * TILE_COLUMNS + column)).append(move(-1));
            }
            glyphs.append(move(-WIDTH));
        }
        if (!palettes.isEmpty()) {
            int x = TITLE_X + selected % palettesPerPage * SLOT_WIDTH - MARKER_OVERLAP;
            glyphs.append(move(x)).append((char) 0xE100).append(move(-x - MARKER_WIDTH - 1));
        }
        return Component.text()
                .append(Component.text(glyphs + move(TITLE_INDENT), NamedTextColor.WHITE).font(PANEL_FONT))
                .append(text("title").font(TITLE_FONT).color(TITLE_COLOR))
                .shadowColor(ShadowColor.none()).build();
    }

    private static String move(int pixels) {
        StringBuilder glyphs = new StringBuilder();
        int base = pixels < 0 ? 0xF900 : 0xFA00;
        int distance = Math.abs(pixels);
        for (int bit = 0; bit < 8; bit++) {
            if ((distance & 1 << bit) != 0) {
                glyphs.append((char) (base + (1 << bit)));
            }
        }
        return glyphs.toString();
    }

    private static ItemStack icon(String name, Component title, List<Component> lore) {
        ItemStack item = ItemStack.of(Material.PAPER);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key("factions", "depot/" + name));
        return item(item, title, lore);
    }

    private static ItemStack item(ItemStack item, Component name, List<Component> lore) {
        item.setData(DataComponentTypes.CUSTOM_NAME, plain(name, TITLE_COLOR));
        item.setData(DataComponentTypes.LORE, ItemLore.lore(lore.stream().map(line -> plain(line, TEXT_COLOR)).toList()));
        return item;
    }

    private static Component plain(Component text, TextColor color) {
        return text.colorIfAbsent(color).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    /* Listeners */

    @EventHandler
    private void onClick(InventoryClickEvent event) {
        if (event.getInventory().getHolder(false) != this) {
            return;
        }
        event.setCancelled(true);
        if (event.getClickedInventory() != inventory || !event.getClick().isMouseClick()) {
            return;
        }
        int slot = event.getSlot();
        if (slot < COLUMNS) {
            int first = selected / palettesPerPage * palettesPerPage;
            int target = first + slot;
            if (slot == palettesPerPage) {
                target = target < palettes.size() ? target : 0;
            }
            if (target < palettes.size() && target != selected) {
                int palette = target;
                Bukkit.getScheduler().runTask(Factions.get(), () -> {
                    if (isOpen()) {
                        select(palette);
                    }
                });
            }
            return;
        }
        BuildPalette palette = palettes.get(selected);
        List<Material> blocks = blocks(palette);
        int index = page * BLOCKS_PER_PAGE + slot - COLUMNS;
        if (slot == PREVIOUS_SLOT && page > 0) {
            page--;
            fill();
        } else if (slot == NEXT_SLOT && (page + 1) * BLOCKS_PER_PAGE < blocks.size()) {
            page++;
            fill();
        } else if (slot < COLUMNS + BLOCKS_PER_PAGE && index < blocks.size()) {
            BuildPaletteService.withdraw(player, faction, palette, blocks.get(index), () -> {
                if (isOpen()) {
                    fill();
                }
            });
        }
    }

    private boolean isOpen() {
        return player.getOpenInventory().getTopInventory().getHolder(false) == this;
    }

    @EventHandler
    private void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder(false) == this) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    private void onClose(InventoryCloseEvent event) {
        // Choosing a palette closes the window before the new one opens; that one is already set by then.
        if (event.getInventory().equals(inventory)) {
            HandlerList.unregisterAll(this);
        }
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }
}

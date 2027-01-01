package de.erethon.factions.war.gear;

import de.erethon.factions.war.hud.WarIcon;
import com.destroystokyo.paper.event.player.PlayerArmorChangeEvent;
import de.erethon.factions.Factions;
import de.erethon.hecate.Hecate;
import de.erethon.hecate.casting.CharacterCastingManager;
import de.erethon.hecate.data.HCharacter;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HItemStack;
import de.erethon.hephaestus.items.upgrades.HAttributeModifyingUpgrade;
import de.erethon.hephaestus.items.upgrades.HRolledUpgrade;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Normalizes equipped gear for players in scaled PvP regions, or to an item level another plugin asked for. One transient modifier per attribute
 * carries the difference between the gear's real stats and its stats at the baseline item level.
 */
public class GearNormalizer implements Listener {

    private static final NamespacedKey MODIFIER_KEY = new NamespacedKey("factions", "gear_normalization");
    private static final NamespacedKey STRENGTH_KEY = new NamespacedKey("factions", "weapon_normalization");
    private static final List<EquipmentSlot> SLOTS = List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.FEET, EquipmentSlot.HAND, EquipmentSlot.OFF_HAND);

    private final Factions plugin;
    private final Set<UUID> normalized = new HashSet<>();
    private final Set<UUID> pending = new HashSet<>();
    private final Map<UUID, Integer> requestedItemLevels = new HashMap<>();
    private final Map<UUID, Integer> regionItemLevels = new HashMap<>();

    public GearNormalizer(@NotNull Factions plugin) {
        this.plugin = plugin;
    }

    /** Turns normalization on or off for a player, for example when entering or leaving a scaled PvP region. */
    public void setActive(@NotNull Player player, boolean active) {
        boolean wanted = active && plugin.getGearNormalizationConfig().enabled();
        if (wanted) {
            boolean arrived = normalized.add(player.getUniqueId());
            changeLevel(player);
            if (arrived) tellLoan(player);
        } else if (normalized.remove(player.getUniqueId())) {
            changeLevel(player);
        }
    }

    /**
     * Scales a player's gear to an item level outside scaled PvP regions, for example in a dungeon.
     * Scaled PvP regions keep their own baseline. A level of 0 or less removes it again. It ends on logout.
     */
    public void setRequestedItemLevel(@NotNull Player player, int itemLevel) {
        if (itemLevel > 0) {
            requestedItemLevels.put(player.getUniqueId(), Math.min(itemLevel, GearNormalizationConfig.MAX_ITEM_LEVEL));
        } else if (requestedItemLevels.remove(player.getUniqueId()) == null) {
            return;
        }
        changeLevel(player);
    }

    /** Lowers better gear to the level a player is brought down to in a region. A level of 0 or less removes it again. */
    public void setRegionItemLevel(@NotNull Player player, int itemLevel) {
        Integer wanted = itemLevel > 0 && plugin.getGearNormalizationConfig().enabled() ? Math.min(itemLevel, GearNormalizationConfig.MAX_ITEM_LEVEL) : null;
        Integer before = wanted == null ? regionItemLevels.remove(player.getUniqueId()) : regionItemLevels.put(player.getUniqueId(), wanted);
        if (!java.util.Objects.equals(before, wanted)) {
            changeLevel(player);
        }
    }

    /** Another level must neither hurt nor heal, unlike other gear. */
    private void changeLevel(@NotNull Player player) {
        CharacterCastingManager.keepHealthShare(player, () -> refresh(player));
    }

    private @Nullable GearNormalizationConfig configFor(@NotNull Player player) {
        GearNormalizationConfig config = plugin.getGearNormalizationConfig();
        if (isActive(player)) {
            return config;
        }
        Integer itemLevel = requestedItemLevels.get(player.getUniqueId());
        if (itemLevel != null) {
            return new GearNormalizationConfig(true, itemLevel, true, config.capOrbs(), false, GearNormalizationConfig.Loan.NONE);
        }
        Integer regionLevel = regionItemLevels.get(player.getUniqueId());
        return regionLevel == null ? null : new GearNormalizationConfig(true, regionLevel, false, config.capOrbs(), false, GearNormalizationConfig.Loan.NONE);
    }

    public boolean isActive(@NotNull Player player) {
        return normalized.contains(player.getUniqueId());
    }

    /** Re-applies normalization for everyone affected, after a config reload. */
    public void refreshAll() {
        for (UUID id : Set.copyOf(normalized)) {
            Player player = Bukkit.getPlayer(id);
            if (player == null) {
                normalized.remove(id);
            } else {
                setActive(player, true);
            }
        }
    }

    public void refresh(@NotNull Player player) {
        clear(player);
        GearNormalizationConfig config = configFor(player);
        if (config == null) {
            return;
        }
        Map<Attribute, Double> deltas = computeDeltas(player, config);
        double strength = strengthFactor(player, config);
        for (Attribute power : List.of(Attribute.ADVANTAGE_PHYSICAL, Attribute.ADVANTAGE_MAGICAL)) {
            AttributeInstance instance = player.getAttribute(power);
            if (instance != null && Math.abs(strength - 1) > 1.0E-6) {
                instance.addTransientModifier(new AttributeModifier(STRENGTH_KEY, strength - 1, AttributeModifier.Operation.MULTIPLY_SCALAR_1, EquipmentSlotGroup.ANY));
            }
        }
        deltas.forEach((attribute, delta) -> {
            AttributeInstance instance = player.getAttribute(attribute);
            if (instance != null && Math.abs(delta) > 1.0E-6) {
                instance.addTransientModifier(new AttributeModifier(MODIFIER_KEY, delta, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.ANY));
            }
        });
    }

    private void clear(@NotNull Player player) {
        for (Attribute attribute : Registry.ATTRIBUTE) {
            AttributeInstance instance = player.getAttribute(attribute);
            if (instance != null) {
                instance.removeModifier(MODIFIER_KEY);
                instance.removeModifier(STRENGTH_KEY);
            }
        }
    }

    /** The strength of a weapon multiplies everything, so it cannot be evened out with a difference. */
    private static double strengthFactor(@NotNull Player player, @NotNull GearNormalizationConfig config) {
        HItemStack weapon = HItemStack.getFromStack(player.getInventory().getItemInMainHand());
        if (weapon == null || weapon.getItem() == null || !config.equalStats() && !scales(weapon.getItemLevel(), config)) {
            return 1;
        }
        double current = config.equalStats() ? weapon.getBaseAttributes().getOrDefault(HItemStack.WEAPON_STRENGTH, 0.0)
                : expectedValue(weapon.getItem(), HItemStack.WEAPON_STRENGTH, weapon.getItemLevel());
        if (config.equalStats() && !scales(weapon.getItemLevel(), config) && weapon.getItemLevel() != config.baselineItemLevel()) {
            // Lower gear stays where it is, but still without rolls and reinforcing.
            double own = expectedValue(weapon.getItem(), HItemStack.WEAPON_STRENGTH, weapon.getItemLevel());
            return current <= 0 || own <= 0 ? 1 : own / current;
        }
        double baseline = expectedValue(weapon.getItem(), HItemStack.WEAPON_STRENGTH, config.baselineItemLevel());
        return current <= 0 || baseline <= 0 ? 1 : baseline / current;
    }

    private static boolean scales(int level, @NotNull GearNormalizationConfig config) {
        return level > config.baselineItemLevel() || level < config.baselineItemLevel() && config.liftLowerGear();
    }

    static @NotNull Map<Attribute, Double> computeDeltas(@NotNull Player player, @NotNull GearNormalizationConfig config) {
        Map<Attribute, Double> deltas = new HashMap<>();
        lend(player, config, deltas);
        for (EquipmentSlot slot : SLOTS) {
            org.bukkit.inventory.ItemStack bukkitStack = player.getInventory().getItem(slot);
            if (bukkitStack == null || bukkitStack.isEmpty()) {
                continue;
            }
            HItemStack hStack = HItemStack.getFromStack(bukkitStack);
            if (hStack == null || hStack.getItem() == null) {
                continue;
            }
            int level = hStack.getItemLevel();
            HItem item = hStack.getItem();
            if (config.equalStats()) {
                int counted = scales(level, config) ? config.baselineItemLevel() : level;
                hStack.getBaseAttributes().forEach((key, value) -> add(deltas, key, equalDelta(value, expectedValue(item, key, counted))));
            } else if (scales(level, config)) {
                for (Map.Entry<String, Double> entry : hStack.getBaseAttributes().entrySet()) {
                    double current = expectedValue(item, entry.getKey(), level);
                    double baseline = expectedValue(item, entry.getKey(), config.baselineItemLevel());
                    if (current <= 0 || baseline < 0) {
                        continue;
                    }
                    add(deltas, entry.getKey(), entry.getValue() * (baseline / current - 1.0));
                }
            }
            if (config.capOrbs()) {
                for (HRolledUpgrade upgrade : hStack.getUpgrades()) {
                    if (!(upgrade.getUpgrade() instanceof HAttributeModifyingUpgrade orb) || upgrade.getValues() == null
                            || !config.equalStats() && !scales(upgrade.getSourceItemLevel(), config)) {
                        continue;
                    }
                    int counted = scales(upgrade.getSourceItemLevel(), config) ? config.baselineItemLevel() : upgrade.getSourceItemLevel();
                    orb.getAttributeDefinition().forEach((attribute, perLevel) -> attribute.unwrapKey().ifPresent(id -> {
                        String key = id.identifier().toString();
                        double current = expectedValue(perLevel, upgrade.getSourceItemLevel());
                        double baseline = expectedValue(perLevel, counted);
                        if (config.equalStats()) {
                            upgrade.getValues().getDouble(key).ifPresent(value -> add(deltas, key, equalDelta(value, baseline)));
                        } else if (current > 0 && baseline > 0) {
                            upgrade.getValues().getDouble(key).ifPresent(value -> add(deltas, key, value * (baseline / current - 1)));
                        }
                    }));
                }
            }
        }
        return deltas;
    }

    /** What is missing from a value to the usual one, or what it has too much. Nothing if the item does not say what is usual. */
    static double equalDelta(double value, double usual) {
        return usual < 0 ? 0 : usual - value;
    }

    /** Players without armor get the stats of the loaned one. It is not an item, so nobody can keep or sell it. */
    private static void lend(Player player, GearNormalizationConfig config, Map<Attribute, Double> deltas) {
        List<String> loan = loanFor(player, config);
        for (int i = 0; i < loan.size(); i++) {
            HItem item = isBare(player, SLOTS.get(i)) ? Hephaestus.getItem(loan.get(i)) : null;
            if (item == null || !item.hasBaseAttributes()) continue;
            for (String key : item.getBaseAttributeDefinitions().keySet()) {
                add(deltas, key, Math.max(0, expectedValue(item, key, config.baselineItemLevel())));
            }
        }
    }

    private static List<String> loanFor(Player player, GearNormalizationConfig config) {
        HCharacter character = Hecate.getInstance().getDatabaseManager().getCurrentCharacter(player);
        if (character == null || character.getTraitline() == null) return List.of();
        List<String> loan = character.getTraitline().getArmorTags().contains("armor.light") ? config.loan().light() : config.loan().heavy();
        return loan.size() == GearNormalizationConfig.Loan.PIECES ? loan : List.of();
    }

    private static boolean isBare(Player player, EquipmentSlot slot) {
        org.bukkit.inventory.ItemStack worn = player.getInventory().getItem(slot);
        return worn == null || worn.isEmpty();
    }

    /** Tells a player in a war zone which armor they have on loan. */
    private void tellLoan(Player player) {
        GearNormalizationConfig config = plugin.getGearNormalizationConfig();
        long pieces = loanFor(player, config).isEmpty() ? 0 : SLOTS.subList(0, GearNormalizationConfig.Loan.PIECES).stream().filter(slot -> isBare(player, slot)).count();
        if (pieces > 0) plugin.getWarHud().notice(player, WarIcon.SHIELD, Component.translatable("factions.war.gear.loan", Component.text(pieces)));
    }

    /** Expected roll of an attribute at an item level: the weighted mean of the range midpoints. */
    static double expectedValue(@NotNull HItem item, @NotNull String attributeKey, int level) {
        return expectedValue(item.getBaseAttributeDefinitions().get(attributeKey), level);
    }

    static double expectedValue(@Nullable Map<Integer, Map<double[], Integer>> perLevel, int level) {
        if (perLevel == null || perLevel.isEmpty()) {
            return -1;
        }
        Map<double[], Integer> ranges = perLevel.get(level);
        if (ranges == null) {
            int best = Integer.MIN_VALUE;
            for (int defined : perLevel.keySet()) {
                if (defined <= level && defined > best) best = defined;
            }
            if (best == Integer.MIN_VALUE) {
                return 0;
            }
            ranges = perLevel.get(best);
        }
        double weighted = 0;
        int totalWeight = 0;
        for (Map.Entry<double[], Integer> range : ranges.entrySet()) {
            if (range.getKey().length < 2 || range.getValue() <= 0) continue;
            weighted += (range.getKey()[0] + range.getKey()[1]) / 2.0 * range.getValue();
            totalWeight += range.getValue();
        }
        return totalWeight == 0 ? -1 : weighted / totalWeight;
    }

    private static void add(Map<Attribute, Double> deltas, String key, double value) {
        NamespacedKey namespaced = NamespacedKey.fromString(key);
        Attribute attribute = namespaced == null ? null : Registry.ATTRIBUTE.get((Key) namespaced);
        if (attribute != null) {
            deltas.merge(attribute, value, Double::sum);
        }
    }

    private void scheduleRefresh(@NotNull Player player) {
        if (configFor(player) == null || !pending.add(player.getUniqueId())) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            pending.remove(player.getUniqueId());
            if (player.isOnline()) {
                refresh(player);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onArmorChange(PlayerArmorChangeEvent event) {
        scheduleRefresh(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHeldChange(PlayerItemHeldEvent event) {
        scheduleRefresh(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        scheduleRefresh(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player) {
            scheduleRefresh(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player) {
            scheduleRefresh(player);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        boolean requested = requestedItemLevels.remove(event.getPlayer().getUniqueId()) != null;
        boolean lowered = regionItemLevels.remove(event.getPlayer().getUniqueId()) != null;
        if (normalized.remove(event.getPlayer().getUniqueId()) || requested || lowered) {
            clear(event.getPlayer());
        }
    }
}

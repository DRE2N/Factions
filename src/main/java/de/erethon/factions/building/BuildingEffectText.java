package de.erethon.factions.building;

import de.erethon.factions.building.effects.ModifyProduction;
import de.erethon.factions.economy.population.PopulationLevel;
import de.erethon.factions.economy.resource.Resource;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Tells players in the menus what the effects of a building do. */
public final class BuildingEffectText {

    private static final String KEY = "factions.building.effect.";
    /** What a building works with goes first. */
    private static final List<String> ORDER = List.of("ResourceConsumption", "MoneyConsumption", "ResourceProduction",
            "BlockDependentResourceProduction", "EntityDependentResourceProduction", "AddHousing", "IncreaseResourceStorage");
    static final Set<String> NAMED = Set.of("AddHappiness", "AddHousing", "AddMemberPermission", "AddPolicy", "AdditionalEntityDrops",
            "BlockDependentResourceProduction", "ChangeAttribute", "DecreaseHunger", "EnemyRadar", "EntityDependentResourceProduction",
            "IncreaseResourceStorage", "ItemConversion", "ItemProduction", "ModifyProduction", "MoneyConsumption", "PopulationTax", "RegeneratingMine",
            "Regeneration", "ResourceConsumption", "ResourceProduction", "SetFHome", "SpawnHorses", "SpawnNPC", "SpeedBoost", "WateringEffect");

    private BuildingEffectText() {
    }

    public static @NotNull List<Component> describe(@NotNull Collection<BuildingEffectData> effects) {
        return effects.stream().sorted(Comparator.comparingInt((BuildingEffectData effect) -> order(effect.getId()))
                        .thenComparing(BuildingEffectData::getId).thenComparing(effect -> String.valueOf(effect.getConfig().getName())))
                .flatMap(effect -> describe(effect).stream()).toList();
    }

    private static int order(String id) {
        if (id.equals("AddHappiness")) {
            return ORDER.size() + 1;
        }
        int index = ORDER.indexOf(id);
        return index < 0 ? ORDER.size() : index;
    }

    static @NotNull List<Component> describe(@NotNull BuildingEffectData effect) {
        ConfigurationSection config = effect.getConfig();
        List<Component> lines = switch (effect.getId()) {
            case "ResourceConsumption" -> goods("consumes", config.getConfigurationSection("consumption"));
            case "ResourceProduction" -> goods("produces", config.getConfigurationSection("production"));
            case "IncreaseResourceStorage" -> goods("stores", config.getConfigurationSection("storageIncrease"));
            case "MoneyConsumption" -> List.of(line("costs", Component.text(config.getInt("amount"))));
            case "AddHousing" -> housing(config);
            case "AddHappiness" -> happiness(config.getConfigurationSection("levels"));
            case "ModifyProduction" -> changes(effect);
            default -> List.of();
        };
        Component name = effect.getDisplayName();
        if (lines.isEmpty()) {
            return List.of(isPlaceholder(name) ? Component.translatable(KEY + "name." + effect.getId(), effect.getId()) : name);
        }
        if (isPlaceholder(name)) {
            return lines;
        }
        List<Component> named = new ArrayList<>(lines);
        named.set(0, Component.empty().append(name).append(Component.text(": ")).append(lines.getFirst()));
        return named;
    }

    /** New effects get their type as the name, which says nothing to players. */
    static boolean isPlaceholder(@NotNull Component name) {
        String plain = PlainTextComponentSerializer.plainText().serialize(name).replaceAll("[\\s_]", "");
        return plain.isEmpty() || NAMED.stream().anyMatch(plain::equalsIgnoreCase);
    }

    private static List<Component> goods(String key, ConfigurationSection section) {
        Component list = Component.empty();
        boolean empty = true;
        if (section != null) {
            for (String id : section.getKeys(false)) {
                Resource resource = Resource.getById(id.toLowerCase(Locale.ROOT));
                if (resource == null || section.getInt(id) == 0) {
                    continue;
                }
                list = list.append(Component.text((empty ? "" : ", ") + section.getInt(id) + " ")).append(resource.displayName());
                empty = false;
            }
        }
        return empty ? List.of() : List.of(line(key, list));
    }

    private static List<Component> housing(ConfigurationSection config) {
        PopulationLevel level = level(config.getString("level", "peasant"));
        return level == null ? List.of() : List.of(line("houses", Component.text(config.getInt("amount")), level.displayName()));
    }

    /** One line for each value, with everyone it applies to. */
    private static List<Component> happiness(ConfigurationSection section) {
        if (section == null) {
            return List.of();
        }
        Map<Double, Component> groups = new TreeMap<>(Comparator.reverseOrder());
        for (PopulationLevel level : PopulationLevel.values()) {
            for (String id : section.getKeys(false)) {
                double value = section.getDouble(id);
                if (level(id) == level && value != 0) {
                    groups.merge(value, level.displayName(), BuildingEffectText::join);
                }
            }
        }
        return groups.entrySet().stream().map(entry -> line("happiness", Component.text(signed(entry.getKey())), entry.getValue())).toList();
    }

    /** One line for each share, with all goods it applies to. */
    private static List<Component> changes(BuildingEffectData effect) {
        List<Component> lines = new ArrayList<>();
        for (boolean made : new boolean[]{true, false}) {
            Map<Double, Component> groups = new TreeMap<>(Comparator.reverseOrder());
            ModifyProduction.shares(effect, made ? "production" : "consumption").forEach((resource, share) -> {
                if (share != 0) {
                    groups.merge(share, resource.displayName(), BuildingEffectText::join);
                }
            });
            groups.forEach((share, goods) -> lines.add(line(made ? "production_change" : "consumption_change",
                    Component.text(signed(Math.round(share * 1000) / 10.0)), goods)));
        }
        Component buildings = ModifyProduction.buildings(effect).stream().sorted()
                .map(id -> (Component) Component.translatable("factions.building.buildings." + id + ".name", id)).reduce(BuildingEffectText::join).orElse(null);
        return buildings == null ? lines : lines.stream()
                .map(line -> (Component) Component.empty().append(line).append(Component.text(" (")).append(buildings).append(Component.text(")"))).toList();
    }

    private static Component join(Component list, Component next) {
        return Component.empty().append(list).append(Component.text(", ")).append(next);
    }

    static String signed(double value) {
        String number = value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
        return value > 0 ? "+" + number : number;
    }

    private static PopulationLevel level(String id) {
        for (PopulationLevel level : PopulationLevel.values()) {
            if (level.name().equalsIgnoreCase(id)) {
                return level;
            }
        }
        return null;
    }

    private static Component line(String key, Component... arguments) {
        return Component.translatable(KEY + key, arguments);
    }
}

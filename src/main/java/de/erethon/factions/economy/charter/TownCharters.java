package de.erethon.factions.economy.charter;

import de.erethon.factions.building.attributes.FactionAttributeModifier;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.faction.Faction;
import org.bukkit.Material;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Town charters: each town picks one specialisation that boosts some production or a town attribute.
 * Loaded from war/charters.yml.
 */
public record TownCharters(boolean enabled, int cooldownDays, @NotNull Map<String, Charter> charters) {

    /** Attribute names a charter may modify. Kept small so typos are caught by validation. */
    public static final Set<String> ATTRIBUTES = Set.of("tax_income", "production_rate", "upkeep_rate",
            "unrest_multiplier", "unrest_decay_modifier", "max_players", "tax_rate");

    public record Charter(@NotNull String id, @NotNull String nameEn, @NotNull String nameDe,
                          @NotNull String descriptionEn, @NotNull String descriptionDe, @NotNull Material icon,
                          @NotNull Map<Resource, Double> production, @NotNull Map<String, Double> attributes) {

        /** Whether it only helps with goods players do not see. */
        public boolean isHidden() {
            return attributes.isEmpty() && !production.isEmpty() && production.keySet().stream().allMatch(Resource::isHidden);
        }

        public @NotNull String name(boolean german) {
            return german ? nameDe : nameEn;
        }

        public @NotNull String description(boolean german) {
            return german ? descriptionDe : descriptionEn;
        }

        /** Stable per charter and attribute, so re-applying never stacks. */
        @NotNull FactionAttributeModifier modifier(@NotNull String attribute, double amount) {
            UUID uuid = UUID.nameUUIDFromBytes(("charter:" + id + ":" + attribute).getBytes(StandardCharsets.UTF_8));
            return new FactionAttributeModifier(uuid, amount, AttributeModifier.Operation.ADD_NUMBER, true);
        }
    }

    public static @NotNull TownCharters disabled() {
        return new TownCharters(false, 7, Map.of());
    }

    public static @NotNull TownCharters load(@NotNull ConfigurationSection config) {
        Map<String, Charter> charters = new LinkedHashMap<>();
        ConfigurationSection section = config.getConfigurationSection("charters");
        if (section != null) {
            for (String id : section.getKeys(false)) {
                ConfigurationSection entry = section.getConfigurationSection(id);
                if (entry == null) continue;
                Map<Resource, Double> production = new LinkedHashMap<>();
                ConfigurationSection prod = entry.getConfigurationSection("production");
                if (prod != null) {
                    for (String key : prod.getKeys(false)) {
                        Resource resource = Resource.getById(key.toLowerCase(Locale.ROOT));
                        if (resource == null) {
                            try {
                                resource = Resource.valueOf(key.toUpperCase(Locale.ROOT));
                            } catch (IllegalArgumentException ignored) {
                                continue;
                            }
                        }
                        production.put(resource, prod.getDouble(key));
                    }
                }
                Map<String, Double> attributes = new LinkedHashMap<>();
                ConfigurationSection attr = entry.getConfigurationSection("attributes");
                if (attr != null) {
                    for (String key : attr.getKeys(false)) {
                        if (ATTRIBUTES.contains(key)) attributes.put(key, attr.getDouble(key));
                    }
                }
                Material icon = Material.matchMaterial(entry.getString("icon", "PAPER"));
                String nameEn = entry.getString("name.en", id);
                String descEn = entry.getString("description.en", "");
                charters.put(id.toLowerCase(Locale.ROOT), new Charter(id.toLowerCase(Locale.ROOT), nameEn,
                        entry.getString("name.de", nameEn), descEn, entry.getString("description.de", descEn),
                        icon == null ? Material.PAPER : icon, Map.copyOf(production), Map.copyOf(attributes)));
            }
        }
        return new TownCharters(config.getBoolean("enabled", true), Math.max(0, config.getInt("cooldownDays", 7)), charters);
    }

    public static @NotNull List<String> validate(@NotNull ConfigurationSection config) {
        List<String> problems = new ArrayList<>();
        if (config.getInt("cooldownDays", 7) < 0) problems.add("cooldownDays must not be negative.");
        ConfigurationSection section = config.getConfigurationSection("charters");
        if (section == null) {
            problems.add("Missing 'charters' section.");
            return problems;
        }
        for (String id : section.getKeys(false)) {
            ConfigurationSection entry = section.getConfigurationSection(id);
            if (entry == null) {
                problems.add("charters." + id + " must be a section.");
                continue;
            }
            if (entry.getString("name.en", "").isBlank()) problems.add("charters." + id + ".name.en is missing.");
            String icon = entry.getString("icon", "PAPER");
            if (Material.matchMaterial(icon) == null) problems.add("charters." + id + ".icon: unknown material " + icon);
            ConfigurationSection prod = entry.getConfigurationSection("production");
            if (prod != null) {
                for (String key : prod.getKeys(false)) {
                    boolean known = Resource.getById(key.toLowerCase(Locale.ROOT)) != null;
                    if (!known) {
                        try {
                            Resource.valueOf(key.toUpperCase(Locale.ROOT));
                            known = true;
                        } catch (IllegalArgumentException ignored) {
                            // reported below
                        }
                    }
                    if (!known) problems.add("charters." + id + ".production: unknown resource " + key);
                    double value = prod.getDouble(key);
                    if (value < -0.9 || value > 2) problems.add("charters." + id + ".production." + key + " should be between -0.9 and 2.");
                }
            }
            ConfigurationSection attr = entry.getConfigurationSection("attributes");
            if (attr != null) {
                for (String key : attr.getKeys(false)) {
                    if (!ATTRIBUTES.contains(key)) problems.add("charters." + id + ".attributes: unknown attribute " + key + " (allowed: " + String.join(", ", ATTRIBUTES) + ")");
                }
            }
        }
        return problems;
    }

    public @Nullable Charter of(@NotNull Faction faction) {
        if (!enabled || faction.getCharter() == null) return null;
        return charters.get(faction.getCharter());
    }

    /** Production multiplier for one resource from the town's charter. */
    public double productionFactor(@NotNull Faction faction, @NotNull Resource resource) {
        Charter charter = of(faction);
        if (charter == null) return 1.0;
        return Math.max(0.1, 1.0 + charter.production().getOrDefault(resource, 0.0));
    }

    /** Removes modifiers of every charter and adds the ones of the current charter. */
    public void sync(@NotNull Faction faction) {
        for (Charter charter : charters.values()) {
            charter.attributes().forEach((attribute, amount) -> faction.removeModifier(charter.modifier(attribute, amount)));
        }
        Charter current = of(faction);
        if (current == null) return;
        current.attributes().forEach((attribute, amount) ->
                faction.getOrCreateAttribute(attribute, 1.0).addModifier(current.modifier(attribute, amount)));
    }

    public long cooldownMillis() {
        return cooldownDays * 24L * 60 * 60 * 1000;
    }

    public long remainingCooldown(@NotNull Faction faction) {
        if (faction.getCharter() == null) return 0;
        return Math.max(0, faction.getCharterChangedAt() + cooldownMillis() - System.currentTimeMillis());
    }
}

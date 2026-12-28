package de.erethon.factions.economy.project;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The part of economy.yml about town projects: a town asks for goods, and those who bring them choose the service it offers afterwards.
 *
 * @param days         how long a town has to collect the goods
 * @param serviceDays  how long the service runs
 * @param minimumUnits units of goods a project has to ask for at least, so that a service is worth something
 * @param minimumShare the part of all goods someone has to bring to count as a helper
 */
public record ProjectRules(boolean enabled, int days, int serviceDays, int minimumUnits, double minimumShare, @NotNull Map<String, Service> services) {

    /** What a service does for everyone at its place. */
    public enum Effect {
        /** Fills up hunger. */
        FOOD(0, 0),
        /** Percent of the maximum health each second. */
        HEAL(1, 100),
        /** Percent more walking speed, also for a while after leaving. */
        SPEED(1, 50);

        private final double least;
        private final double most;

        Effect(double least, double most) {
            this.least = least;
            this.most = most;
        }

        static @Nullable Effect parse(@Nullable String name) {
            for (Effect effect : values()) {
                if (effect.name().equalsIgnoreCase(name)) return effect;
            }
            return null;
        }
    }

    /**
     * @param strength percent, see {@link Effect}
     * @param minutes  how long it lasts after leaving, only for speed
     * @param radius   blocks around the place
     */
    public record Service(@NotNull String id, @NotNull String en, @NotNull String de, @NotNull Material icon, @NotNull Effect effect, double strength, int minutes, int radius) {

        public @NotNull String name(@NotNull Locale locale) {
            return locale.getLanguage().equals("de") ? de : en;
        }
    }

    public static @NotNull ProjectRules defaults() {
        Map<String, Service> services = new LinkedHashMap<>();
        services.put("kitchen", new Service("kitchen", "Public kitchen", "Volksküche", Material.CAMPFIRE, Effect.FOOD, 0, 0, 16));
        services.put("way_station", new Service("way_station", "Way station", "Wegstation", Material.LEATHER_BOOTS, Effect.SPEED, 15, 15, 16));
        services.put("infirmary", new Service("infirmary", "Infirmary", "Heilstube", Material.GLISTERING_MELON_SLICE, Effect.HEAL, 5, 0, 16));
        return new ProjectRules(true, 14, 7, 200, 0.05, services);
    }

    /** @param config the section, or null in files from before there were projects */
    public static @NotNull ProjectRules load(@Nullable ConfigurationSection config) {
        ProjectRules d = defaults();
        if (config == null) return d;
        Map<String, Service> services = new LinkedHashMap<>();
        ConfigurationSection section = config.getConfigurationSection("services");
        if (section != null) {
            for (String id : section.getKeys(false)) {
                ConfigurationSection service = section.getConfigurationSection(id);
                // One broken service must not stop the others.
                if (service == null || !problems(id, service).isEmpty()) continue;
                Effect effect = Effect.parse(service.getString("effect"));
                Material icon = Material.matchMaterial(service.getString("icon", ""));
                String en = service.getString("name.en", id);
                services.put(id, new Service(id, en, service.getString("name.de", en), icon == null ? Material.BELL : icon, effect,
                        service.getDouble("strength"), service.getInt("minutes", 10), service.getInt("radius", 16)));
            }
        }
        // A project always is a choice between two.
        return new ProjectRules(config.getBoolean("enabled", true) && services.size() >= 2, Math.clamp(config.getInt("days", d.days()), 1, 60),
                Math.clamp(config.getInt("serviceDays", d.serviceDays()), 1, 60), Math.clamp(config.getInt("minimumUnits", d.minimumUnits()), 1, 100_000), Math.clamp(config.getDouble("minimumShare", d.minimumShare()), 0, 1), services);
    }

    public static void validate(@Nullable ConfigurationSection config, @NotNull List<String> problems) {
        if (config == null) return;
        if (config.contains("enabled") && !config.isBoolean("enabled")) problems.add("projects.enabled must be true or false.");
        for (String key : List.of("days", "serviceDays")) {
            if (config.contains(key) && (!config.isInt(key) || config.getInt(key) < 1 || config.getInt(key) > 60)) {
                problems.add("projects." + key + " must be a whole number between 1 and 60.");
            }
        }
        if (config.contains("minimumUnits") && (!config.isInt("minimumUnits") || config.getInt("minimumUnits") < 1 || config.getInt("minimumUnits") > 100_000)) {
            problems.add("projects.minimumUnits must be a whole number between 1 and 100000.");
        }
        double share = config.getDouble("minimumShare", 0);
        if (share < 0 || share > 1) problems.add("projects.minimumShare must be between 0 and 1.");
        ConfigurationSection services = config.getConfigurationSection("services");
        if (services == null || services.getKeys(false).size() < 2) problems.add("projects.services needs at least two services to choose from.");
        if (services == null) return;
        for (String id : services.getKeys(false)) {
            ConfigurationSection service = services.getConfigurationSection(id);
            if (service == null) problems.add("projects.services." + id + " must be a section.");
            else problems.addAll(problems(id, service));
        }
    }

    private static List<String> problems(String id, ConfigurationSection service) {
        List<String> problems = new ArrayList<>();
        String where = "projects.services." + id;
        for (String language : List.of("en", "de")) {
            if (service.getString("name." + language, "").isBlank()) problems.add(where + " needs a name in both languages.");
        }
        Effect effect = Effect.parse(service.getString("effect"));
        if (effect == null) {
            problems.add(where + ".effect must be FOOD, HEAL or SPEED.");
        } else if (service.getDouble("strength") < effect.least || effect.most > 0 && service.getDouble("strength") > effect.most) {
            problems.add(where + ".strength must be between " + (int) effect.least + " and " + (int) effect.most + ".");
        }
        if (service.contains("minutes") && (!service.isInt("minutes") || service.getInt("minutes") < 0 || service.getInt("minutes") > 120)) {
            problems.add(where + ".minutes must be a whole number between 0 and 120.");
        }
        if (service.contains("radius") && (!service.isInt("radius") || service.getInt("radius") < 4 || service.getInt("radius") > 48)) {
            problems.add(where + ".radius must be a whole number between 4 and 48.");
        }
        return problems;
    }
}

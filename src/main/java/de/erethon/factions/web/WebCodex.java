package de.erethon.factions.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import de.erethon.factions.Factions;
import de.erethon.factions.building.BlockRequirement;
import de.erethon.factions.building.BuildSitePanel;
import de.erethon.factions.building.Building;
import de.erethon.factions.building.BuildingEffectData;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.hecate.Hecate;
import de.erethon.hecate.classes.HClass;
import de.erethon.hecate.classes.Traitline;
import de.erethon.hecate.mastery.MasteryConfig;
import de.erethon.hecate.progression.LevelUtil;
import de.erethon.hecate.trait.TraitSlot;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.HItem;
import de.erethon.hephaestus.items.HRarity;
import de.erethon.hephaestus.items.upgrades.HAttributeModifyingUpgrade;
import de.erethon.hephaestus.jobs.HJob;
import de.erethon.hephaestus.jobs.crafting.JobRecipe;
import de.erethon.hephaestus.jobs.crafting.RecipeResult;
import de.erethon.spellbook.api.TraitData;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * What there is on Erethon, no matter who plays it: the articles of the wiki, classes, items, jobs, buildings and masteries.
 * Leaves out what players are meant to find on their own, which are the ingredients of recipes and hidden masteries.
 * Not for the main thread. Needs Hecate and Hephaestus, but not Athena.
 */
final class WebCodex {

    private static final List<String> LANGUAGES = List.of("de", "en");
    private static final String ARTICLE = ".md";

    private final Factions plugin = Factions.get();
    private final Hecate hecate = Hecate.getInstance();
    private final Hephaestus hephaestus = Hephaestus.INSTANCE;
    private final Locale locale;
    private final String language;
    private final WebItems items;
    private final WebProfiles profiles;

    WebCodex(@NotNull Locale locale, @NotNull WebIcons icons) {
        this.locale = locale;
        this.language = locale.getLanguage();
        this.items = new WebItems(locale, icons);
        this.profiles = new WebProfiles(locale, icons);
    }

    /* Wiki */

    /** The files of Athena as the team wrote them. An article without a translation comes in the other language, as in the game. */
    @NotNull JsonArray wiki() throws IOException {
        Path pages = Bukkit.getPluginsFolder().toPath().resolve("Athena").resolve("pages");
        Map<String, JsonObject> articles = new TreeMap<>();
        for (String from : LANGUAGES.stream().sorted(Comparator.comparing(language::equals)).toList()) {
            Path folder = pages.resolve(from);
            if (!Files.isDirectory(folder)) continue;
            try (Stream<Path> files = Files.list(folder)) {
                for (Path file : files.filter(path -> path.getFileName().toString().endsWith(ARTICLE)).toList()) {
                    String name = file.getFileName().toString();
                    String id = name.substring(0, name.length() - ARTICLE.length()).toLowerCase(Locale.ROOT);
                    JsonObject article = new JsonObject();
                    article.addProperty("id", id);
                    article.addProperty("language", from);
                    article.addProperty("text", Files.readString(file, StandardCharsets.UTF_8));
                    articles.put(id, article);
                }
            }
        }
        JsonArray json = new JsonArray();
        articles.values().forEach(json::add);
        return json;
    }

    /* Classes */

    @NotNull JsonArray classes() {
        JsonArray json = new JsonArray();
        hecate.getHClasses().stream().sorted(Comparator.comparing(HClass::getId)).forEach(hClass -> {
            JsonObject entry = new JsonObject();
            entry.addProperty("id", hClass.getId());
            entry.addProperty("name", WebTexts.plain(hClass.getDisplayName(), locale));
            entry.addProperty("description", hClass.getDescription() == null ? "" : WebTexts.plain(hClass.getDescription(), locale));
            JsonArray stats = new JsonArray();
            hClass.getAttributeCurves().entrySet().stream()
                    .sorted(Comparator.comparing(curve -> curve.getKey().getKey().getKey()))
                    .forEach(curve -> {
                        JsonObject stat = stat(curve.getKey().getKey().toString());
                        JsonArray levels = new JsonArray();
                        for (int level = 1; level <= LevelUtil.MAX_CHARACTER_LEVEL; level++) {
                            levels.add(round(curve.getValue().valueAt(level)));
                        }
                        stat.add("levels", levels);
                        stats.add(stat);
                    });
            entry.add("stats", stats);
            JsonArray disciplines = new JsonArray();
            hClass.getTraitlines().stream()
                    .sorted(Comparator.comparingInt(Traitline::getInitialLevelRequirement).thenComparing(Traitline::getId))
                    .forEach(discipline -> disciplines.add(discipline(discipline)));
            entry.add("disciplines", disciplines);
            json.add(entry);
        });
        return json;
    }

    private JsonObject discipline(Traitline discipline) {
        JsonObject json = profiles.discipline(discipline);
        json.addProperty("level", Math.max(1, discipline.getInitialLevelRequirement()));
        JsonArray style = new JsonArray();
        discipline.getStringList("attackModifierDescription." + language).forEach(line -> style.add(WebTexts.plain(line)));
        json.add("style", style);
        json.add("weapons", texts(discipline.getWeaponTags()));
        json.add("armor", texts(discipline.getArmorTags()));
        json.add("skills", profiles.skills(discipline, LevelUtil.MAX_CHARACTER_LEVEL));
        JsonArray slots = new JsonArray();
        for (TraitSlot slot : TraitSlot.values()) {
            Traitline.SlotOptions options = discipline.getTraitSlots().get(slot);
            if (options == null) continue;
            JsonObject entry = new JsonObject();
            entry.addProperty("name", slot.label(language.equals("de")));
            entry.addProperty("level", options.level());
            JsonArray traits = new JsonArray();
            for (TraitData trait : options.traits()) {
                traits.add(profiles.described(trait, trait.getId()));
            }
            entry.add("options", traits);
            slots.add(entry);
        }
        json.add("traits", slots);
        return json;
    }

    /* Items */

    /** The items of Erethon itself, with everything they can roll. */
    @NotNull JsonArray items(@NotNull Collection<HItem> library) {
        Map<String, JsonArray> crafted = new HashMap<>();
        for (HJob job : hephaestus.getJobManager().getAllJobs()) {
            for (JobRecipe recipe : hephaestus.getRecipeManager().getRecipesForJob(job.getId())) {
                RecipeResult result = recipe.getDisplayResult();
                if (result == null) continue;
                JsonObject source = new JsonObject();
                source.addProperty("job", job.getId());
                source.addProperty("name", name(job));
                source.addProperty("level", recipe.getRequiredLevel());
                crafted.computeIfAbsent(result.getItemId(), key -> new JsonArray()).add(source);
            }
        }
        JsonArray json = new JsonArray();
        library.stream().filter(item -> !item.isVanilla() && !isDraft(item)).sorted(Comparator.comparing(item -> item.getKey().toString())).forEach(item -> {
            String id = item.getKey().toString();
            JsonObject entry = items.item(id, 1, 0, null);
            if (entry.get("name").getAsString().equals(id)) return; // nobody named it yet
            entry.add("tags", texts(item.getTags()));
            entry.add("crafted", crafted.getOrDefault(id, new JsonArray()));
            random(item, entry);
            entry.add("stats", stats(item));
            if (item.getOrbColor() != null) {
                JsonObject orb = new JsonObject();
                orb.addProperty("id", item.getOrbColor().name().toLowerCase(Locale.ROOT));
                orb.addProperty("name", WebTexts.plain(item.getOrbColor().displayComponent(), locale));
                orb.addProperty("color", item.getOrbColor().getTextColor().asHexString());
                entry.add("orb", orb);
            }
            json.add(entry);
        });
        return json;
    }

    private static boolean isDraft(HItem item) {
        String path = item.getKey().getPath();
        return !item.getKey().getNamespace().equals("erethon") || path.contains("test") || path.contains("debug");
    }

    /** The levels and rarities that drops of an item can have. Only its file knows them. */
    private void random(HItem item, JsonObject json) {
        json.add("levels", null);
        Set<HRarity> rarities = EnumSet.noneOf(HRarity.class);
        if (item.getOriginalFile() != null && item.getOriginalFile().isFile()) {
            YamlConfiguration file = YamlConfiguration.loadConfiguration(item.getOriginalFile());
            List<Integer> levels = new ArrayList<>();
            ConfigurationSection weights = file.getConfigurationSection("random.level");
            if (weights != null) {
                weights.getKeys(false).stream().filter(key -> key.matches("\\d{1,4}")).map(Integer::valueOf).forEach(levels::add);
            }
            for (Map<?, ?> range : file.getMapList("random.level")) {
                if (range.get("min") instanceof Number min) levels.add(min.intValue());
                if (range.get("max") instanceof Number max) levels.add(max.intValue());
            }
            if (!levels.isEmpty()) {
                JsonArray range = new JsonArray();
                range.add(levels.stream().min(Integer::compare).get());
                range.add(levels.stream().max(Integer::compare).get());
                json.add("levels", range);
            }
            ConfigurationSection perLevel = file.getConfigurationSection("random.rarity");
            if (perLevel != null) {
                for (String level : perLevel.getKeys(false)) {
                    ConfigurationSection names = perLevel.getConfigurationSection(level);
                    if (names == null) continue;
                    for (HRarity rarity : HRarity.values()) {
                        if (names.getKeys(false).stream().anyMatch(rarity.name()::equalsIgnoreCase)) rarities.add(rarity);
                    }
                }
            }
        }
        JsonArray names = new JsonArray();
        for (HRarity rarity : rarities) {
            JsonObject entry = new JsonObject();
            entry.addProperty("id", rarity.name().toLowerCase(Locale.ROOT));
            entry.addProperty("name", WebTexts.plain(Component.translatable(rarity.getTranslationKey()), locale));
            entry.addProperty("color", rarity.getColor().asHexString());
            names.add(entry);
        }
        json.add("rarities", names);
    }

    /** The attributes an item gives, and for an orb those of its upgrade. */
    private JsonArray stats(HItem item) {
        Map<String, double[]> ranges = new TreeMap<>();
        item.getBaseAttributeDefinitions().forEach((attribute, levels) -> widen(ranges, attribute, levels));
        if (item.getGrantedUpgradeId() != null
                && hephaestus.getLibrary().getUpgrade(item.getGrantedUpgradeId()) instanceof HAttributeModifyingUpgrade upgrade) {
            upgrade.getAttributeDefinition().forEach((attribute, levels) ->
                    attribute.unwrapKey().ifPresent(key -> widen(ranges, key.identifier().toString(), levels)));
        }
        JsonArray json = new JsonArray();
        ranges.forEach((attribute, range) -> {
            JsonObject stat = stat(attribute);
            stat.addProperty("min", round(range[0]));
            stat.addProperty("max", round(range[1]));
            json.add(stat);
        });
        return json;
    }

    private static void widen(Map<String, double[]> ranges, String attribute, Map<Integer, Map<double[], Integer>> levels) {
        levels.values().stream().flatMap(rolls -> rolls.keySet().stream()).filter(roll -> roll.length >= 2)
                .forEach(roll -> ranges.merge(attribute, new double[]{roll[0], roll[1]},
                        (a, b) -> new double[]{Math.min(a[0], b[0]), Math.max(a[1], b[1])}));
    }

    @NotNull JsonObject stat(@NotNull String attribute) {
        String id = attribute.replaceFirst("^minecraft:", "").replace('.', '_').toLowerCase(Locale.ROOT);
        JsonObject json = new JsonObject();
        json.addProperty("id", id);
        json.addProperty("name", WebTexts.plain(Component.translatable("hephaestus.attribute." + id + ".name", BuildSitePanel.label(id)), locale));
        return json;
    }

    /* Jobs */

    /** Players find recipes by trying out ingredients, so only those that everybody knows tell theirs. */
    @NotNull JsonArray jobs() {
        JsonArray json = new JsonArray();
        hephaestus.getJobManager().getAllJobs().stream().sorted(Comparator.comparing(this::name)).forEach(job -> {
            JsonObject entry = new JsonObject();
            entry.addProperty("id", job.getId());
            entry.addProperty("name", name(job));
            entry.addProperty("description", job.getDescriptionTranslations().getOrDefault(language, job.getDescription()));
            entry.addProperty("maxLevel", job.getMaxLevel());
            JsonArray recipes = new JsonArray();
            hephaestus.getRecipeManager().getRecipesForJob(job.getId()).stream()
                    .sorted(Comparator.comparingInt(JobRecipe::getRequiredLevel).thenComparing(JobRecipe::getId))
                    .forEach(recipe -> {
                        JsonObject known = items.recipe(recipe, 0);
                        known.addProperty("secret", recipe.isDiscoverable());
                        if (recipe.isDiscoverable()) known.add("ingredients", new JsonArray());
                        recipes.add(known);
                    });
            entry.add("recipes", recipes);
            json.add(entry);
        });
        return json;
    }

    private String name(HJob job) {
        return job.getNameTranslations().getOrDefault(language, job.getId());
    }

    /* Buildings */

    /** The buildings of the menu in the game that have a name already. */
    @NotNull JsonArray buildings() {
        Map<String, String> names = new LinkedHashMap<>();
        for (Building building : plugin.getBuildingManager().getBuildings()) {
            String key = "factions.building.buildings." + building.getId() + ".name";
            String name = WebTexts.plain(Component.translatable(key, ""), locale);
            if (building.isShownInBuildingMenu() && !name.isBlank() && !name.equals(key)) names.put(building.getId(), name);
        }
        JsonArray json = new JsonArray();
        plugin.getBuildingManager().getBuildings().stream().filter(building -> names.containsKey(building.getId()))
                .sorted(Comparator.comparing(building -> names.get(building.getId()))).forEach(building -> json.add(building(building, names)));
        return json;
    }

    private JsonObject building(Building building, Map<String, String> names) {
        JsonObject json = new JsonObject();
        json.addProperty("id", building.getId());
        json.addProperty("name", names.get(building.getId()));
        List<String> description = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            String key = "factions.building.buildings." + building.getId() + ".description." + i;
            String line = WebTexts.plain(Component.translatable(key, ""), locale);
            if (!line.isBlank() && !line.equals(key)) description.add(line);
        }
        json.addProperty("description", description.isEmpty() ? null : String.join(" ", description));
        json.addProperty("unique", building.isUnique());
        json.addProperty("war", building.isWarBuilding());
        json.addProperty("core", building.isCoreRequired());

        JsonArray required = new JsonArray();
        new TreeMap<>(building.getRequiredBuildings()).forEach((id, amount) -> {
            // Something without a name cannot be explained, but leaving it out would be wrong as well.
            JsonObject entry = amount(names.getOrDefault(id, BuildSitePanel.label(id)), amount);
            entry.addProperty("id", names.containsKey(id) ? id : null);
            required.add(entry);
        });
        json.add("requires", required);
        JsonArray blocks = new JsonArray();
        for (BlockRequirement block : building.getBlockRequirements()) {
            JsonObject entry;
            if (block.getMaterial() != null) {
                entry = amount(WebTexts.plain(Component.translatable(block.getMaterial().translationKey()), locale), block.getAmount());
                entry.addProperty("translate", block.getMaterial().translationKey());
            } else {
                String tag = block.getTag().getName();
                entry = amount(WebTexts.plain(Component.translatable("factions.building.tag." + tag.toLowerCase(Locale.ROOT), BuildSitePanel.label(tag)), locale), block.getAmount());
            }
            blocks.add(entry);
        }
        json.add("blocks", blocks);
        JsonArray cost = new JsonArray();
        new TreeMap<>(building.getUnlockCost()).forEach((resource, amount) -> cost.add(amount(resource, amount)));
        json.add("cost", cost);
        JsonObject population = new JsonObject();
        new TreeMap<>(building.getRequiredPopulation()).forEach((level, amount) -> population.addProperty(level.name().toLowerCase(Locale.ROOT), amount));
        json.add("population", population);
        json.add("regions", texts(building.getRequiredRegionTypes().stream().map(type -> type.name().toLowerCase(Locale.ROOT)).toList()));
        String upgrade = building.getUpgradeConfig() == null ? null : building.getUpgradeConfig().targetBuildingId();
        if (upgrade != null && names.containsKey(upgrade)) {
            JsonObject entry = new JsonObject();
            entry.addProperty("id", upgrade);
            entry.addProperty("name", names.get(upgrade));
            json.add("upgrade", entry);
        }
        effects(building, json);
        return json;
    }

    private void effects(Building building, JsonObject json) {
        JsonArray produces = new JsonArray();
        JsonArray consumes = new JsonArray();
        JsonObject houses = new JsonObject();
        JsonObject happiness = new JsonObject();
        for (BuildingEffectData effect : building.getEffects()) {
            switch (effect.getId()) {
                case "ResourceProduction" -> resources(effect, "production", produces, true);
                // How much it is depends on the blocks and creatures around the building.
                case "BlockDependentResourceProduction", "EntityDependentResourceProduction" -> resources(effect, "production", produces, false);
                case "ResourceConsumption" -> resources(effect, "consumption", consumes, true);
                case "AddHousing" -> houses.addProperty(effect.getString("level", "PEASANT").toLowerCase(Locale.ROOT), effect.getInt("amount", 0));
                case "AddHappiness" -> {
                    ConfigurationSection levels = effect.getConfig().getConfigurationSection("levels");
                    if (levels != null) levels.getKeys(false).forEach(level -> happiness.addProperty(level.toLowerCase(Locale.ROOT), levels.getDouble(level)));
                }
                default -> {
                }
            }
        }
        json.add("produces", produces);
        json.add("consumes", consumes);
        json.add("houses", houses);
        json.add("happiness", happiness);
    }

    private void resources(BuildingEffectData effect, String part, JsonArray target, boolean fixed) {
        ConfigurationSection section = effect.getConfig().getConfigurationSection(part);
        if (section == null) return;
        for (String key : section.getKeys(false)) {
            Resource resource = Resource.getById(key);
            if (resource != null) target.add(amount(resource, fixed ? section.getInt(key) : null));
        }
    }

    private JsonObject amount(Resource resource, @Nullable Integer amount) {
        JsonObject json = amount(WebTexts.plain(resource.displayName(), locale), amount);
        json.addProperty("id", resource.getId());
        return json;
    }

    private static JsonObject amount(String name, @Nullable Integer amount) {
        JsonObject json = new JsonObject();
        json.addProperty("name", name);
        json.addProperty("amount", amount);
        return json;
    }

    /* Masteries */

    @NotNull JsonArray masteries() {
        MasteryConfig config = hecate.getMasteryManager().getConfig();
        JsonArray json = new JsonArray();
        if (!config.enabled()) return json;
        for (MasteryConfig.Mastery mastery : config.masteries().values()) {
            if (mastery.hidden()) continue;
            JsonObject entry = profiles.mastery(config, mastery);
            JsonArray requires = new JsonArray();
            mastery.requires().stream().map(config.masteries()::get).filter(needed -> needed != null && !needed.hidden())
                    .forEach(needed -> requires.add(needed.name().get(locale)));
            entry.add("requires", requires);
            json.add(entry);
        }
        return json;
    }

    /* Tools */

    static @NotNull JsonArray texts(@NotNull Collection<String> texts) {
        JsonArray json = new JsonArray();
        texts.stream().sorted().forEach(json::add);
        return json;
    }

    static double round(double value) {
        return Math.round(value * 100) / 100.0;
    }
}

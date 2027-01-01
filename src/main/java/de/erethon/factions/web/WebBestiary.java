package de.erethon.factions.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.magmaguy.freeminecraftmodels.Daedalus;
import com.magmaguy.freeminecraftmodels.dataconverter.FileModelConverter;
import com.magmaguy.freeminecraftmodels.utils.StringToResourcePackFilename;
import de.erethon.aether.Aether;
import de.erethon.aether.combat.MobAttributeCurve;
import de.erethon.aether.combat.MobAttributeRange;
import de.erethon.aether.combat.MobLevelInfo;
import de.erethon.aether.creature.ModelledMob;
import de.erethon.aether.creature.NPCData;
import de.erethon.aether.creature.Skin;
import de.erethon.aether.creature.boss.AlgatusBoss;
import de.erethon.aether.creature.boss.BroodmotherBoss;
import de.erethon.aether.creature.boss.GildedBoss;
import de.erethon.aether.creature.boss.GildedHand;
import de.erethon.aether.creature.boss.TwinsBoss;
import de.erethon.aether.spawning.AESpawner;
import de.erethon.ariadne.Ariadne;
import de.erethon.ariadne.dungeon.Attack;
import de.erethon.ariadne.dungeon.Dungeon;
import de.erethon.ariadne.dungeon.Extras;
import de.erethon.ariadne.dungeon.Role;
import de.erethon.ariadne.enter.Gates;
import de.erethon.ariadne.generate.BuiltChamber;
import de.erethon.ariadne.generate.ChamberKind;
import de.erethon.factions.Factions;
import de.erethon.factions.building.BuildSitePanel;
import de.erethon.factions.region.Region;
import de.erethon.hephaestus.items.HItem;
import de.erethon.spellbook.api.SpellData;
import net.kyori.adventure.text.Component;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.craftbukkit.attribute.CraftAttribute;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * The creatures of Aether and the dungeons of Ariadne. Unlike the rest of the codex this tells what players are meant to
 * find out on their own, so the website only shows it to the team.
 * Only for the main thread if nothing else is said, and only while the plugin that is asked for is there.
 */
final class WebBestiary {

    private static final String BOSS = "boss";
    private static final String MODEL = ".bbmodel";
    /** When a creature uses a spell, as in its file. */
    private static final List<String> TRIGGERS = List.of("onTarget", "onAttack", "onTimer", "onDamaged", "onDeath");

    /**
     * The models of bosses that change their body during the fight, in the order in which they appear, after the one in their
     * file. Aether only knows them in its code, where changeForm in ActionBoss is called.
     */
    private static final Map<Class<?>, List<String>> LATER_MODELS = Map.of(
            GildedBoss.class, List.of("gilded_rift", "gilded_sun"),
            AlgatusBoss.class, List.of("skarul"),
            TwinsBoss.class, List.of("twin_iva"),
            BroodmotherBoss.class, List.of("broodmother_spent"));

    private final Locale locale;
    private final WebCodex codex;
    private final WebItems items;
    private final WebProfiles profiles;

    WebBestiary(@NotNull Locale locale, @NotNull WebIcons icons) {
        this.locale = locale;
        this.codex = new WebCodex(locale, icons);
        this.items = new WebItems(locale, icons);
        this.profiles = new WebProfiles(locale, icons);
    }

    /* Creatures */

    /** Everything that can be fought. People to talk to and trade with cannot be hurt. */
    @NotNull JsonArray mobs() {
        Map<String, Places> places = places();
        JsonArray json = new JsonArray();
        Aether.getInstance().getCreatureManager().getCreatures().stream()
                .filter(data -> data.isValid() && !data.isInvulnerable() && !data.isInvulnerableToPlayers() && !isDraft(data.getID()))
                .sorted(Comparator.comparing(NPCData::getID))
                .forEach(data -> json.add(mob(data, places.getOrDefault(key(data.getID()), new Places()))));
        return json;
    }

    private JsonObject mob(NPCData data, Places places) {
        JsonObject json = new JsonObject();
        json.addProperty("id", data.getID());
        json.addProperty("name", name(data));
        json.addProperty("rank", rank(data));
        // The hands share the rank of the one they belong to
        json.addProperty("boss", BOSS.equals(rank(data)) && data.getEntityClass() != GildedHand.class);
        json.addProperty("team", data.getFaction());
        json.addProperty("hostile", data.isHostile());
        json.addProperty("ranged", data.isRanged());
        json.addProperty("weakness", data.getWeakness() == null ? null : data.getWeakness().name().toLowerCase(Locale.ROOT));

        json.addProperty("model", model(data));
        json.add("laterModels", WebCodex.texts(LATER_MODELS.getOrDefault(data.getEntityClass(), List.of()).stream().filter(WebBestiary::hasModel).toList()));
        json.add("skins", skins(data));
        json.add("equipment", equipment(data));

        int[] levels = levels(data);
        JsonArray range = new JsonArray();
        range.add(levels[0]);
        range.add(levels[1]);
        json.add("levels", range);
        json.add("stats", stats(data, levels));
        json.add("spells", spells(data));
        json.add("loot", loot(data, levels));

        json.add("biomes", WebCodex.texts(places.biomes));
        json.add("caves", WebCodex.texts(places.caves));
        JsonArray regions = new JsonArray();
        places.regions.forEach((name, region) -> regions.add(region(name, region)));
        json.add("regions", regions);
        return json;
    }

    private String name(NPCData data) {
        String name = WebTexts.plain(data.getDisplayName(), locale);
        return name.startsWith("aether.entity.") ? BuildSitePanel.label(data.getID()) : name;
    }

    private static String rank(NPCData data) {
        String rank = data.getRank();
        return rank == null || rank.isBlank() ? Aether.getInstance().getMobRanks().defaultRank() : rank.toLowerCase(Locale.ROOT);
    }

    private static boolean isDraft(String id) {
        String name = key(id);
        return name.contains("test") || name.contains("debug");
    }

    private static String key(String id) {
        return id.toLowerCase(Locale.ROOT);
    }

    /** Lowest and highest level it appears with on its own. Spawners and dungeons can choose others. */
    private static int[] levels(NPCData data) {
        if (data.getCfg().getInt("level") > 0) return new int[]{data.getCfg().getInt("level"), data.getCfg().getInt("level")};
        ConfigurationSection section = data.getCfg().getConfigurationSection("leveling");
        List<Integer> levels = section == null ? List.of()
                : section.getKeys(false).stream().filter(level -> level.matches("\\d{1,3}")).map(Integer::valueOf).sorted().toList();
        return levels.isEmpty() ? new int[]{1, 1} : new int[]{levels.getFirst(), levels.getLast()};
    }

    /** For each attribute the range on every level. */
    private JsonArray stats(NPCData data, int[] levels) {
        Map<Holder<Attribute>, JsonArray> values = new LinkedHashMap<>();
        for (int level = levels[0]; level <= levels[1]; level++) {
            for (Map.Entry<Holder<Attribute>, double[]> entry : attributes(data, level, false).entrySet()) {
                JsonArray range = new JsonArray();
                range.add(WebCodex.round(entry.getValue()[0]));
                range.add(WebCodex.round(entry.getValue()[1]));
                values.computeIfAbsent(entry.getKey(), key -> new JsonArray()).add(range);
            }
        }
        JsonArray json = new JsonArray();
        values.entrySet().stream().sorted(Comparator.comparing(entry -> entry.getKey().getRegisteredName())).forEach(entry -> {
            JsonObject stat = codex.stat(entry.getKey().getRegisteredName());
            stat.add("levels", entry.getValue());
            json.add(stat);
        });
        return json;
    }

    /**
     * What a creature of this level has when it spawns, the same as applySpawnAttributes in AetherBaseMob.
     * Only the attributes that decide a fight, which are those with a curve.
     *
     * @param chosen whether something else than the creature decided on the level
     */
    private static Map<Holder<Attribute>, double[]> attributes(NPCData data, int level, boolean chosen) {
        Aether aether = Aether.getInstance();
        Map<Holder<Attribute>, MobAttributeCurve> curves = aether.getMobAttributeCurves();
        boolean curved = data.usesAttributeCurves(chosen, curves.keySet());
        Map<Holder<Attribute>, double[]> ranges = new HashMap<>();
        Set<Holder<Attribute>> wanted = new HashSet<>(curves.keySet());
        wanted.add(Attributes.MAX_HEALTH);
        for (Holder<Attribute> attribute : wanted) {
            MobAttributeCurve curve = curved ? curves.get(attribute) : null;
            double base = curve == null ? data.getAttribute(attribute)
                    : curve.valueAt(level) * aether.getMobRanks().multiplier(data.getRank(), attribute) + data.getConfiguredAttribute(attribute);
            ranges.put(attribute, new double[]{base, base});
        }
        MobLevelInfo info = data.getCompositeLevelInfoForLevel(level);
        if (info == null) return ranges;
        for (MobAttributeRange bonus : info.baseAttributeBonus().values()) {
            Holder<Attribute> attribute = CraftAttribute.bukkitToMinecraftHolder(bonus.attribute());
            // On top of a curve, but instead of everything else
            ranges.computeIfPresent(attribute, (key, range) -> curved && curves.containsKey(key)
                    ? new double[]{range[0] + bonus.min(), range[1] + bonus.max()} : new double[]{bonus.min(), bonus.max()});
        }
        return ranges;
    }

    /* What they look like */

    /** The model of Daedalus that {@link #model(String)} gives, or null if it looks like something from Minecraft. */
    private static @Nullable String model(NPCData data) {
        String id = data.getCfg().getString("modelId");
        return id != null && ModelledMob.class.isAssignableFrom(data.getEntityClass()) && hasModel(id) ? id : null;
    }

    private static boolean hasModel(String id) {
        return FileModelConverter.getFileModelConverter(id) != null;
    }

    /** The pictures that somebody who looks like a player can have. One that Aether has not loaded yet is missing until then. */
    private static JsonArray skins(NPCData data) {
        JsonArray json = new JsonArray();
        // Aether shows players as mannequins
        if (data.getDisplayType() != EntityTypes.MANNEQUIN) return json;
        List<String> links = data.getCfg().getStringList("skins");
        for (String link : links.isEmpty() ? Collections.singletonList(data.getSkinLink()) : links) {
            Skin skin = Aether.getInstance().getSkinCache().get(link);
            if (skin == null) continue;
            JsonObject textures = JsonParser.parseString(new String(Base64.getMimeDecoder().decode(skin.texture()), StandardCharsets.UTF_8)).getAsJsonObject();
            json.add(textures.getAsJsonObject("textures").getAsJsonObject("SKIN").get("url").getAsString().replaceFirst("^http:", "https:"));
        }
        return json;
    }

    private JsonArray equipment(NPCData data) {
        JsonArray json = new JsonArray();
        for (HItem item : Arrays.asList(data.getMainHand(), data.getOffHand(), data.getHelmet(), data.getChest(), data.getLeggings(), data.getBoots())) {
            if (item != null && !item.getKey().getPath().equals("air")) json.add(items.item(item.getKey().toString(), 1, 0, null));
        }
        return json;
    }

    /**
     * A model of Daedalus as Blockbench wrote it, without all animations but the one for standing still.
     * Reads a file, so not for the main thread.
     *
     * @return null if there is none
     */
    static @Nullable JsonObject model(@NotNull String id) throws IOException {
        Path folder = JavaPlugin.getPlugin(Daedalus.class).getDataFolder().toPath().resolve("models");
        List<Path> files;
        try (Stream<Path> all = Files.walk(folder)) {
            files = all.filter(file -> file.getFileName().toString().endsWith(MODEL))
                    .filter(file -> StringToResourcePackFilename.convert(file.getFileName().toString().replace(MODEL, "")).equals(id)).sorted().toList();
        }
        if (files.isEmpty()) return null;
        JsonObject model;
        try (Reader reader = Files.newBufferedReader(files.getLast())) {
            model = JsonParser.parseReader(reader).getAsJsonObject();
        }
        JsonObject json = new JsonObject();
        for (String part : List.of("meta", "resolution", "elements", "groups", "outliner", "textures")) json.add(part, model.get(part));
        JsonArray animations = new JsonArray();
        if (model.get("animations") instanceof JsonArray all) {
            all.asList().stream().filter(animation -> "idle".equals(animation.getAsJsonObject().get("name").getAsString())).forEach(animations::add);
        }
        json.add("animations", animations);
        return json;
    }

    private JsonArray spells(NPCData data) {
        JsonArray json = new JsonArray();
        for (String trigger : TRIGGERS) {
            ConfigurationSection section = data.getCfg().getConfigurationSection("spells." + trigger);
            if (section == null) continue;
            for (String id : section.getKeys(false)) {
                SpellData spell = spell(id);
                if (spell == null) continue;
                JsonObject entry = profiles.described(spell, spell.getId());
                entry.addProperty("when", trigger.substring(2).toLowerCase(Locale.ROOT));
                entry.addProperty("chance", section.getDouble(id + ".chance"));
                json.add(entry);
            }
        }
        return json;
    }

    private static @Nullable SpellData spell(String id) {
        return Bukkit.getServer().getSpellbookAPI().getLibrary().getSpellByID(id);
    }

    /* Loot */

    private static final class Drop {
        double least = 100;
        double most;
        int from = Integer.MAX_VALUE;
        int to;
    }

    /** What somebody gets who defeats it alone, with the levels at which it has it. */
    private JsonArray loot(NPCData data, int[] levels) {
        Map<String, Drop> drops = new TreeMap<>();
        for (int level = levels[0]; level <= levels[1]; level++) {
            MobLevelInfo info = data.getCompositeLevelInfoForLevel(level);
            Map<String, Double> missed = new HashMap<>();
            if (info != null && info.loot() != null) {
                info.loot().lootItems().forEach(entry -> miss(missed, entry.item().getKey().toString(), entry.chance()));
            } else {
                data.getLoot().forEach((item, chance) -> miss(missed, item.getKey().toString(), chance));
            }
            for (Map.Entry<String, Double> entry : missed.entrySet()) {
                double chance = (1 - entry.getValue()) * 100;
                Drop drop = drops.computeIfAbsent(entry.getKey(), key -> new Drop());
                drop.least = Math.min(drop.least, chance);
                drop.most = Math.max(drop.most, chance);
                drop.from = Math.min(drop.from, level);
                drop.to = level;
            }
        }
        JsonArray json = new JsonArray();
        drops.entrySet().stream().sorted(Comparator.comparingDouble(entry -> -entry.getValue().most)).forEach(entry -> {
            Drop drop = entry.getValue();
            JsonObject item = items.item(entry.getKey(), 1, 0, null);
            item.add("chance", pair(WebCodex.round(drop.least), WebCodex.round(drop.most)));
            item.add("levels", pair(drop.from, drop.to));
            json.add(item);
        });
        return json;
    }

    /** An item that is there twice is rolled twice. */
    private static void miss(Map<String, Double> missed, String item, double chance) {
        missed.merge(item, 1 - Math.clamp(chance / 100, 0, 1), (a, b) -> a * b);
    }

    private static JsonArray pair(Number first, Number second) {
        JsonArray json = new JsonArray();
        json.add(first);
        json.add(second);
        return json;
    }

    /* Where they live */

    private static final class Places {
        private final Set<String> biomes = new TreeSet<>();
        private final Set<String> caves = new TreeSet<>();
        private final Map<String, Region> regions = new TreeMap<>();
    }

    /** From the natural spawns and the spawners. Events of QuestsXL and dungeons bring creatures of their own. */
    private static Map<String, Places> places() {
        Aether aether = Aether.getInstance();
        Map<String, Places> places = new HashMap<>();
        YamlConfiguration spawns = YamlConfiguration.loadConfiguration(new File(aether.getDataFolder(), "mob-spawns.yml"));
        each(spawns, "biomes", (biome, section, mob) -> {
            Places place = places.computeIfAbsent(key(mob), key -> new Places());
            (section.getBoolean("underground") ? place.caves : place.biomes).add(biome);
        });
        each(spawns, "regions", (name, section, mob) -> places.computeIfAbsent(key(mob), key -> new Places()).regions
                .put(name, Factions.get().getRegionManager().getRegionByName(name)));
        for (AESpawner spawner : aether.getSpawnerManager().getConfiguredSpawners()) {
            Location center = spawner.getCenterLocation();
            if (isDraft(spawner.getId()) || center == null || center.getWorld() == null) continue;
            Region region = Factions.get().getRegionManager().getRegionByLocation(center);
            if (region == null) continue;
            for (String mob : spawner.getEntityIDs()) {
                places.computeIfAbsent(key(mob), key -> new Places()).regions.put(region.getName(), region);
            }
        }
        return places;
    }

    private interface Spawn {
        void add(String place, ConfigurationSection section, String mob);
    }

    private static void each(ConfigurationSection config, String kind, Spawn spawn) {
        ConfigurationSection all = config.getConfigurationSection(kind);
        if (all == null) return;
        for (String place : all.getKeys(false)) {
            ConfigurationSection mobs = all.getConfigurationSection(place + ".mobs");
            if (mobs != null) mobs.getKeys(false).forEach(mob -> spawn.add(place, all.getConfigurationSection(place), mob));
        }
    }

    private static JsonObject region(String name, @Nullable Region region) {
        JsonObject json = new JsonObject();
        json.addProperty("id", region == null ? null : region.getId());
        json.addProperty("name", WebFactions.spaced(region == null ? name : region.getName()));
        return json;
    }

    /* Dungeons */

    @NotNull JsonArray dungeons() {
        Ariadne ariadne = JavaPlugin.getPlugin(Ariadne.class);
        JsonArray json = new JsonArray();
        ariadne.dungeons().values().stream().sorted(Comparator.comparingInt((Dungeon dungeon) -> dungeon.extras().minLevel()).thenComparing(Dungeon::id))
                .forEach(dungeon -> json.add(dungeon(ariadne, dungeon)));
        return json;
    }

    private JsonObject dungeon(Ariadne ariadne, Dungeon dungeon) {
        Extras extras = dungeon.extras();
        JsonObject json = new JsonObject();
        json.addProperty("id", dungeon.id());
        json.addProperty("name", dungeon.displayName(locale));
        json.addProperty("raid", dungeon.isRaid());
        json.addProperty("minLevel", extras.minLevel());
        json.addProperty("level", dungeon.level());
        json.addProperty("itemLevel", dungeon.itemLevel());
        json.addProperty("maxPlayers", dungeon.maxPlayers());
        json.addProperty("chambers", dungeon.chambers());
        json.add("route", route(ariadne, dungeon));

        Set<Role> roles = roles(ariadne, dungeon);
        JsonArray floors = new JsonArray();
        for (int floor = 0; floor < dungeon.floors(); floor++) {
            Dungeon here = dungeon.onFloor(floor);
            JsonObject entry = new JsonObject();
            entry.addProperty("atOnce", here.enemiesAtOnce(floor, here.fullGroup()));
            JsonArray enemies = new JsonArray();
            here.creatures().forEach((role, creatures) -> {
                if (roles.contains(role)) creatures.forEach(creature -> enemies.add(enemy(here, role, creature)));
            });
            entry.add("enemies", enemies);
            floors.add(entry);
        }
        json.add("floors", floors);

        JsonArray challenges = new JsonArray();
        for (int level = 1; level <= extras.challenge().levels(); level++) {
            challenges.add(named(String.valueOf(level), "ariadne.level." + level, ".rules"));
        }
        json.add("challenges", challenges);
        JsonArray oaths = new JsonArray();
        extras.challenge().oaths().forEach(oath -> {
            JsonObject entry = named(oath.id(), oath.key(), ".text");
            entry.addProperty("points", oath.points);
            oaths.add(entry);
        });
        json.add("oaths", oaths);
        JsonArray twists = new JsonArray();
        if (extras.twists().chance() > 0) extras.twists().allowed().forEach(twist -> twists.add(named(twist.id(), twist.key(), null)));
        json.add("twists", twists);
        JsonArray trials = new JsonArray();
        if (!dungeon.isRaid() && extras.doors().trials() > 0) extras.trials().forEach(trial -> trials.add(named(trial.id(), trial.key(), ".hint")));
        json.add("trials", trials);
        json.add("hazards", WebCodex.texts(extras.hazards().chance() == 0 ? List.of()
                : extras.hazards().allowed().stream().map(hazard -> hazard.name().toLowerCase(Locale.ROOT)).toList()));
        json.addProperty("shop", extras.shop().isOpen());
        json.addProperty("secrets", extras.secrets());
        json.add("rewards", rewards(extras.payout()));

        JsonArray entrances = new JsonArray();
        for (Gates.Entrance entrance : ariadne.gates().entrances()) {
            if (!entrance.dungeon().id().equals(dungeon.id())) continue;
            Region region = Factions.get().getRegionManager().getRegionByLocation(entrance.place());
            JsonObject entry = new JsonObject();
            entry.addProperty("x", entrance.place().getBlockX());
            entry.addProperty("z", entrance.place().getBlockZ());
            entry.addProperty("region", region == null ? null : WebFactions.spaced(region.getName()));
            entrances.add(entry);
        }
        json.add("entrances", entrances);
        return json;
    }

    /** The kinds of the chambers of a raid in their order. Other dungeons are different every time. */
    private static JsonArray route(Ariadne ariadne, Dungeon dungeon) {
        JsonArray json = new JsonArray();
        kinds(ariadne, dungeon).forEach(kind -> json.add(kind.name().toLowerCase(Locale.ROOT)));
        return json;
    }

    private static List<ChamberKind> kinds(Ariadne ariadne, Dungeon dungeon) {
        List<ChamberKind> kinds = new ArrayList<>();
        for (String name : dungeon.extras().raid()) {
            BuiltChamber chamber = ariadne.chambers().all().get(name);
            if (chamber != null) kinds.add(chamber.kind());
        }
        return kinds;
    }

    /** Every dungeon has to name a swarm, also a raid in which it never comes. */
    private static Set<Role> roles(Ariadne ariadne, Dungeon dungeon) {
        Set<Role> roles = EnumSet.allOf(Role.class);
        List<ChamberKind> kinds = kinds(ariadne, dungeon);
        if (kinds.isEmpty()) return roles;
        if (!kinds.contains(ChamberKind.ELITE)) roles.remove(Role.ELITE);
        if (kinds.stream().allMatch(kind -> kind == ChamberKind.GUARDIAN)) roles.retainAll(EnumSet.of(Role.GUARDIAN));
        return roles;
    }

    private JsonObject enemy(Dungeon dungeon, Role role, Dungeon.Creature creature) {
        JsonObject json = new JsonObject();
        json.addProperty("role", role.key());
        json.addProperty("id", creature.id());
        // Asking the manager for one that is missing would log it
        NPCData data = Aether.getInstance().getCreatureManager().getCreatures().stream()
                .filter(other -> other.getID().equalsIgnoreCase(creature.id())).findFirst().orElse(null);
        json.addProperty("name", data == null ? BuildSitePanel.label(creature.id()) : name(data));
        JsonArray health = new JsonArray();
        if (data != null) {
            double[] range = attributes(data, dungeon.level(), true).get(Attributes.MAX_HEALTH);
            // The same as in HordeDirector of Ariadne
            for (int players = 1; players <= dungeon.maxPlayers(); players++) {
                double factor = switch (role) {
                    case GUARDIAN -> dungeon.guardianHealth(creature, players);
                    case ELITE -> dungeon.strongHealth(creature, players);
                    default -> creature.health() * dungeon.strength(players);
                };
                health.add(Math.round((range[0] + range[1]) / 2 * factor));
            }
        }
        json.add("health", health);
        JsonArray attacks = new JsonArray();
        for (Attack attack : creature.attacks()) {
            JsonObject entry;
            if (attack.pattern() != null) {
                entry = new JsonObject();
                entry.addProperty("pattern", attack.pattern().name().toLowerCase(Locale.ROOT));
            } else {
                SpellData spell = spell(attack.spell());
                if (spell == null) continue;
                entry = profiles.described(spell, spell.getId());
            }
            entry.addProperty("from", attack.from());
            attacks.add(entry);
        }
        json.add("attacks", attacks);
        return json;
    }

    private JsonObject rewards(Extras.Payout payout) {
        JsonObject json = new JsonObject();
        json.add("chamber", items(payout.chamber()));
        json.add("win", items(payout.win()));
        JsonObject xp = new JsonObject();
        xp.addProperty("chamber", payout.xp().chamber());
        xp.addProperty("win", payout.xp().win());
        json.add("xp", xp);
        json.addProperty("supplies", payout.supplies());
        json.addProperty("mastery", payout.mastery());
        json.addProperty("weeklyWins", payout.weeklyWins());
        json.addProperty("perLevel", WebCodex.round(payout.perLevel() * 100));
        return json;
    }

    private JsonArray items(List<Extras.Item> rewards) {
        JsonArray json = new JsonArray();
        for (Extras.Item reward : rewards) {
            JsonObject item = items.item(reward.id(), reward.amount(), 0, null);
            item.addProperty("chance", WebCodex.round(reward.chance() * 100));
            json.add(item);
        }
        return json;
    }

    /** @param text what follows the key of the name for its description, or null if it has none */
    private JsonObject named(String id, String key, @Nullable String text) {
        JsonObject json = new JsonObject();
        json.addProperty("id", id);
        json.addProperty("name", WebTexts.plain(Component.translatable(key), locale));
        json.addProperty("text", text == null ? null : WebTexts.plain(Component.translatable(key + text), locale));
        return json;
    }
}

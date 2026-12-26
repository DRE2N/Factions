package de.erethon.factions.web;

import ca.spottedleaf.dataconverter.minecraft.MCDataConverter;
import ca.spottedleaf.dataconverter.minecraft.datatypes.MCTypeRegistry;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.data.db.FDatabaseManager;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.util.FLogger;
import de.erethon.factions.war.WarStats;
import de.erethon.hecate.Hecate;
import de.erethon.hecate.classes.HClass;
import de.erethon.hecate.classes.Traitline;
import de.erethon.hecate.data.HCharacter;
import de.erethon.hecate.mastery.MasteryConfig;
import de.erethon.hecate.mastery.MasteryManager;
import de.erethon.hecate.progression.LevelUtil;
import de.erethon.hecate.trait.TraitProfile;
import de.erethon.hecate.trait.TraitSlot;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.cosmetics.CosmeticWardrobe;
import de.erethon.hephaestus.jobs.HJob;
import de.erethon.hephaestus.jobs.crafting.JobRecipe;
import de.erethon.spellbook.api.SpellData;
import de.erethon.spellbook.api.TraitData;
import net.kyori.adventure.text.format.TextColor;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;
import org.jdbi.v3.core.Handle;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

/**
 * The public profiles of players: what they have reached and unlocked. Works for players who are offline too,
 * so everything comes from what was saved last. Money, places, storage and undiscovered recipes stay out.
 * Not for the main thread. Needs Hecate and Hephaestus.
 */
final class WebProfiles {

    static final int PAGE_SIZE = 24;
    private static final int MAX_PLAYER_DATA = 20 * 1024 * 1024;

    /** Where equipment is in the data of a player, and what the website calls the place. */
    private static final Map<String, String> EQUIPMENT = new LinkedHashMap<>();
    private static final Map<String, String> ACCESSORIES = new LinkedHashMap<>();

    static {
        EQUIPMENT.put("head", "head");
        EQUIPMENT.put("chest", "chest");
        EQUIPMENT.put("legs", "legs");
        EQUIPMENT.put("feet", "feet");
        ACCESSORIES.put("necklace", "necklace");
        ACCESSORIES.put("ring_left", "ring_left");
        ACCESSORIES.put("ring_right", "ring_right");
    }

    private final Factions plugin = Factions.get();
    private final Hecate hecate = Hecate.getInstance();
    private final Hephaestus hephaestus = Hephaestus.INSTANCE;
    private final Locale locale;
    private final String language;
    private final WebItems items;
    private final WebIcons icons;

    WebProfiles(@NotNull Locale locale, @NotNull WebIcons icons) {
        this.locale = locale;
        this.language = locale.getLanguage();
        this.icons = icons;
        this.items = new WebItems(locale, icons);
    }

    /* Search */

    private record Found(UUID id, String name, Timestamp lastOnline, String classId, int level, String state) {
    }

    @NotNull JsonObject search(@NotNull String query, int page) throws Exception {
        String pattern = "%" + query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        List<Found> found = read(handle -> handle.createQuery("""
                        SELECT p.player_id, p.last_known_name, p.last_online, c.class_id, c.level, f.state,
                               COALESCE((SELECT a.balance FROM eco_accounts a JOIN eco_currencies e ON e.id = a.currency_id
                                         WHERE a.owner_uuid = c.character_id AND e.internal_name = 'xp_character'), 0) AS xp
                        FROM players p
                        LEFT JOIN characters c ON c.character_id = p.last_character AND c.deleted_at IS NULL
                        LEFT JOIN f_players f ON f.player_uuid = p.player_id
                        WHERE p.last_known_name ILIKE :pattern
                        ORDER BY LOWER(p.last_known_name) = LOWER(:query) DESC, p.last_online DESC NULLS LAST, p.player_id
                        LIMIT :limit OFFSET :offset
                        """)
                .bind("pattern", pattern).bind("query", query)
                .bind("limit", PAGE_SIZE).bind("offset", page * PAGE_SIZE)
                .map((row, context) -> new Found(row.getObject("player_id", UUID.class), row.getString("last_known_name"), row.getTimestamp("last_online"),
                        row.getString("class_id"), characterLevel(row.getInt("level"), row.getLong("xp")), row.getString("state"))).list());
        int total = read(handle -> handle.createQuery("SELECT COUNT(*) FROM players WHERE last_known_name ILIKE :pattern")
                .bind("pattern", pattern).mapTo(Integer.class).one());

        JsonArray players = new JsonArray();
        sync(() -> {
            for (Found player : found) {
                JsonObject json = new JsonObject();
                json.addProperty("id", player.id().toString());
                json.addProperty("name", player.name());
                presence(json, player.id(), player.lastOnline());
                belongs(json, player.id(), player.state() == null ? new YamlConfiguration() : yaml(player.state()));
                HClass hClass = player.classId() == null ? null
                        : new HCharacter(player.id(), null, player.level(), player.classId(), null, null, List.of(), null, null, null).getHClass();
                if (hClass != null) {
                    json.addProperty("className", WebTexts.plain(hClass.getDisplayName(), locale));
                    json.addProperty("level", player.level());
                }
                players.add(json);
            }
            return null;
        });
        JsonObject json = new JsonObject();
        json.add("players", players);
        json.addProperty("page", page);
        json.addProperty("pageSize", PAGE_SIZE);
        json.addProperty("total", total);
        return json;
    }

    /* Profile */

    private record Stored(UUID id, String name, Timestamp lastOnline, UUID lastCharacter, List<Row> characters,
                          Map<UUID, Map<String, Long>> xp, String state, Double rating, int matches, int wins) {
    }

    private record Row(UUID id, int level, String classId, Timestamp created, String traitline, byte[] data, String job,
                       Map<String, Integer> recipes, int quests) {
    }

    /** @param player UUID or name */
    @Nullable JsonObject profile(@NotNull String player) throws Exception {
        Stored stored = read(handle -> load(handle, player));
        if (stored == null) {
            return null;
        }
        JsonObject json = new JsonObject();
        json.addProperty("id", stored.id().toString());
        json.addProperty("name", stored.name());
        YamlConfiguration state = stored.state() == null ? new YamlConfiguration() : yaml(stored.state());
        List<HCharacter> resolved = new ArrayList<>();
        sync(() -> {
            presence(json, stored.id(), stored.lastOnline());
            belongs(json, stored.id(), state);
            FPlayer online = plugin.getFPlayerCache().getByUniqueIdIfCached(stored.id());
            json.add("war", war(online == null ? new WarStats(state.getConfigurationSection("warStats")) : online.getWarStats()));
            for (Row row : stored.characters()) {
                // Characters of removed classes and disciplines are moved to the ones that replaced them.
                resolved.add(new HCharacter(row.id(), null, row.level(), row.classId(), row.created(), null, List.of(), row.traitline(), null, null));
            }
            return null;
        });

        Map<String, Long> xp = stored.xp().getOrDefault(stored.id(), Map.of());
        json.add("allianceLevel", level(1, xp.getOrDefault("xp_alliance", 0L), 20, LevelUtil.ALLIANCE_BASE_XP, LevelUtil.ALLIANCE_GROWTH_FACTOR));
        json.add("explorationLevel", level(1, xp.getOrDefault("xp_exploration", 0L), 20, LevelUtil.WORLD_SEEKER_BASE_XP, LevelUtil.WORLD_SEEKER_GROWTH_FACTOR));
        if (stored.rating() != null) {
            JsonObject arena = new JsonObject();
            arena.addProperty("rating", Math.round(stored.rating()));
            arena.addProperty("matches", stored.matches());
            arena.addProperty("wins", stored.wins());
            json.add("arena", arena);
        }
        json.add("masteries", masteries(stored.id()));
        json.add("wardrobe", wardrobe(stored.id()));

        TraitProfile traits = traits(stored.id());
        JsonArray characters = new JsonArray();
        for (int i = 0; i < resolved.size(); i++) {
            Row row = stored.characters().get(i);
            HCharacter character = resolved.get(i);
            if (character.getHClass() != null) {
                characters.add(character(row, character, traits, stored.xp().getOrDefault(row.id(), Map.of()), row.id().equals(stored.lastCharacter())));
            }
        }
        json.add("characters", characters);
        return json;
    }

    private static @Nullable Stored load(Handle handle, String player) {
        UUID uuid = uuid(player);
        String query = "SELECT player_id, last_known_name, last_online, last_character FROM players WHERE last_known_name IS NOT NULL AND "
                + (uuid == null ? "LOWER(last_known_name) = LOWER(:player)" : "player_id = :player") + " ORDER BY last_online DESC NULLS LAST LIMIT 1";
        Map<String, Object> found = handle.createQuery(query).bind("player", uuid == null ? player : uuid).mapToMap().findFirst().orElse(null);
        if (found == null) {
            return null;
        }
        UUID id = (UUID) found.get("player_id");
        List<Row> characters = handle.createQuery("""
                        SELECT c.character_id, c.level, c.class_id, c.created_at, c.traitline, c.playerdata, j.job_id,
                               (SELECT COUNT(*) FROM q_character_completed_quests q WHERE q.character_id = c.character_id) AS quests
                        FROM characters c LEFT JOIN character_jobs j ON j.character_uuid = c.character_id
                        WHERE c.player_id = :id AND c.deleted_at IS NULL ORDER BY c.created_at, c.character_id
                        """)
                .bind("id", id)
                .map((row, context) -> new Row(row.getObject("character_id", UUID.class), row.getInt("level"), row.getString("class_id"),
                        row.getTimestamp("created_at"), row.getString("traitline"), row.getBytes("playerdata"), row.getString("job_id"),
                        new HashMap<>(), row.getInt("quests"))).list();

        List<UUID> owners = new ArrayList<>(List.of(id));
        characters.forEach(character -> owners.add(character.id()));
        Map<UUID, Map<String, Long>> xp = new HashMap<>();
        // Asking the economy would open accounts for everybody who is looked up.
        handle.createQuery("""
                        SELECT a.owner_uuid, c.internal_name, a.balance FROM eco_accounts a JOIN eco_currencies c ON c.id = a.currency_id
                        WHERE a.owner_uuid IN (<owners>) AND c.internal_name IN ('xp_character', 'xp_job', 'xp_alliance', 'xp_exploration')
                        """)
                .bindList("owners", owners)
                .map((row, context) -> xp.computeIfAbsent(row.getObject("owner_uuid", UUID.class), key -> new HashMap<>())
                        .put(row.getString("internal_name"), row.getLong("balance"))).list();
        for (Row character : characters) {
            handle.createQuery("""
                            SELECT d.recipe_id, COALESCE(c.times_crafted, 0) AS crafted FROM character_discovered_recipes d
                            LEFT JOIN character_recipe_crafts c ON c.character_id = d.character_id AND c.recipe_id = d.recipe_id
                            WHERE d.character_id = :id
                            """)
                    .bind("id", character.id())
                    .map((row, context) -> character.recipes().put(row.getString("recipe_id"), row.getInt("crafted"))).list();
        }

        Double rating = handle.createQuery("SELECT rating FROM arenaratings WHERE player_id = :id").bind("id", id).mapTo(Double.class).findFirst().orElse(null);
        Map<String, Object> arena = handle.createQuery("""
                        SELECT COUNT(*) AS matches, COUNT(*) FILTER (WHERE m.winner_team = p.team) AS wins
                        FROM arenamatchplayers p JOIN arenamatches m ON m.match_id = p.match_id
                        WHERE p.player_id = :id AND m.ranked AND m.ended_at IS NOT NULL
                        """).bind("id", id).mapToMap().one();
        String state = handle.createQuery("SELECT state FROM f_players WHERE player_uuid = :id").bind("id", id).mapTo(String.class).findFirst().orElse(null);
        return new Stored(id, (String) found.get("last_known_name"), (Timestamp) found.get("last_online"), (UUID) found.get("last_character"),
                characters, xp, state, rating, ((Number) arena.get("matches")).intValue(), ((Number) arena.get("wins")).intValue());
    }

    private static @Nullable UUID uuid(String text) {
        try {
            return text.length() == 36 ? UUID.fromString(text) : null;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    /** Somebody who hides on the server has not been seen lately either. */
    private static void presence(JsonObject json, UUID id, @Nullable Timestamp lastOnline) {
        Player player = Bukkit.getPlayer(id);
        boolean hidden = player != null && WebFactions.isHidden(player);
        json.addProperty("online", player != null && !hidden);
        json.addProperty("lastOnline", hidden || lastOnline == null ? null : lastOnline.getTime());
    }

    private void belongs(JsonObject json, UUID id, YamlConfiguration state) {
        FPlayer online = plugin.getFPlayerCache().getByUniqueIdIfCached(id);
        Alliance alliance = online != null ? online.getAlliance() : plugin.getAllianceCache().getById(state.getInt("alliance", -1));
        Faction faction = online != null ? online.getFaction() : plugin.getFactionCache().getById(state.getInt("faction", -1));
        json.add("alliance", alliance == null ? null : WebFactions.reference(alliance));
        if (faction == null || !faction.isMember(id)) {
            json.add("faction", null);
            return;
        }
        JsonObject reference = WebFactions.reference(faction);
        new WebFactions(locale).member(faction, id).asMap().forEach(reference::add);
        long since = online != null ? online.getLastFactionJoinDate() : state.getLong("lastFactionJoinDate");
        reference.addProperty("since", since > 0 ? since : null);
        json.add("faction", reference);
    }

    private static JsonObject war(WarStats stats) {
        JsonObject json = new JsonObject();
        json.addProperty("kills", stats.getKills());
        json.addProperty("assists", stats.getAssists());
        json.addProperty("deaths", stats.getDeaths());
        json.addProperty("streak", stats.getHighestKillStreak());
        return json;
    }

    /* Levels */

    private static int characterLevel(int saved, long xp) {
        return Math.max(Math.max(1, saved), LevelUtil.getLevelFromXp(xp, LevelUtil.CHARACTER_BASE_XP, LevelUtil.CHARACTER_GROWTH_FACTOR));
    }

    /** @param saved the least level to show, as experience can be behind it */
    private static JsonObject level(int saved, long xp, int max, double base, double growth) {
        int level = Math.min(max, Math.max(saved, LevelUtil.getLevelFromXp(xp, base, growth)));
        JsonObject json = new JsonObject();
        json.addProperty("level", level);
        json.addProperty("max", max);
        json.addProperty("xp", xp);
        if (level < max) {
            json.addProperty("current", Math.max(0, xp - LevelUtil.calculateMaxXp(level, base, growth)));
            json.addProperty("needed", LevelUtil.getXpForNextLevel(level, base, growth));
        }
        return json;
    }

    /* Account */

    private JsonObject masteries(UUID id) {
        JsonObject json = new JsonObject();
        MasteryManager manager = hecate.getMasteryManager();
        MasteryConfig config = manager.getConfig();
        Set<String> unlocked = new LinkedHashSet<>();
        if (Bukkit.getPlayer(id) != null) {
            config.masteries().keySet().stream().filter(manager.profile(id)::has).forEach(unlocked::add);
        } else {
            unlocked.addAll(file("masteries", id).getStringList("unlocked"));
        }
        JsonArray entries = new JsonArray();
        if (config.enabled()) {
            for (MasteryConfig.Mastery mastery : config.masteries().values()) {
                boolean has = unlocked.contains(mastery.id());
                if (mastery.hidden() && !has) continue;
                JsonObject entry = mastery(config, mastery);
                entry.addProperty("unlocked", has);
                entries.add(entry);
            }
        }
        json.add("entries", entries);
        json.addProperty("unlocked", unlocked.size());
        return json;
    }

    @NotNull JsonObject mastery(@NotNull MasteryConfig config, @NotNull MasteryConfig.Mastery mastery) {
        JsonObject entry = new JsonObject();
        entry.addProperty("id", mastery.id());
        entry.addProperty("name", mastery.name().get(locale));
        entry.addProperty("description", mastery.description().get(locale));
        entry.addProperty("icon", mastery.icon().getKey().toString());
        MasteryConfig.Track track = config.tracks().get(mastery.track());
        entry.addProperty("track", track == null ? mastery.track() : track.name().get(locale));
        entry.addProperty("cost", mastery.cost());
        return entry;
    }

    private JsonArray wardrobe(UUID id) {
        JsonArray json = new JsonArray();
        try {
            for (CosmeticWardrobe.Appearance appearance : hephaestus.getCosmeticWardrobe().appearances(id)) {
                JsonObject entry = new JsonObject();
                entry.addProperty("id", appearance.id());
                entry.addProperty("name", WebTexts.plain(appearance.name(), locale));
                entry.addProperty("icon", appearance.model().asString());
                entry.addProperty("free", appearance.free());
                entry.addProperty("unlocked", appearance.unlocked());
                json.add(entry);
            }
        } catch (IOException exception) {
            FLogger.WEB.log("Could not read the wardrobe of " + id + ": " + exception.getMessage());
        }
        return json;
    }

    private TraitProfile traits(UUID id) {
        return Bukkit.getPlayer(id) != null ? hecate.getTraitManager().profile(id) : TraitProfile.load(file("traits", id));
    }

    /** The managers would keep what they load, so files of players who are offline are read here. */
    private YamlConfiguration file(String folder, UUID id) {
        File file = new File(new File(hecate.getDataFolder(), folder), id + ".yml");
        return file.exists() ? YamlConfiguration.loadConfiguration(file) : new YamlConfiguration();
    }

    /* Characters */

    private JsonObject character(Row row, HCharacter character, TraitProfile traits, Map<String, Long> xp, boolean current) {
        HClass hClass = character.getHClass();
        Traitline discipline = character.getTraitline();
        long earned = xp.getOrDefault("xp_character", 0L);
        int level = characterLevel(row.level(), earned);

        JsonObject json = new JsonObject();
        json.addProperty("id", row.id().toString());
        json.addProperty("current", current);
        json.addProperty("created", row.created() == null ? null : row.created().getTime());
        json.addProperty("quests", row.quests());
        json.add("level", level(level, earned, LevelUtil.MAX_CHARACTER_LEVEL, LevelUtil.CHARACTER_BASE_XP, LevelUtil.CHARACTER_GROWTH_FACTOR));
        JsonObject type = new JsonObject();
        type.addProperty("id", hClass.getId());
        type.addProperty("name", WebTexts.plain(hClass.getDisplayName(), locale));
        type.addProperty("description", hClass.getDescription() == null ? "" : WebTexts.plain(hClass.getDescription(), locale));
        type.addProperty("color", hex(hClass.getColor()));
        json.add("class", type);
        if (discipline != null) {
            json.add("discipline", discipline(discipline));
            json.add("skills", skills(discipline, level));
            json.add("traits", traits(row.id(), discipline, traits, level));
        }
        json.add("job", job(row, xp.getOrDefault("xp_job", 0L)));
        json.add("equipment", equipment(row));
        return json;
    }

    @NotNull JsonObject discipline(@NotNull Traitline discipline) {
        JsonObject json = new JsonObject();
        json.addProperty("id", discipline.getId());
        json.addProperty("name", WebTexts.plain(discipline.getDisplayName(), locale));
        // The description of a discipline is written in both languages, so take the lines from the file.
        List<String> lines = discipline.getStringList("description." + language);
        json.addProperty("description", String.join(" ", lines.stream().map(WebTexts::plain).toList()));
        json.addProperty("color", hex(discipline.getEnergyColor()));
        return json;
    }

    @NotNull JsonArray skills(@NotNull Traitline discipline, int level) {
        List<SpellData> spells = new ArrayList<>(discipline.getSpells());
        SpellData ultimate = discipline.getUltimate();
        if (ultimate != null && !spells.contains(ultimate)) spells.add(ultimate);
        spells.sort(Comparator.comparingInt((SpellData spell) -> discipline.getSpellUnlockLevel(spell)).thenComparing(SpellData::getId));
        JsonArray json = new JsonArray();
        for (SpellData spell : spells) {
            int unlock = Math.max(1, discipline.getSpellUnlockLevel(spell));
            JsonObject entry = described(spell, spell.getId());
            String icon = "erethon:spellbook_icon_" + spell.getId().toLowerCase(Locale.ROOT);
            entry.addProperty("icon", icons.has(icon) ? icon : null);
            entry.addProperty("level", unlock);
            entry.addProperty("unlocked", level >= unlock);
            entry.addProperty("ultimate", spell == ultimate);
            json.add(entry);
        }
        return json;
    }

    private JsonArray traits(UUID character, Traitline discipline, TraitProfile profile, int level) {
        JsonArray json = new JsonArray();
        for (TraitSlot slot : TraitSlot.values()) {
            Traitline.SlotOptions options = discipline.getTraitSlots().get(slot);
            if (options == null) continue;
            JsonObject entry = new JsonObject();
            entry.addProperty("name", slot.label(language.equals("de")));
            entry.addProperty("level", options.level());
            boolean open = level >= options.level();
            entry.addProperty("unlocked", open);
            String chosen = profile.chosen(character, discipline.getId(), slot, options.ids(), false);
            JsonArray traits = new JsonArray();
            for (TraitData trait : options.traits()) {
                JsonObject option = described(trait, trait.getId());
                option.addProperty("unlocked", open && profile.isUnlocked(discipline.getId(), options.ids(), trait.getId()));
                option.addProperty("chosen", open && trait.getId().equals(chosen));
                traits.add(option);
            }
            entry.add("options", traits);
            json.add(entry);
        }
        return json;
    }

    @NotNull JsonObject described(@NotNull YamlConfiguration data, @NotNull String id) {
        WebTexts.Description description = WebTexts.description(data, language);
        JsonObject json = new JsonObject();
        json.addProperty("id", id);
        json.addProperty("name", WebTexts.name(data, language, id));
        json.addProperty("description", description.text());
        JsonArray facts = new JsonArray();
        description.facts().forEach(facts::add);
        json.add("facts", facts);
        return json;
    }

    /** Recipes that the character has not found yet are only counted. */
    private @Nullable JsonObject job(Row row, long xp) {
        HJob job = row.job() == null ? null : hephaestus.getJobManager().getJob(row.job());
        if (job == null) {
            return null;
        }
        JsonObject json = new JsonObject();
        json.addProperty("id", job.getId());
        json.addProperty("name", job.getNameTranslations().getOrDefault(language, job.getId()));
        json.addProperty("description", job.getDescriptionTranslations().getOrDefault(language, job.getDescription()));
        json.add("level", level(1, xp, job.getMaxLevel(), LevelUtil.JOB_BASE_XP, LevelUtil.JOB_GROWTH_FACTOR));
        List<JobRecipe> all = new ArrayList<>(hephaestus.getRecipeManager().getRecipesForJob(job.getId()));
        all.sort(Comparator.comparingInt(JobRecipe::getRequiredLevel).thenComparing(JobRecipe::getId));
        JsonArray recipes = new JsonArray();
        for (JobRecipe recipe : all) {
            Integer crafted = row.recipes().get(recipe.getId());
            if (crafted != null) recipes.add(items.recipe(recipe, crafted));
        }
        json.add("recipes", recipes);
        json.addProperty("recipeCount", all.size());
        return json;
    }

    /** What the character wore and the weapon it had at hand when it was saved last. */
    private JsonObject equipment(Row row) {
        JsonObject json = new JsonObject();
        if (row.data() == null) {
            return json;
        }
        try {
            CompoundTag tag = NbtIo.readCompressed(new ByteArrayInputStream(row.data()), NbtAccounter.create(MAX_PLAYER_DATA));
            tag = MCDataConverter.convertTag(MCTypeRegistry.PLAYER, tag, NbtUtils.getDataVersion(tag, -1), SharedConstants.getCurrentVersion().dataVersion().version());
            CompoundTag worn = tag.getCompoundOrEmpty("equipment");
            EQUIPMENT.forEach((key, slot) -> put(json, slot, stack(worn.getCompoundOrEmpty(key))));
            boolean fighting = tag.contains("HecateHotbar");
            put(json, "offhand", fighting ? stack(tag.getStringOr("HecateOffhand", "empty")) : stack(worn.getCompoundOrEmpty("offhand")));
            put(json, "mainhand", weapon(fighting ? hotbar(tag.getStringOr("HecateHotbar", "")) : hotbar(tag), tag.getIntOr("SelectedItemSlot", 0)));

            CompoundTag accessories = tag.getCompoundOrEmpty("BukkitValues").getCompoundOrEmpty("hephaestus:accessories");
            if (accessories.getStringOr("hephaestus:character", "").equals(row.id().toString())) {
                ACCESSORIES.forEach((key, slot) -> accessories.getByteArray("hephaestus:" + key)
                        .ifPresent(bytes -> put(json, slot, CraftItemStack.asNMSCopy(org.bukkit.inventory.ItemStack.deserializeBytes(bytes)))));
            }
        } catch (IOException | RuntimeException exception) {
            FLogger.WEB.log("Could not read the equipment of character " + row.id() + ": " + exception);
        }
        return json;
    }

    private void put(JsonObject json, String slot, ItemStack stack) {
        if (!stack.isEmpty()) json.add(slot, items.item(stack));
    }

    /** Players often hold something else, so the first weapon counts if there is none in the hand. */
    private static ItemStack weapon(Map<Integer, ItemStack> hotbar, int selected) {
        ItemStack held = hotbar.getOrDefault(selected, ItemStack.EMPTY);
        if (!held.isEmpty() && WebItems.isWeapon(held)) {
            return held;
        }
        return hotbar.values().stream().filter(stack -> !stack.isEmpty() && WebItems.isWeapon(stack)).findFirst().orElse(ItemStack.EMPTY);
    }

    private static Map<Integer, ItemStack> hotbar(CompoundTag tag) {
        Map<Integer, ItemStack> hotbar = new LinkedHashMap<>();
        tag.getListOrEmpty("Inventory").compoundStream().forEach(item -> {
            int slot = item.getByteOr("Slot", (byte) -1);
            if (slot >= 0 && slot < 9) hotbar.put(slot, stack(item));
        });
        return hotbar;
    }

    private static Map<Integer, ItemStack> hotbar(String saved) {
        Map<Integer, ItemStack> hotbar = new LinkedHashMap<>();
        String[] slots = saved.split(";");
        for (int i = 0; i < slots.length; i++) {
            hotbar.put(i, stack(slots[i]));
        }
        return hotbar;
    }

    private static ItemStack stack(CompoundTag tag) {
        return tag.isEmpty() ? ItemStack.EMPTY : ItemStack.CODEC
                .parse(MinecraftServer.getServer().registryAccess().createSerializationContext(NbtOps.INSTANCE), tag).result().orElse(ItemStack.EMPTY);
    }

    private static ItemStack stack(String base64) {
        return base64.isEmpty() || base64.equals("empty") ? ItemStack.EMPTY
                : CraftItemStack.asNMSCopy(org.bukkit.inventory.ItemStack.deserializeBytes(Base64.getDecoder().decode(base64)));
    }

    /* Tools */

    private static @Nullable String hex(@Nullable TextColor color) {
        return color == null ? null : color.asHexString();
    }

    private static YamlConfiguration yaml(String state) {
        return FDatabaseManager.fromString(state);
    }

    interface Query<T> {
        T run(Handle handle);
    }

    static <T> T read(@NotNull Query<T> query) throws Exception {
        return Factions.get().getDatabaseManager().queryAsync(query::run).get(10, TimeUnit.SECONDS);
    }

    static <T> T sync(@NotNull Callable<T> task) throws Exception {
        return Bukkit.getScheduler().callSyncMethod(Factions.get(), task).get(10, TimeUnit.SECONDS);
    }
}

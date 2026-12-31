package de.erethon.factions.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import de.erethon.aergia.Aergia;
import de.erethon.aergia.player.EPlayer;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.building.BuildSite;
import de.erethon.factions.economy.charter.TownCharters;
import de.erethon.factions.economy.population.PopulationLevel;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionCache;
import de.erethon.factions.war.WarHistory;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/** What everybody may know about factions and alliances. Only use it on the main thread, except for {@link #addNames}. */
final class WebFactions {

    private static final int WARS = 10;
    private static final List<String> RANKS = List.of("leader", "officer", "member");

    private final Factions plugin = Factions.get();
    private final Locale locale;
    /** Who is mentioned without a name yet, because names may have to come from the database. */
    private final Map<UUID, List<JsonObject>> people = new HashMap<>();
    private JsonArray members;

    WebFactions(@NotNull Locale locale) {
        this.locale = locale;
    }

    /* Factions */

    @NotNull JsonArray factions() {
        List<Faction> factions = new ArrayList<>(plugin.getFactionCache().getCache().values());
        factions.sort(Comparator.<Faction>comparingInt(faction -> faction.getRegions().size()).reversed()
                .thenComparing(Faction::getName, String.CASE_INSENSITIVE_ORDER));
        JsonArray json = new JsonArray();
        factions.forEach(faction -> json.add(summary(faction)));
        return json;
    }

    @Nullable JsonObject faction(int id) {
        Faction faction = plugin.getFactionCache().getById(id);
        if (faction == null) {
            return null;
        }
        JsonObject json = summary(faction);
        json.addProperty("description", faction.getDescription());
        json.addProperty("poster", faction.getRecruitment().isPosted() ? faction.getRecruitment().getPoster() : null);
        TownCharters.Charter charter = plugin.getTownCharters().of(faction);
        if (charter == null) {
            json.add("charter", null);
        } else {
            boolean german = locale.getLanguage().equals("de");
            JsonObject entry = new JsonObject();
            entry.addProperty("name", charter.name(german));
            entry.addProperty("description", charter.description(german));
            json.add("charter", entry);
        }
        json.add("regions", regions(faction.getRegions(), faction.getCoreRegion()));

        members = new JsonArray();
        for (UUID uuid : faction.getMembers()) {
            JsonObject member = member(faction, uuid);
            person(member, uuid);
            member.addProperty("online", isOnline(uuid));
            members.add(member);
        }
        json.add("members", members);

        JsonObject population = new JsonObject();
        for (PopulationLevel level : PopulationLevel.values()) {
            population.addProperty(level.name().toLowerCase(Locale.ROOT), faction.getPopulation(level));
        }
        json.add("population", population);

        Map<String, Integer> counts = new TreeMap<>();
        for (BuildSite site : faction.getFactionBuildings()) {
            if (site.isFinished() && !site.isDestroyed()) {
                String key = site.getBuilding().getId();
                counts.merge(WebTexts.plain(Component.translatable("factions.building.buildings." + key + ".name", key), locale), 1, Integer::sum);
            }
        }
        JsonArray buildings = new JsonArray();
        counts.forEach((name, amount) -> {
            JsonObject building = new JsonObject();
            building.addProperty("name", name);
            building.addProperty("amount", amount);
            buildings.add(building);
        });
        json.add("buildings", buildings);
        return json;
    }

    private @NotNull JsonObject summary(@NotNull Faction faction) {
        JsonObject json = reference(faction);
        json.add("alliance", faction.getAlliance() == null ? null : reference(faction.getAlliance()));
        json.addProperty("level", faction.getLevel().name().toLowerCase(Locale.ROOT));
        json.addProperty("title", plugin.getFactionTitles().faction(faction, locale));
        json.addProperty("memberCount", faction.getMembers().size());
        json.addProperty("maxMembers", faction.getMaxMembers());
        json.addProperty("online", faction.getMembers().stream().filter(WebFactions::isOnline).count());
        json.addProperty("regionCount", faction.getRegions().size());
        json.addProperty("access", faction.isOpen() ? "open" : faction.getRecruitment().isPosted() ? "recruiting" : "invite");
        json.addProperty("core", faction.getCoreRegion() == null ? null : spaced(faction.getCoreRegion().getName()));
        JsonObject leader = new JsonObject();
        person(leader, faction.getAdmin());
        json.add("leader", leader);
        return json;
    }

    /** The UUID stands in for the name until {@link #addNames} replaces it. */
    private void person(JsonObject json, UUID uuid) {
        json.addProperty("id", uuid.toString());
        json.addProperty("name", uuid.toString());
        people.computeIfAbsent(uuid, key -> new ArrayList<>()).add(json);
    }

    /** Looks up all names at once and sorts the members. Not for the main thread. */
    void addNames() throws Exception {
        if (people.isEmpty()) return;
        WebProfiles.read(handle -> handle.createQuery("""
                        SELECT i.id, COALESCE(p.last_known_name, substring(f.state from '(?n)^lastName: (\\w+)$')) AS name
                        FROM unnest(CAST(:ids AS uuid[])) AS i (id)
                        LEFT JOIN players p ON p.player_id = i.id LEFT JOIN f_players f ON f.player_uuid = i.id
                        """)
                .bind("ids", people.keySet().stream().map(UUID::toString).collect(Collectors.joining(",", "{", "}")))
                .map((row, context) -> {
                    String name = row.getString("name");
                    if (name != null) people.get(row.getObject("id", UUID.class)).forEach(person -> person.addProperty("name", name));
                    return name;
                }).list());
        if (members == null) return;
        List<JsonElement> sorted = new ArrayList<>(members.asList());
        sorted.sort(Comparator.<JsonElement>comparingInt(member -> RANKS.indexOf(member.getAsJsonObject().get("rank").getAsString()))
                .thenComparing(member -> member.getAsJsonObject().get("name").getAsString(), String.CASE_INSENSITIVE_ORDER));
        for (int i = 0; i < sorted.size(); i++) {
            members.set(i, sorted.get(i));
        }
    }

    static @NotNull JsonObject reference(@NotNull Faction faction) {
        JsonObject json = new JsonObject();
        json.addProperty("id", faction.getId());
        json.addProperty("name", spaced(faction.getDisplayLongName()));
        json.addProperty("short", spaced(faction.getDisplayShortName()));
        return json;
    }

    /** The place of a player in the faction. */
    @NotNull JsonObject member(@NotNull Faction faction, @NotNull UUID uuid) {
        JsonObject json = new JsonObject();
        json.addProperty("rank", faction.isAdmin(uuid) ? "leader" : faction.isMod(uuid) ? "officer" : "member");
        json.addProperty("rankTitle", plugin.getFactionTitles().rank(faction, uuid, locale));
        return json;
    }

    private static JsonArray regions(Collection<Region> regions, @Nullable Region core) {
        JsonArray json = new JsonArray();
        regions.stream().sorted(Comparator.<Region, Boolean>comparing(region -> region != core)
                .thenComparing(Region::getName, String.CASE_INSENSITIVE_ORDER)).forEach(region -> {
            JsonObject entry = new JsonObject();
            entry.addProperty("id", region.getId());
            entry.addProperty("name", spaced(region.getName()));
            entry.addProperty("type", region.getType().name().toLowerCase(Locale.ROOT));
            entry.addProperty("chunks", region.getChunks().size());
            entry.addProperty("core", region == core);
            json.add(entry);
        });
        return json;
    }

    /* Alliances */

    @NotNull JsonObject alliances() {
        JsonObject json = new JsonObject();
        JsonArray alliances = new JsonArray();
        for (Alliance alliance : sorted()) {
            alliances.add(summary(alliance));
        }
        json.add("alliances", alliances);
        json.addProperty("phase", WebTexts.plain(plugin.getCurrentWarPhase().getDisplayName().message(), locale));
        json.add("wars", wars());
        return json;
    }

    @Nullable JsonObject alliance(int id) {
        Alliance alliance = plugin.getAllianceCache().getById(id);
        if (alliance == null) {
            return null;
        }
        JsonObject json = summary(alliance);
        json.addProperty("description", alliance.getDescription());
        json.addProperty("capital", alliance.getCapital() == null ? null : spaced(alliance.getCapital().getName()));
        List<Region> core = land(alliance);
        core.removeAll(alliance.getTemporaryRegions());
        json.add("coreRegions", regions(core, alliance.getCapital()));
        json.add("occupiedRegions", regions(alliance.getTemporaryRegions(), null));
        JsonArray factions = new JsonArray();
        alliance.getFactions().stream()
                .sorted(Comparator.<Faction>comparingInt(faction -> faction.getRegions().size()).reversed())
                .forEach(faction -> factions.add(summary(faction)));
        json.add("factions", factions);
        json.addProperty("phase", WebTexts.plain(plugin.getCurrentWarPhase().getDisplayName().message(), locale));
        json.add("wars", wars());
        return json;
    }

    private JsonObject summary(Alliance alliance) {
        JsonObject json = reference(alliance);
        json.addProperty("emperor", alliance.isCurrentEmperor());
        json.addProperty("score", Math.round(alliance.getWarScore()));
        json.addProperty("factionCount", alliance.getFactions().size());
        json.addProperty("regionCount", land(alliance).size());
        json.addProperty("activePlayers", plugin.getAlliancePopulation().getActive(alliance));
        return json;
    }

    /** Everything the map paints in the color of the alliance. */
    private List<Region> land(Alliance alliance) {
        List<Region> land = new ArrayList<>();
        for (RegionCache cache : plugin.getRegionManager()) {
            for (Region region : cache) {
                if (region.getAlliance() == alliance) land.add(region);
            }
        }
        return land;
    }

    static @NotNull JsonObject reference(@NotNull Alliance alliance) {
        JsonObject json = new JsonObject();
        json.addProperty("id", alliance.getId());
        json.addProperty("name", spaced(alliance.getDisplayLongName()));
        json.addProperty("short", spaced(alliance.getDisplayShortName()));
        json.addProperty("color", alliance.getColor().asHexString());
        return json;
    }

    private List<Alliance> sorted() {
        List<Alliance> alliances = new ArrayList<>(plugin.getAllianceCache().getCache().values());
        alliances.sort(Comparator.comparingInt(Alliance::getId));
        return alliances;
    }

    /** The last wars, the latest first. */
    private JsonArray wars() {
        JsonArray json = new JsonArray();
        plugin.getWarHistory().getEntries().stream()
                .sorted(Comparator.comparingLong(WarHistory.Entry::getEndDate).reversed()).limit(WARS).forEach(war -> {
            JsonObject entry = new JsonObject();
            entry.addProperty("end", war.getEndDate());
            entry.addProperty("winner", war.getWinner());
            JsonObject scores = new JsonObject();
            war.getAllianceScores().forEach((id, score) -> scores.addProperty(String.valueOf(id), Math.round(score)));
            entry.add("scores", scores);
            json.add(entry);
        });
        return json;
    }

    /* Players */

    /** Whether everybody may see that the player is there. */
    static boolean isOnline(@NotNull UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        return player != null && !isHidden(player);
    }

    static boolean isHidden(@NotNull Player player) {
        EPlayer ePlayer = Aergia.inst().getEPlayerCache().getByPlayer(player);
        return ePlayer != null && ePlayer.isVanish();
    }

    static @NotNull String spaced(@NotNull String name) {
        return name.replace('_', ' ');
    }
}

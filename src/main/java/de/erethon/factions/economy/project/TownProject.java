package de.erethon.factions.economy.project;

import de.erethon.factions.economy.resource.Resource;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Something a town builds up together with others at one of its buildings. The goods come in through town contracts. */
public final class TownProject {

    /** @param building the build site it belongs to */
    public record Place(@NotNull String world, double x, double y, double z, @NotNull UUID building) {
    }

    private record Goods(int needed, int delivered) {
    }

    private final UUID id;
    private final int faction;
    private final String title;
    private final String purpose;
    private final Place place;
    /** The services to choose from. The first one wins a tie. */
    private final List<String> options;
    private final Map<Resource, Goods> goods = new EnumMap<>(Resource.class);
    /** Units by player. */
    private final Map<UUID, Integer> helpers = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private final Map<UUID, String> votes = new HashMap<>();
    private final Set<UUID> visitors = new HashSet<>();
    private long ends;
    private @Nullable String service;

    TownProject(@NotNull UUID id, int faction, @NotNull String title, @NotNull String purpose, @NotNull Place place, @NotNull List<String> options,
                @NotNull Map<Resource, Integer> needed, long ends) {
        this.id = id;
        this.faction = faction;
        this.title = title;
        this.purpose = purpose;
        this.place = place;
        this.options = List.copyOf(options);
        this.ends = ends;
        needed.forEach((resource, amount) -> goods.put(resource, new Goods(amount, 0)));
    }

    public @NotNull UUID id() {
        return id;
    }

    public int faction() {
        return faction;
    }

    public @NotNull String title() {
        return title;
    }

    public @NotNull String purpose() {
        return purpose;
    }

    public @NotNull Place place() {
        return place;
    }

    public @NotNull List<String> options() {
        return options;
    }

    /** When the time for the goods is up, later when the service stops. */
    public long ends() {
        return ends;
    }

    /** The service that runs, or null while goods are still missing. */
    public @Nullable String service() {
        return service;
    }

    public @NotNull Set<Resource> goods() {
        return goods.keySet();
    }

    public int needed(@NotNull Resource resource) {
        return goods.get(resource).needed();
    }

    public int delivered(@NotNull Resource resource) {
        return goods.get(resource).delivered();
    }

    void deliver(@NotNull UUID player, @NotNull String name, @NotNull Resource resource, int units) {
        goods.computeIfPresent(resource, (key, now) -> new Goods(now.needed(), now.delivered() + units));
        helpers.merge(player, units, Integer::sum);
        names.put(player, name);
    }

    public boolean isComplete() {
        return goods.values().stream().allMatch(entry -> entry.delivered() >= entry.needed());
    }

    /** Those who brought at least a share of all goods, the most helpful first. */
    public @NotNull List<UUID> helpers(double minimumShare) {
        int all = goods.values().stream().mapToInt(Goods::needed).sum();
        return helpers.entrySet().stream().filter(entry -> entry.getValue() >= all * minimumShare)
                .sorted(Map.Entry.<UUID, Integer>comparingByValue(Comparator.reverseOrder()).thenComparing(entry -> names.get(entry.getKey())))
                .map(Map.Entry::getKey).toList();
    }

    public @NotNull String name(@NotNull UUID helper) {
        return names.getOrDefault(helper, "?");
    }

    /** Everyone who brought something has one vote and can change it until the goods are complete. */
    public boolean mayVote(@NotNull UUID player) {
        return service == null && helpers.containsKey(player);
    }

    boolean vote(@NotNull UUID player, @NotNull String option) {
        if (!mayVote(player) || !options.contains(option)) return false;
        votes.put(player, option);
        return true;
    }

    public long votes(@NotNull String option) {
        return votes.values().stream().filter(option::equals).count();
    }

    public @Nullable String voteOf(@NotNull UUID player) {
        return votes.get(player);
    }

    public @NotNull String leading() {
        String best = options.getFirst();
        for (String option : options) {
            if (votes(option) > votes(best)) best = option;
        }
        return best;
    }

    void begin(long until) {
        service = leading();
        ends = until;
    }

    /** @return whether this player had not used the service before */
    boolean visit(@NotNull UUID player) {
        return visitors.add(player);
    }

    public int visitors() {
        return visitors.size();
    }

    // Saving

    @NotNull String save() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("id", id.toString());
        config.set("faction", faction);
        config.set("title", title);
        config.set("purpose", purpose);
        config.set("place.world", place.world());
        config.set("place.x", place.x());
        config.set("place.y", place.y());
        config.set("place.z", place.z());
        config.set("place.building", place.building().toString());
        config.set("options", options);
        config.set("ends", ends);
        config.set("service", service);
        goods.forEach((resource, entry) -> {
            config.set("goods." + resource.name() + ".needed", entry.needed());
            config.set("goods." + resource.name() + ".delivered", entry.delivered());
        });
        helpers.forEach((player, units) -> {
            config.set("helpers." + player + ".units", units);
            config.set("helpers." + player + ".name", names.get(player));
            config.set("helpers." + player + ".vote", votes.get(player));
        });
        config.set("visitors", visitors.stream().map(UUID::toString).toList());
        return config.saveToString();
    }

    static @NotNull TownProject load(@NotNull String state) throws InvalidConfigurationException {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(state);
        TownProject project = new TownProject(UUID.fromString(config.getString("id", "")), config.getInt("faction"), config.getString("title", ""), config.getString("purpose", ""),
                new Place(config.getString("place.world", ""), config.getDouble("place.x"), config.getDouble("place.y"), config.getDouble("place.z"),
                        UUID.fromString(config.getString("place.building", ""))),
                config.getStringList("options"), Map.of(), config.getLong("ends"));
        project.service = config.getString("service");
        ConfigurationSection goods = config.getConfigurationSection("goods");
        if (goods != null) {
            for (String key : goods.getKeys(false)) {
                project.goods.put(Resource.valueOf(key), new Goods(goods.getInt(key + ".needed"), goods.getInt(key + ".delivered")));
            }
        }
        ConfigurationSection helpers = config.getConfigurationSection("helpers");
        if (helpers != null) {
            for (String key : helpers.getKeys(false)) {
                UUID player = UUID.fromString(key);
                project.helpers.put(player, helpers.getInt(key + ".units"));
                project.names.put(player, helpers.getString(key + ".name", "?"));
                String vote = helpers.getString(key + ".vote");
                if (vote != null) project.votes.put(player, vote);
            }
        }
        config.getStringList("visitors").forEach(visitor -> project.visitors.add(UUID.fromString(visitor)));
        return project;
    }
}

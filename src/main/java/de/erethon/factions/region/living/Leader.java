package de.erethon.factions.region.living;

import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Someone who took over a region and has a name. Leaders belong to the state of the regions. They do not know who
 * fought them, and beating players gives them nothing.
 */
public final class Leader {

    private final int id;
    private final String theme;
    private final String name;
    private final LocalText epithet;
    private final String mob;
    private final List<LeaderTrait> traits;
    private final long since;
    private int region;
    private long arrived;
    private int moves;
    private int held;

    Leader(int id, @NotNull String theme, @NotNull String name, @NotNull LocalText epithet, @NotNull String mob, @NotNull List<LeaderTrait> traits, int region, long today) {
        this.id = id;
        this.theme = theme;
        this.name = name;
        this.epithet = epithet;
        this.mob = mob;
        this.traits = List.copyOf(traits);
        this.region = region;
        this.since = today;
        this.arrived = today;
    }

    static @NotNull Leader create(int id, @NotNull Theme theme, int region, long today, @NotNull Random random) {
        List<LeaderTrait> left = new ArrayList<>(List.of(LeaderTrait.values()));
        List<LeaderTrait> traits = new ArrayList<>();
        int amount = 2 + random.nextInt(2);
        while (traits.size() < amount) traits.add(left.remove(random.nextInt(left.size())));
        return new Leader(id, theme.id(), Theme.pick(theme.names(), random), theme.epithets().get(random.nextInt(theme.epithets().size())),
                Theme.pick(theme.leaders(), random), traits, region, today);
    }

    static @NotNull Leader load(@NotNull ConfigurationSection config) {
        List<LeaderTrait> traits = new ArrayList<>();
        for (String trait : config.getStringList("traits")) {
            try {
                traits.add(LeaderTrait.valueOf(trait));
            } catch (IllegalArgumentException ignored) {
                // A trait that does not exist any more.
            }
        }
        Leader leader = new Leader(config.getInt("id"), config.getString("theme", ""), config.getString("name", "?"),
                LocalText.read(config.getConfigurationSection("epithet"), ""), config.getString("mob", ""), traits, config.getInt("region"), config.getLong("since"));
        leader.arrived = config.getLong("arrived");
        leader.moves = config.getInt("moves");
        leader.held = config.getInt("held");
        return leader;
    }

    void save(@NotNull ConfigurationSection config) {
        config.set("id", id);
        config.set("theme", theme);
        config.set("name", name);
        config.set("epithet.en", epithet.en());
        config.set("epithet.de", epithet.de());
        config.set("mob", mob);
        config.set("traits", traits.stream().map(Enum::name).toList());
        config.set("region", region);
        config.set("since", since);
        config.set("arrived", arrived);
        config.set("moves", moves);
        config.set("held", held);
    }

    void moveTo(int region, long today) {
        this.region = region;
        arrived = today;
        moves++;
    }

    void hold() {
        held++;
    }

    public int id() {
        return id;
    }

    public @NotNull String theme() {
        return theme;
    }

    /** The first name on its own. */
    public @NotNull String name() {
        return name;
    }

    public @NotNull String fullName(@NotNull Locale locale) {
        return (name + " " + epithet.in(locale)).strip();
    }

    public @NotNull String mob() {
        return mob;
    }

    public @NotNull List<LeaderTrait> traits() {
        return traits;
    }

    public int region() {
        return region;
    }

    public long arrived() {
        return arrived;
    }

    /** The day this leader showed up. */
    public long since() {
        return since;
    }

    /** How many regions this leader went on to. */
    public int moves() {
        return moves;
    }

    /** How many attacks the camps of this leader withstood. */
    public int held() {
        return held;
    }
}

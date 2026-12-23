package de.erethon.factions.faction;

import de.erethon.factions.economy.FactionLevel;
import de.erethon.factions.home.HomeConfig.Text;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Content configuration for the titles of factions and their members, stored in {@code titles.yml}.
 * Every alliance has its own; factions and their leaders get new ones with each faction level.
 */
public final class FactionTitles {

    private static final String DEFAULT = "default";
    private static final List<String> LEVELS = List.of("hamlet", "village", "town", "city", "metropolis");
    private static final int MAX_LENGTH = 40;

    private record Step(Text faction, Text leader) {
    }

    private record TitleSet(Text officer, Text member, Map<String, Step> levels) {
    }

    private final Map<String, TitleSet> sets;

    private FactionTitles(Map<String, TitleSet> sets) {
        this.sets = sets;
    }

    public static @NotNull FactionTitles defaults() {
        return new FactionTitles(Map.of());
    }

    /** Loads leniently: missing titles fall back to the default entry, then to plain English words. */
    public static @NotNull FactionTitles load(@NotNull ConfigurationSection config) {
        Map<String, TitleSet> sets = new HashMap<>();
        ConfigurationSection alliances = config.getConfigurationSection("alliances");
        if (alliances == null) {
            return defaults();
        }
        for (String id : alliances.getKeys(false)) {
            ConfigurationSection entry = alliances.getConfigurationSection(id);
            if (entry == null) {
                continue;
            }
            Map<String, Step> levels = new HashMap<>();
            for (String level : LEVELS) {
                levels.put(level, new Step(text(entry, "levels." + level + ".faction"), text(entry, "levels." + level + ".leader")));
            }
            sets.put(id, new TitleSet(text(entry, "officer"), text(entry, "member"), levels));
        }
        return new FactionTitles(sets);
    }

    private static @Nullable Text text(ConfigurationSection entry, String path) {
        String en = entry.getString(path + ".en", "");
        return en.isBlank() ? null : new Text(en, entry.getString(path + ".de", ""));
    }

    public static @NotNull List<String> validate(@NotNull ConfigurationSection config) {
        List<String> errors = new ArrayList<>();
        ConfigurationSection alliances = config.getConfigurationSection("alliances");
        if (alliances == null) {
            return List.of("Missing 'alliances'.");
        }
        if (!alliances.isConfigurationSection(DEFAULT)) {
            errors.add("Missing 'alliances.default'.");
        }
        for (String id : alliances.getKeys(false)) {
            if (!id.equals(DEFAULT) && !id.matches("\\d{1,9}")) {
                errors.add("alliances." + id + ": use an alliance ID or 'default'.");
            }
            validateText(alliances, id + ".officer", errors);
            validateText(alliances, id + ".member", errors);
            for (String level : LEVELS) {
                validateText(alliances, id + ".levels." + level + ".faction", errors);
                validateText(alliances, id + ".levels." + level + ".leader", errors);
            }
        }
        return errors;
    }

    private static void validateText(ConfigurationSection alliances, String path, List<String> errors) {
        for (String language : List.of("en", "de")) {
            String value = alliances.getString(path + "." + language, "");
            if (value.isBlank()) {
                errors.add("Missing 'alliances." + path + "." + language + "'.");
            } else if (value.length() > MAX_LENGTH) {
                errors.add("alliances." + path + "." + language + " must not be longer than " + MAX_LENGTH + " characters.");
            }
        }
    }

    /** @return what the faction calls itself at its level, such as "County" */
    public @NotNull String faction(@NotNull Faction faction, @NotNull Locale locale) {
        return faction(allianceId(faction), level(faction.getLevel()), locale);
    }

    /** @return the title of a faction member, such as "Count" */
    public @NotNull String rank(@NotNull Faction faction, @NotNull UUID member, @NotNull Locale locale) {
        if (faction.isAdmin(member)) {
            return leader(allianceId(faction), level(faction.getLevel()), locale);
        }
        return faction.isMod(member) ? officer(allianceId(faction), locale) : member(allianceId(faction), locale);
    }

    private static String allianceId(Faction faction) {
        return faction.getAlliance() == null ? DEFAULT : String.valueOf(faction.getAlliance().getId());
    }

    private static String level(FactionLevel level) {
        return level.name().toLowerCase(Locale.ROOT);
    }

    /* By ID, so they can be tested without a server */

    @NotNull String faction(@NotNull String alliance, @NotNull String level, @NotNull Locale locale) {
        return find(alliance, set -> set.levels().get(level).faction(), "Faction").get(locale);
    }

    @NotNull String leader(@NotNull String alliance, @NotNull String level, @NotNull Locale locale) {
        return find(alliance, set -> set.levels().get(level).leader(), "Leader").get(locale);
    }

    @NotNull String officer(@NotNull String alliance, @NotNull Locale locale) {
        return find(alliance, TitleSet::officer, "Officer").get(locale);
    }

    @NotNull String member(@NotNull String alliance, @NotNull Locale locale) {
        return find(alliance, TitleSet::member, "Member").get(locale);
    }

    private Text find(String alliance, java.util.function.Function<TitleSet, Text> title, String fallback) {
        for (String id : List.of(alliance, DEFAULT)) {
            TitleSet set = sets.get(id);
            Text text = set == null ? null : title.apply(set);
            if (text != null) {
                return text;
            }
        }
        return new Text(fallback, "");
    }
}

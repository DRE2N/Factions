package de.erethon.factions.meta;

import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Content configuration for the world-boss timetable, stored in {@code war/metas.yml}.
 * <p>
 * Each meta names the QuestsXL event that opens its event chain and the times of day it starts.
 * Starts that fall into a war phase with PvP are skipped, so metas never compete with war nights.
 */
public record MetaTimetableConfig(boolean enabled, int announceMinutes, boolean skipWarNights,
                                  Map<String, Meta> metas) {

    public static final int MIN_DURATION = 15;
    public static final int MAX_DURATION = 180;
    private static final Pattern ID = Pattern.compile("[a-z0-9_]+");
    private static final Pattern EVENT_ID = Pattern.compile("[a-zA-Z0-9_-]+");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    /**
     * @param alliance the alliance whose region hosts the meta, or -1 for neutral ground
     */
    public record Meta(String id, int alliance, String nameEn, String nameDe, String event,
                       int durationMinutes, List<LocalTime> times) {
        public String name(boolean german) {
            return german && !nameDe.isBlank() ? nameDe : nameEn;
        }
    }

    public static @NotNull MetaTimetableConfig empty() {
        return new MetaTimetableConfig(false, 10, true, Map.of());
    }

    /** Lenient loader: invalid metas and times are skipped. Use {@link #validate} to report problems. */
    public static @NotNull MetaTimetableConfig load(@NotNull ConfigurationSection config) {
        Map<String, Meta> metas = new LinkedHashMap<>();
        ConfigurationSection section = config.getConfigurationSection("metas");
        if (section != null) {
            for (String id : section.getKeys(false)) {
                ConfigurationSection entry = section.getConfigurationSection(id);
                if (entry == null || !ID.matcher(id).matches()) continue;
                String event = entry.getString("event", "");
                String nameEn = entry.getString("name.en", "");
                if (!EVENT_ID.matcher(event).matches() || nameEn.isBlank()) continue;
                List<LocalTime> times = new ArrayList<>();
                for (String raw : entry.getStringList("times")) {
                    LocalTime time = parse(raw);
                    if (time != null && !times.contains(time)) times.add(time);
                }
                Collections.sort(times);
                if (times.isEmpty()) continue;
                metas.put(id, new Meta(id, Math.max(-1, entry.getInt("alliance", -1)), nameEn,
                        entry.getString("name.de", ""), event,
                        Math.clamp(entry.getInt("durationMinutes", 75), MIN_DURATION, MAX_DURATION), List.copyOf(times)));
            }
        }
        return new MetaTimetableConfig(config.getBoolean("enabled", true),
                Math.clamp(config.getInt("announceMinutes", 10), 0, 60),
                config.getBoolean("skipWarNights", true), Collections.unmodifiableMap(metas));
    }

    /** Problems the content team must fix; an empty list means the file is valid. */
    public static @NotNull List<String> validate(@NotNull ConfigurationSection config) {
        List<String> problems = new ArrayList<>();
        for (String key : List.of("enabled", "skipWarNights")) {
            if (config.contains(key) && !config.isBoolean(key)) problems.add(key + " must be true or false.");
        }
        if (config.contains("announceMinutes") && (!config.isInt("announceMinutes")
                || config.getInt("announceMinutes") < 0 || config.getInt("announceMinutes") > 60)) {
            problems.add("announceMinutes must be a whole number between 0 and 60.");
        }
        ConfigurationSection section = config.getConfigurationSection("metas");
        if (section == null) {
            if (config.contains("metas")) problems.add("metas must be a mapping.");
            return problems;
        }
        Set<String> events = new HashSet<>();
        Map<Integer, String> perAlliance = new LinkedHashMap<>();
        for (String id : section.getKeys(false)) {
            String where = "metas." + id;
            if (!ID.matcher(id).matches()) problems.add(where + ": id may only contain lowercase letters, digits and underscores.");
            ConfigurationSection entry = section.getConfigurationSection(id);
            if (entry == null) {
                problems.add(where + " must be a section.");
                continue;
            }
            if (entry.getString("name.en", "").isBlank()) problems.add(where + ".name.en is required.");
            String event = entry.getString("event", "");
            if (!EVENT_ID.matcher(event).matches()) {
                problems.add(where + ".event must be a QuestsXL event ID.");
            } else if (!events.add(event)) {
                problems.add(where + ".event '" + event + "' is already used by another meta.");
            }
            if (entry.contains("alliance") && (!entry.isInt("alliance") || entry.getInt("alliance") < -1)) {
                problems.add(where + ".alliance must be an alliance ID or -1 for neutral ground.");
            } else {
                int alliance = entry.getInt("alliance", -1);
                String other = alliance < 0 ? null : perAlliance.putIfAbsent(alliance, id);
                if (other != null) problems.add(where + ": alliance " + alliance + " already has the meta " + other + ".");
            }
            int duration = entry.getInt("durationMinutes", 75);
            if ((entry.contains("durationMinutes") && !entry.isInt("durationMinutes")) || duration < MIN_DURATION || duration > MAX_DURATION) {
                problems.add(where + ".durationMinutes must be a whole number between " + MIN_DURATION + " and " + MAX_DURATION + ".");
            }
            List<String> raw = entry.getStringList("times");
            if (raw.isEmpty()) problems.add(where + ".times needs at least one start time (HH:mm).");
            List<LocalTime> times = new ArrayList<>();
            for (String value : raw) {
                LocalTime time = parse(value);
                if (time == null) problems.add(where + ".times: '" + value + "' is not a time like 18:30.");
                else if (times.contains(time)) problems.add(where + ".times: " + value + " is listed twice.");
                else times.add(time);
            }
            Collections.sort(times);
            for (int i = 1; i < times.size(); i++) {
                long gap = java.time.Duration.between(times.get(i - 1), times.get(i)).toMinutes();
                if (gap < duration) {
                    problems.add(where + ".times: " + times.get(i - 1) + " and " + times.get(i)
                            + " are closer than the duration of " + duration + " minutes.");
                }
            }
        }
        return problems;
    }

    private static LocalTime parse(String raw) {
        try {
            return LocalTime.parse(raw.trim(), TIME);
        } catch (DateTimeParseException | NullPointerException exception) {
            return null;
        }
    }
}

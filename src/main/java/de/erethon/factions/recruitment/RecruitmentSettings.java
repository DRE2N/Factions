package de.erethon.factions.recruitment;

import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.TimeUnit;

/** Limits for posters and join requests, from the {@code recruitment} section of the main configuration. */
public record RecruitmentSettings(int maximumPosterChars, int maximumMessageChars, int maximumOpenRequests,
                                  int requestDays, int declinedHours, int hideInactiveAfterDays) {

    public static final RecruitmentSettings DEFAULT = new RecruitmentSettings(400, 200, 3, 14, 24, 14);

    public static @NotNull RecruitmentSettings load(@Nullable ConfigurationSection section) {
        if (section == null) return DEFAULT;
        return new RecruitmentSettings(
                Math.max(1, section.getInt("maximumPosterChars", DEFAULT.maximumPosterChars)),
                Math.max(1, section.getInt("maximumMessageChars", DEFAULT.maximumMessageChars)),
                Math.max(1, section.getInt("maximumOpenRequests", DEFAULT.maximumOpenRequests)),
                Math.max(1, section.getInt("requestDays", DEFAULT.requestDays)),
                Math.max(0, section.getInt("declinedHours", DEFAULT.declinedHours)),
                Math.max(0, section.getInt("hideInactiveAfterDays", DEFAULT.hideInactiveAfterDays)));
    }

    long requestMillis() {
        return TimeUnit.DAYS.toMillis(requestDays);
    }

    long declinedMillis() {
        return TimeUnit.HOURS.toMillis(declinedHours);
    }
}

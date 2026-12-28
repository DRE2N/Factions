package de.erethon.factions.war.campaign;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Things players do that earn contribution track points. The points per event come from
 * {@code tracks.points} in {@code war/campaign.yml}.
 */
public enum TrackEvent {

    KILL("kill", WarTrack.FRONT, 10),
    CAPTURE("capture", WarTrack.FRONT, 25),
    ESCORT("escort", WarTrack.LOGISTICS, 20),
    RAID("raid", WarTrack.LOGISTICS, 30),
    /** Per 10 goods given to the war chest or the war effort board. */
    DONATION("donation", WarTrack.HOMEFRONT, 1),
    /** For everyone with a share in a finished town project. */
    PROJECT("project", WarTrack.CRAFT, 50),
    REPAIR("repair", WarTrack.CRAFT, 15);

    private final String key;
    private final WarTrack track;
    private final int defaultPoints;

    TrackEvent(String key, WarTrack track, int defaultPoints) {
        this.key = key;
        this.track = track;
        this.defaultPoints = defaultPoints;
    }

    public @NotNull String key() {
        return key;
    }

    public @NotNull WarTrack track() {
        return track;
    }

    public int defaultPoints() {
        return defaultPoints;
    }

    public static @Nullable TrackEvent byKey(@Nullable String key) {
        for (TrackEvent event : values()) {
            if (event.key.equals(key)) {
                return event;
            }
        }
        return null;
    }
}

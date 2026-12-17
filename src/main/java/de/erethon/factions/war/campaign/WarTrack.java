package de.erethon.factions.war.campaign;

import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * The four contribution tracks of a war season. Players earn points per track and reach titles.
 */
public enum WarTrack {

    /** Fighting at the front: kills and captures. */
    FRONT,
    /** Supply lines: escorting and raiding caravans. */
    LOGISTICS,
    /** Home front: goods given to the war chest and the war effort board. */
    HOMEFRONT,
    /** Crafts: building materials and front repairs. */
    CRAFT;

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static @Nullable WarTrack byKey(@Nullable String key) {
        for (WarTrack track : values()) {
            if (track.key().equalsIgnoreCase(key)) {
                return track;
            }
        }
        return null;
    }
}

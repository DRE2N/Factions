package de.erethon.factions.war.edict;

import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/** Which alliances an edict applies to, seen from the emperor (last season's winner). */
public enum EdictTarget {
    EMPEROR,
    OTHERS,
    ALL;

    public boolean appliesTo(boolean emperor) {
        return switch (this) {
            case EMPEROR -> emperor;
            case OTHERS -> !emperor;
            case ALL -> true;
        };
    }

    public static @Nullable EdictTarget parse(@Nullable String name) {
        if (name == null) {
            return null;
        }
        try {
            return valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}

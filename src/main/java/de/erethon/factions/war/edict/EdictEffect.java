package de.erethon.factions.war.edict;

import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * What an imperial edict changes. Every effect reads one number, {@code value}, whose meaning and
 * allowed range depend on the effect. The ranges are what {@link EdictConfig#validate} enforces and
 * what the Hermes editor mirrors.
 */
public enum EdictEffect {

    /** Adds {@code value} to the production rate of faction towns (0.10 = +10 %). */
    PRODUCTION(-0.5, 0.5, true),
    /** Adds {@code value} to the region tax rate (0.10 = +10 %). The surplus paid by non-emperor towns goes to the emperor's treasury. */
    REGION_TAX(-0.5, 0.5, true),
    /** Adds {@code value} to front upgrade costs (-0.10 = 10 % cheaper). */
    UPGRADE_COST(-0.5, 0.5, true),
    /** Adds {@code value} to the war score of captures (0.10 = +10 %). */
    CAPTURE_SCORE(-0.5, 0.5, true),
    /** Charges {@code value} herone per portal teleport; the toll goes to the emperor's treasury. */
    PORTAL_TOLL(0, 1000, false),
    /** No mechanical effect: a statue, banner or title. */
    COSMETIC(0, 0, false);

    private final double min;
    private final double max;
    private final boolean percent;

    EdictEffect(double min, double max, boolean percent) {
        this.min = min;
        this.max = max;
        this.percent = percent;
    }

    public double getMin() {
        return min;
    }

    public double getMax() {
        return max;
    }

    public boolean isPercent() {
        return percent;
    }

    public static @Nullable EdictEffect parse(@Nullable String name) {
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

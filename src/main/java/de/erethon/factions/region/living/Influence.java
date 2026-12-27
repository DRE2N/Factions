package de.erethon.factions.region.living;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/** The shares of the alliances in a region. Together they are always 100. */
public final class Influence {

    public static final double TOTAL = 100;

    /** What an alliance has reached in a region. */
    public enum Standing { STRANGER, TOLERATED, PRESENT, DOMINANT }

    private Influence() {
    }

    /** Gives an alliance more influence, which the others lose in proportion to what they have. */
    public static <A> void add(@NotNull Map<A, Double> shares, @NotNull A alliance, double amount) {
        normalize(shares);
        double before = shares.getOrDefault(alliance, 0.0);
        double after = Math.clamp(before + amount, 0, TOTAL);
        double others = TOTAL - before;
        shares.replaceAll((other, share) -> others <= 0 ? (TOTAL - after) / Math.max(1, shares.size() - 1) : share * (TOTAL - after) / others);
        shares.put(alliance, after);
    }

    /** Moves all shares towards the usual ones: the alliance of the region has {@code homeShare}, the others the same rest. */
    public static <A> void settle(@NotNull Map<A, Double> shares, @Nullable A home, double homeShare, double step) {
        normalize(shares);
        if (shares.size() < 2) return;
        double usual = home == null || !shares.containsKey(home) ? TOTAL / shares.size() : homeShare;
        double rest = home == null || !shares.containsKey(home) ? usual : (TOTAL - homeShare) / (shares.size() - 1);
        double furthest = 0;
        for (var share : shares.entrySet()) furthest = Math.max(furthest, Math.abs((share.getKey().equals(home) ? usual : rest) - share.getValue()));
        if (furthest == 0) return;
        double part = Math.min(1, step / furthest);
        shares.replaceAll((alliance, share) -> share + ((alliance.equals(home) ? usual : rest) - share) * part);
    }

    static <A> void normalize(Map<A, Double> shares) {
        if (shares.isEmpty()) return;
        double sum = shares.values().stream().mapToDouble(share -> Math.max(0, share)).sum();
        shares.replaceAll((alliance, share) -> sum <= 0 ? TOTAL / shares.size() : Math.max(0, share) * TOTAL / sum);
    }

    public static <A> @NotNull Standing standing(@NotNull Map<A, Double> shares, @Nullable A alliance, @NotNull LivingConfig.InfluenceRules rules) {
        double share = alliance == null ? 0 : shares.getOrDefault(alliance, 0.0);
        if (share >= rules.dominant() && shares.values().stream().noneMatch(other -> other > share)) return Standing.DOMINANT;
        if (share >= rules.present()) return Standing.PRESENT;
        return share >= rules.tolerated() ? Standing.TOLERATED : Standing.STRANGER;
    }
}

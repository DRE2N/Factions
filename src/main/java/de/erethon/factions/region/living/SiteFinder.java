package de.erethon.factions.region.living;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Looks for places in the terrain where something can happen: flat, dry, away from buildings and with a character of their own. */
public final class SiteFinder {

    /** What a place is like. Recipes ask for it with a tag of the same name. */
    public enum Kind { ROAD, CLEARING, RIDGE, SHORE, FARM, OPEN }

    public enum Ground { NONE, NATURAL, ROAD, WATER, TREE, FARM, BUILT }

    /** The surface of a region. Outside of it the ground is {@link Ground#NONE}. */
    public interface Terrain {

        int height(int x, int z);

        @NotNull Ground ground(int x, int z);
    }

    public record Found(int x, int y, int z, @NotNull Kind kind, double score) {
    }

    static final int GRID = 8;
    static final int FLAT_RADIUS = 7;
    static final int BUILDING_DISTANCE = 24;
    private static final int MAX_STEP = 3;
    private static final int DIRECTIONS = 12;

    private SiteFinder() {
    }

    /** The best places in an area, with some distance between them and to those already {@code taken}. */
    public static @NotNull List<Found> find(@NotNull Terrain terrain, int minX, int minZ, int maxX, int maxZ, int amount, int distance, @NotNull List<int[]> taken) {
        List<Found> candidates = new ArrayList<>();
        for (int x = Math.floorDiv(minX, GRID) * GRID + GRID / 2; x <= maxX; x += GRID) {
            for (int z = Math.floorDiv(minZ, GRID) * GRID + GRID / 2; z <= maxZ; z += GRID) {
                Found found = rate(terrain, x, z);
                if (found != null) candidates.add(found);
            }
        }
        candidates.sort(Comparator.comparingDouble(Found::score).reversed().thenComparingInt(Found::x).thenComparingInt(Found::z));
        List<int[]> used = new ArrayList<>(taken);
        List<Found> chosen = new ArrayList<>();
        // The same kind counts less every time, so that a region gets a mix.
        int[] kinds = new int[Kind.values().length];
        while (chosen.size() < amount) {
            Found best = null;
            double bestScore = 0;
            for (Found candidate : candidates) {
                double score = candidate.score() / (1 + kinds[candidate.kind().ordinal()]);
                if (score <= bestScore) continue;
                boolean near = used.stream().anyMatch(place -> square(place[0] - candidate.x()) + square(place[1] - candidate.z()) < square(distance));
                if (near) continue;
                best = candidate;
                bestScore = score;
            }
            if (best == null) break;
            chosen.add(best);
            used.add(new int[]{best.x(), best.z()});
            kinds[best.kind().ordinal()]++;
        }
        return chosen;
    }

    private static double square(double value) {
        return value * value;
    }

    /** Whether there is room for a fight around a point: even, natural ground without anything built close by. */
    public static boolean isUsable(@NotNull Terrain terrain, int x, int z) {
        int height = terrain.height(x, z);
        for (int dx = -FLAT_RADIUS; dx <= FLAT_RADIUS; dx++) {
            for (int dz = -FLAT_RADIUS; dz <= FLAT_RADIUS; dz++) {
                if (dx * dx + dz * dz > FLAT_RADIUS * FLAT_RADIUS) continue;
                Ground ground = terrain.ground(x + dx, z + dz);
                if (ground != Ground.NATURAL || Math.abs(terrain.height(x + dx, z + dz) - height) > MAX_STEP) return false;
            }
        }
        for (int radius = FLAT_RADIUS + 3; radius <= BUILDING_DISTANCE; radius += 4) {
            for (int direction = 0; direction < DIRECTIONS * 2; direction++) {
                if (at(terrain, x, z, radius, direction, DIRECTIONS * 2) == Ground.BUILT) return false;
            }
        }
        return true;
    }

    static Found rate(@NotNull Terrain terrain, int x, int z) {
        if (terrain.ground(x, z) != Ground.NATURAL || !isUsable(terrain, x, z)) return null;
        int height = terrain.height(x, z);
        int road = distance(terrain, x, z, Ground.ROAD, 40);
        int water = distance(terrain, x, z, Ground.WATER, 24);
        int farm = distance(terrain, x, z, Ground.FARM, 32);
        int trees = 0;
        int below = 0;
        for (int direction = 0; direction < DIRECTIONS; direction++) {
            boolean tree = false;
            for (int radius = 10; radius <= 22; radius += 3) tree |= at(terrain, x, z, radius, direction, DIRECTIONS) == Ground.TREE;
            if (tree) trees++;
            int[] far = point(x, z, 26, direction, DIRECTIONS);
            if (terrain.ground(far[0], far[1]) != Ground.NONE && height - terrain.height(far[0], far[1]) >= 6) below++;
        }
        if (road >= 8 && road <= 40) return new Found(x, height, z, Kind.ROAD, 3 + (40 - road) / 40.0);
        if (farm <= 32) return new Found(x, height, z, Kind.FARM, 2.8);
        if (below >= DIRECTIONS / 2) return new Found(x, height, z, Kind.RIDGE, 2 + below / (double) DIRECTIONS);
        if (water <= 24) return new Found(x, height, z, Kind.SHORE, 2.4);
        if (trees >= DIRECTIONS / 2) return new Found(x, height, z, Kind.CLEARING, 2 + trees / (double) DIRECTIONS);
        return new Found(x, height, z, Kind.OPEN, 1);
    }

    private static int distance(Terrain terrain, int x, int z, Ground wanted, int maximum) {
        for (int radius = 2; radius <= maximum; radius += 2) {
            int directions = Math.max(12, radius * 2);
            for (int direction = 0; direction < directions; direction++) {
                if (at(terrain, x, z, radius, direction, directions) == wanted) return radius;
            }
        }
        return Integer.MAX_VALUE;
    }

    private static Ground at(Terrain terrain, int x, int z, int radius, int direction, int directions) {
        int[] point = point(x, z, radius, direction, directions);
        return terrain.ground(point[0], point[1]);
    }

    private static int[] point(int x, int z, int radius, int direction, int directions) {
        double angle = 2 * Math.PI * direction / directions;
        return new int[]{x + (int) Math.round(Math.cos(angle) * radius), z + (int) Math.round(Math.sin(angle) * radius)};
    }
}

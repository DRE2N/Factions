package de.erethon.factions.atmosphere;

import net.kyori.adventure.key.Key;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;

/**
 * The single sounds of the {@link Mood}s. Their recordings are events of the resource pack, atmosphere.voice.[name][number],
 * all equally loud. tools/ambience.py makes them.
 */
enum Voice {

    BEES(3, 22, false),
    BLACKBIRD(4, 9, true),
    BRANCH(4, 8, true),
    CHAFFINCH(3, 5, true),
    CHIFFCHAFF(3, 8, true),
    CICADAS(3, 24, true),
    CRICKETS(3, 24, false),
    CROW(3, 5, true),
    CUCKOO(2, 18, true),
    DRIP(6, 1, true),
    EAGLE(2, 5, true),
    FAR_OWL(3, 20, true),
    FROG(2, 2, false),
    FROGS(3, 24, false),
    GRASSHOPPERS(3, 20, false),
    GULL(4, 7, true),
    LOON(3, 12, false),
    MUD_POT(5, 3, false),
    NIGHTINGALE(5, 9, true),
    NIGHTJAR(2, 11, true),
    OWL(3, 8, true),
    PIGEON(3, 10, true),
    PIPIT(2, 4, true),
    RAVEN(3, 8, true),
    RUMBLE(3, 9, false),
    SONG_ANCIENT(3, 18, true),
    SONG_ARBOR(3, 18, true),
    SONG_BIRCH(3, 18, true),
    SONG_BLOSSOM(3, 18, true),
    SONG_EXALTED(2, 18, true),
    SONG_GREENWOOD(3, 18, true),
    SONG_MEADOW(3, 18, true),
    SONG_PINE(3, 18, true),
    SONG_TAIGA(3, 18, true),
    TREE_CREAK(3, 5, false),
    TRUNK(3, 16, false),
    TWIG(4, 1, false),
    WOLF(3, 8, false),
    WOODPECKER(3, 3, true),
    WREN(1, 7, true);

    /** The loudness of a recording at its loudest moment in LUFS, before the distance. */
    private static final double LOUDNESS = -20;
    /** As in sounds.json. */
    static final int ATTENUATION_DISTANCE = 128;

    private final int recordings;
    private final int seconds;
    private final boolean high;

    Voice(int recordings, int seconds, boolean high) {
        this.recordings = recordings;
        this.seconds = seconds;
        this.high = high;
    }

    int getRecordings() {
        return recordings;
    }

    /** How long the longest recording is. */
    int getSeconds() {
        return seconds;
    }

    /** Whether it comes from the trees or the sky. */
    boolean isHigh() {
        return high;
    }

    /** The numbers start at 1. */
    @NotNull Key getSound(int recording) {
        return Key.key("factions", "atmosphere.voice." + name().toLowerCase(Locale.ROOT) + recording);
    }

    /** The volume at which a voice from this far away arrives with a loudness in LUFS. */
    static double volume(double loudness, double distance) {
        return Math.pow(10, (loudness - LOUDNESS) / 20) / (1 - distance / ATTENUATION_DISTANCE);
    }
}

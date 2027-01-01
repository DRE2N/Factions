package de.erethon.factions.atmosphere;

import net.kyori.adventure.key.Key;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * The atmospheres outside the Dead Lands. A biome belongs to the mood whose tag erethon:atmosphere/[name] lists it.
 * The look itself is in atmosphere.glsl of the resource pack, which counts the moods up to AUTUMN in this order, starting
 * at 1. The biomes play the background sound atmosphere.loop.[name].
 */
public enum Mood {

    EXALTED(35, 80,
            new Call(Voice.SONG_EXALTED, Time.DAY, -47),
            new Call(Voice.BLACKBIRD, Time.DAY, -45),
            new Call(Voice.NIGHTINGALE, Time.NIGHT, -44)),
    ANCIENT(25, 60,
            new Call(Voice.TRUNK, Time.ANY, -46),
            new Call(Voice.TREE_CREAK, Time.ANY, -45),
            new Call(Voice.SONG_ANCIENT, Time.DAY, -49),
            new Call(Voice.RAVEN, Time.DAY, -45),
            new Call(Voice.FAR_OWL, Time.NIGHT, -45)),
    MIRE(18, 45,
            new Call(Voice.FROG, Time.ANY, -44),
            new Call(Voice.RAVEN, Time.DAY, -45),
            new Call(Voice.TREE_CREAK, Time.ANY, -46),
            new Call(Voice.FROGS, Time.NIGHT, -46),
            new Call(Voice.LOON, Time.NIGHT, -45)),
    BATTLEFIELD(30, 80,
            new Call(Voice.CROW, Time.DAY, -44),
            new Call(Voice.RAVEN, Time.DAY, -44),
            new Call(Voice.WOLF, Time.NIGHT, -45)),
    DUST(50, 110,
            new Call(Voice.EAGLE, Time.DAY, -46),
            new Call(Voice.CRICKETS, Time.NIGHT, -49)),
    SNOW(60, 140,
            new Call(Voice.EAGLE, Time.DAY, -46),
            new Call(Voice.WOLF, Time.NIGHT, -45)),
    EMBER(30, 80,
            new Call(Voice.MUD_POT, Time.ANY, -45),
            new Call(Voice.RUMBLE, Time.ANY, -45)),
    BLOOD(25, 60,
            new Call(Voice.TREE_CREAK, Time.ANY, -44),
            new Call(Voice.RAVEN, Time.DAY, -44),
            new Call(Voice.TRUNK, Time.ANY, -45),
            new Call(Voice.OWL, Time.NIGHT, -44)),
    GREENWOOD(18, 45,
            new Call(Voice.SONG_GREENWOOD, Time.DAY, -45),
            new Call(Voice.CHAFFINCH, Time.DAY, -43),
            new Call(Voice.BLACKBIRD, Time.DAY, -43),
            new Call(Voice.TREE_CREAK, Time.ANY, -45),
            new Call(Voice.TWIG, Time.ANY, -47),
            new Call(Voice.OWL, Time.NIGHT, -43),
            new Call(Voice.FAR_OWL, Time.NIGHT, -46),
            new Call(Voice.CRICKETS, Time.NIGHT, -49)),
    ARBOR(18, 45,
            new Call(Voice.PIGEON, Time.DAY, -43),
            new Call(Voice.WOODPECKER, Time.DAY, -43),
            new Call(Voice.SONG_ARBOR, Time.DAY, -46),
            new Call(Voice.BRANCH, Time.ANY, -46),
            new Call(Voice.NIGHTINGALE, Time.NIGHT, -43),
            new Call(Voice.OWL, Time.NIGHT, -43)),
    BIRCH(18, 45,
            new Call(Voice.SONG_BIRCH, Time.DAY, -46),
            new Call(Voice.CHIFFCHAFF, Time.DAY, -45),
            new Call(Voice.TREE_CREAK, Time.ANY, -46),
            new Call(Voice.CRICKETS, Time.NIGHT, -48),
            new Call(Voice.FAR_OWL, Time.NIGHT, -46)),
    TAIGA(22, 55,
            new Call(Voice.CUCKOO, Time.DAY, -46),
            new Call(Voice.RAVEN, Time.DAY, -44),
            new Call(Voice.SONG_TAIGA, Time.DAY, -46),
            new Call(Voice.TRUNK, Time.ANY, -47),
            new Call(Voice.TWIG, Time.ANY, -47),
            new Call(Voice.WOLF, Time.NIGHT, -46),
            new Call(Voice.OWL, Time.NIGHT, -44)),
    PINE(18, 45,
            new Call(Voice.CICADAS, Time.DAY, -50),
            new Call(Voice.TWIG, Time.ANY, -46),
            new Call(Voice.SONG_PINE, Time.DAY, -46),
            new Call(Voice.BRANCH, Time.ANY, -46),
            new Call(Voice.NIGHTJAR, Time.NIGHT, -46),
            new Call(Voice.CRICKETS, Time.NIGHT, -48)),
    BLOSSOM(22, 55,
            new Call(Voice.BEES, Time.DAY, -48),
            new Call(Voice.SONG_BLOSSOM, Time.DAY, -46),
            new Call(Voice.WREN, Time.DAY, -45),
            new Call(Voice.NIGHTINGALE, Time.NIGHT, -43),
            new Call(Voice.CRICKETS, Time.NIGHT, -49)),
    AUTUMN(18, 45,
            new Call(Voice.CROW, Time.DAY, -44),
            new Call(Voice.WOODPECKER, Time.DAY, -44),
            new Call(Voice.BRANCH, Time.ANY, -46),
            new Call(Voice.TWIG, Time.ANY, -47),
            new Call(Voice.OWL, Time.NIGHT, -43)),

    /* Places that are only heard. */

    MEADOW(30, 75,
            new Call(Voice.SONG_MEADOW, Time.DAY, -46),
            new Call(Voice.GRASSHOPPERS, Time.DAY, -50),
            new Call(Voice.CRICKETS, Time.NIGHT, -48)),
    HEATH(40, 90,
            new Call(Voice.PIPIT, Time.DAY, -46),
            new Call(Voice.GRASSHOPPERS, Time.DAY, -50),
            new Call(Voice.NIGHTJAR, Time.NIGHT, -46),
            new Call(Voice.CRICKETS, Time.NIGHT, -49)),
    HEIGHTS(50, 120,
            new Call(Voice.EAGLE, Time.DAY, -45),
            new Call(Voice.PIPIT, Time.DAY, -45)),
    BROOK(40, 90,
            new Call(Voice.WREN, Time.DAY, -43),
            new Call(Voice.BLACKBIRD, Time.DAY, -43),
            new Call(Voice.FROG, Time.NIGHT, -44)),
    RIVER(50, 110,
            new Call(Voice.PIGEON, Time.DAY, -42),
            new Call(Voice.FROG, Time.NIGHT, -44)),
    WATERFALL(0, 0),
    LAKE(40, 90,
            new Call(Voice.FROG, Time.ANY, -44),
            new Call(Voice.LOON, Time.NIGHT, -43),
            new Call(Voice.FROGS, Time.NIGHT, -47)),
    COAST(50, 110,
            new Call(Voice.GULL, Time.DAY, -44)),
    CAVE(20, 60,
            new Call(Voice.DRIP, Time.ANY, -48));

    enum Time {
        DAY, NIGHT, ANY;

        boolean includes(boolean day) {
            return this == ANY || this == DAY == day;
        }
    }

    /** A voice that is heard in a mood, with its loudness for the player in LUFS. The background is at about -57. */
    record Call(@NotNull Voice voice, @NotNull Time time, int loudness) {
    }

    private final int minPause;
    private final int maxPause;
    private final List<Call> calls;

    Mood(int minPause, int maxPause, Call... calls) {
        this.minPause = minPause;
        this.maxPause = maxPause;
        this.calls = List.of(calls);
    }

    /** The number the shader knows this mood by. 0 is a place without a look of its own. */
    int getId() {
        return compareTo(AUTUMN) <= 0 ? ordinal() + 1 : 0;
    }

    @NotNull Key getBiomeTag() {
        return Key.key("erethon", "atmosphere/" + name().toLowerCase(Locale.ROOT));
    }

    /** Whether its voices reach a place with this much light from the sky. Closed rooms are silent. */
    boolean isHeard(int skyLight) {
        return skyLight >= 5 || this == CAVE;
    }

    /** Seconds of silence between two voices. */
    double pause(double random) {
        return minPause + random * (maxPause - minPause);
    }

    /** Picks a voice for the time of day, but not the last one again if there are others. null if none is heard now. */
    @Nullable Call pickCall(boolean day, @Nullable Voice last, double random) {
        List<Call> fitting = calls.stream().filter(call -> call.time().includes(day)).toList();
        List<Call> others = fitting.stream().filter(call -> call.voice() != last).toList();
        List<Call> choice = others.isEmpty() ? fitting : others;
        return choice.isEmpty() ? null : choice.get((int) (random * choice.size()));
    }
}

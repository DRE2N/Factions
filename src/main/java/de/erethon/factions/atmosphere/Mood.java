package de.erethon.factions.atmosphere;

import net.kyori.adventure.key.Key;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Locale;

/**
 * The atmospheres outside the Dead Lands. A biome belongs to the mood whose tag erethon:atmosphere/[name] lists it.
 * The look itself is in atmosphere.glsl of the resource pack, which counts the moods in this order, starting at 1.
 */
public enum Mood {

    EXALTED(16, 40,
            new Voice("chime", Time.ANY, 3, false),
            new Voice("blackbird", Time.DAY, 4, true),
            new Voice("nightingale", Time.NIGHT, 5, true)),
    ANCIENT(15, 38,
            new Voice("blackbird", Time.DAY, 5, true),
            new Voice("tree_creak", Time.ANY, 2, false),
            new Voice("owl", Time.NIGHT, 3, true),
            new Voice("nightingale", Time.NIGHT, 2, true)),
    MIRE(13, 34,
            new Voice("frog", Time.ANY, 4, false),
            new Voice("raven", Time.DAY, 2, true),
            new Voice("tree_creak", Time.ANY, 2, false),
            new Voice("loon", Time.NIGHT, 3, false)),
    BATTLEFIELD(20, 50,
            new Voice("crow", Time.DAY, 4, true),
            new Voice("raven", Time.DAY, 2, true),
            new Voice("gust", Time.ANY, 3, false),
            new Voice("wolf", Time.NIGHT, 2, false)),
    DUST(18, 45,
            new Voice("cicada", Time.DAY, 4, false),
            new Voice("eagle", Time.DAY, 2, true),
            new Voice("gust", Time.ANY, 2, false),
            new Voice("cricket", Time.NIGHT, 5, false)),
    SNOW(20, 50,
            new Voice("gust", Time.ANY, 4, false),
            new Voice("eagle", Time.DAY, 2, true),
            new Voice("wolf", Time.NIGHT, 3, false)),
    EMBER(13, 34,
            new Voice("rumble", Time.ANY, 3, false),
            new Voice("mud_pot", Time.ANY, 4, false)),
    BLOOD(18, 45,
            new Voice("tree_creak", Time.ANY, 3, false),
            new Voice("raven", Time.DAY, 2, true),
            new Voice("owl", Time.NIGHT, 2, true),
            new Voice("wolf", Time.NIGHT, 2, false)),
    GREENWOOD(14, 36,
            new Voice("chaffinch", Time.DAY, 4, true),
            new Voice("blackbird", Time.DAY, 2, true),
            new Voice("pigeon", Time.DAY, 3, true),
            new Voice("tree_creak", Time.ANY, 1, false),
            new Voice("owl", Time.NIGHT, 3, true),
            new Voice("cricket", Time.NIGHT, 2, false)),
    ARBOR(14, 36,
            new Voice("blackbird", Time.DAY, 4, true),
            new Voice("woodpecker", Time.DAY, 2, true),
            new Voice("wren", Time.DAY, 2, true),
            new Voice("pigeon", Time.DAY, 2, true),
            new Voice("tree_creak", Time.ANY, 1, false),
            new Voice("nightingale", Time.NIGHT, 4, true),
            new Voice("owl", Time.NIGHT, 1, true)),
    BIRCH(14, 36,
            new Voice("chiffchaff", Time.DAY, 4, true),
            new Voice("chaffinch", Time.DAY, 3, true),
            new Voice("breeze", Time.ANY, 1, true),
            new Voice("owl", Time.NIGHT, 2, true),
            new Voice("cricket", Time.NIGHT, 2, false)),
    TAIGA(18, 46,
            new Voice("woodpecker", Time.DAY, 4, true),
            new Voice("raven", Time.DAY, 2, true),
            new Voice("breeze", Time.ANY, 2, true),
            new Voice("tree_creak", Time.ANY, 2, false),
            new Voice("owl", Time.NIGHT, 3, true),
            new Voice("wolf", Time.NIGHT, 2, false)),
    PINE(16, 40,
            new Voice("cicada", Time.DAY, 4, true),
            new Voice("pigeon", Time.DAY, 2, true),
            new Voice("breeze", Time.ANY, 2, true),
            new Voice("cricket", Time.NIGHT, 4, false),
            new Voice("nightjar", Time.NIGHT, 3, true)),
    BLOSSOM(14, 36,
            new Voice("chiffchaff", Time.DAY, 3, true),
            new Voice("blackbird", Time.DAY, 2, true),
            new Voice("frog", Time.ANY, 2, false),
            new Voice("nightingale", Time.NIGHT, 4, true),
            new Voice("cricket", Time.NIGHT, 2, false)),
    AUTUMN(18, 46,
            new Voice("crow", Time.DAY, 2, true),
            new Voice("woodpecker", Time.DAY, 2, true),
            new Voice("chaffinch", Time.DAY, 1, true),
            new Voice("breeze", Time.ANY, 2, true),
            new Voice("tree_creak", Time.ANY, 1, false),
            new Voice("owl", Time.NIGHT, 3, true));

    enum Time {
        DAY, NIGHT, ANY;

        boolean includes(boolean day) {
            return this == ANY || this == DAY == day;
        }
    }

    /** A single sound from somewhere around the player. High ones come from the trees or the sky. */
    record Voice(@NotNull Key sound, @NotNull Time time, int weight, boolean high) {

        Voice(String name, Time time, int weight, boolean high) {
            this(Key.key("factions", "atmosphere.voice." + name), time, weight, high);
        }
    }

    private final int minPause;
    private final int maxPause;
    private final List<Voice> voices;

    Mood(int minPause, int maxPause, Voice... voices) {
        this.minPause = minPause;
        this.maxPause = maxPause;
        this.voices = List.of(voices);
    }

    /** The number the shader knows this mood by. 0 is a place without one. */
    int getId() {
        return ordinal() + 1;
    }

    @NotNull Key getBiomeTag() {
        return Key.key("erethon", "atmosphere/" + name().toLowerCase(Locale.ROOT));
    }

    /** Seconds between two voices. */
    double pause(double random) {
        return minPause + random * (maxPause - minPause);
    }

    /** Picks a voice for the time of day. Every mood has one that is heard at any time. */
    @NotNull Voice pickVoice(boolean day, double random) {
        List<Voice> fitting = voices.stream().filter(voice -> voice.time().includes(day)).toList();
        double rest = random * fitting.stream().mapToInt(Voice::weight).sum();
        for (Voice voice : fitting) {
            rest -= voice.weight();
            if (rest < 0) {
                return voice;
            }
        }
        return fitting.getLast();
    }
}

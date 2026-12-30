package de.erethon.factions.atmosphere;

/**
 * The time of day as the shader gets it. The client only knows the game time, so a running clock sends its distance to that, which stays the same.
 * Where the time of day stands still that distance would change every tick, so the time itself is sent, marked with {@link #FIXED}.
 */
final class SkyClock {

    /** Marks a value as the time of day itself. Also known to atmosphere.glsl. */
    static final int FIXED = 1 << 16;
    private static final int DAY = 24000;
    /** Smaller differences between the clocks come from the server reading them at different moments. */
    private static final int TOLERANCE = 20;

    private boolean started;
    private boolean fixed;
    private int time, offset;

    void reset() {
        started = false;
        fixed = false;
    }

    /** @return the value for the shader. It only changes if the last one does not fit anymore */
    int update(long playerTime, long gameTime) {
        int newTime = (int) Math.floorMod(playerTime, (long) DAY), newOffset = (int) Math.floorMod(playerTime - gameTime, (long) DAY);
        int fixedDrift = drift(newTime, time), runningDrift = drift(newOffset, offset);
        if (!started || (fixed ? fixedDrift : runningDrift) > TOLERANCE) {
            // Whichever would have fitted better since the last change.
            fixed = started && fixedDrift < runningDrift;
            started = true;
            time = newTime;
            offset = newOffset;
        }
        return fixed ? FIXED | time : offset;
    }

    private static int drift(int a, int b) {
        return Math.abs(Math.floorMod(a - b + DAY / 2, DAY) - DAY / 2);
    }
}

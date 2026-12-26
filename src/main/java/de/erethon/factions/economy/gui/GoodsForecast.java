package de.erethon.factions.economy.gui;

import de.erethon.factions.economy.report.ResourceFlowReport;
import org.jetbrains.annotations.Nullable;

/** What the store of one good looks like if every day goes like the last one. */
record GoodsForecast(State state, int days) {
    /** A store that lasts longer than this is nothing to worry about. */
    static final int SHORT_DAYS = 7;

    enum State {
        /** No day has been recorded yet. */
        UNKNOWN,
        /** Somebody needs it and there is nothing left. */
        EMPTY,
        /** Runs out within {@link #SHORT_DAYS}. */
        SHORT,
        /** Shrinks, but slowly. */
        SHRINKING,
        FULL,
        GROWING,
        STEADY,
        /** The town neither has nor needs it. */
        UNUSED
    }

    /** @param unmet if citizens got less of it than they wanted on the last day */
    static GoodsForecast of(int stored, int capacity, @Nullable ResourceFlowReport flow, boolean unmet) {
        if (stored <= 0 && (unmet || flow != null && flow.net() < 0)) return new GoodsForecast(State.EMPTY, 0);
        if (stored > 0 && capacity > 0 && stored >= capacity) return new GoodsForecast(State.FULL, 0);
        if (flow == null) return new GoodsForecast(State.UNKNOWN, 0);
        if (flow.net() < 0) {
            int days = (int) Math.min(999, Math.floor(stored / -flow.net()));
            return new GoodsForecast(days <= SHORT_DAYS ? State.SHORT : State.SHRINKING, days);
        }
        if (flow.net() > 0) return new GoodsForecast(State.GROWING, 0);
        return new GoodsForecast(stored <= 0 && flow.produced() <= 0 && flow.consumed() <= 0 ? State.UNUSED : State.STEADY, 0);
    }

    boolean runningOut() {
        return state == State.EMPTY || state == State.SHORT;
    }
}

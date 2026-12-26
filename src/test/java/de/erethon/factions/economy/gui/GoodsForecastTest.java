package de.erethon.factions.economy.gui;

import de.erethon.factions.economy.gui.GoodsForecast.State;
import de.erethon.factions.economy.report.ResourceFlowReport;
import de.erethon.factions.economy.resource.Resource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GoodsForecastTest {
    private static ResourceFlowReport flow(double made, double used) {
        return new ResourceFlowReport(Resource.BREAD, 0, 100, made, made, 0, used, made - used, false);
    }

    @Test
    void shrinkingStoresAreCountedInDays() {
        assertEquals(new GoodsForecast(State.SHORT, 2), GoodsForecast.of(25, 100, flow(5, 15), false));
        assertEquals(new GoodsForecast(State.SHORT, 0), GoodsForecast.of(5, 100, flow(0, 10), false));
        assertEquals(new GoodsForecast(State.SHRINKING, 9), GoodsForecast.of(90, 100, flow(0, 10), false));
    }

    @Test
    void anEmptyStoreOnlyMattersIfSomebodyNeedsIt() {
        assertEquals(State.EMPTY, GoodsForecast.of(0, 100, flow(0, 0), true).state());
        assertEquals(State.EMPTY, GoodsForecast.of(0, 100, null, true).state());
        assertEquals(State.UNUSED, GoodsForecast.of(0, 100, flow(0, 0), false).state());
        assertEquals(State.STEADY, GoodsForecast.of(0, 100, flow(10, 10), false).state());
    }

    @Test
    void otherStates() {
        assertEquals(State.FULL, GoodsForecast.of(100, 100, flow(10, 20), false).state());
        assertEquals(State.GROWING, GoodsForecast.of(50, 100, flow(20, 10), false).state());
        assertEquals(State.UNKNOWN, GoodsForecast.of(50, 100, null, false).state());
    }
}

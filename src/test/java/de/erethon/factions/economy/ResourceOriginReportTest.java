package de.erethon.factions.economy;

import de.erethon.factions.economy.report.ResourceOriginReport;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ResourceOriginReportTest {
    @Test
    void addsUpBuildingsAndNodesBeforeTheFactors() {
        ResourceOriginReport origin = new ResourceOriginReport(Map.of("a", 30.0, "b", 12.5), 7.5, 0,
                new ResourceOriginReport.Factors(1.2, 1, 1.1, .5));
        assertEquals(50, origin.base(), 1e-9);
        assertEquals(.66, origin.factors().total(), 1e-9);
    }
}

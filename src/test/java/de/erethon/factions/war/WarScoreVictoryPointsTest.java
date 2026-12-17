package de.erethon.factions.war;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WarScoreVictoryPointsTest {

    private static Map<String, Integer> scores(int red, int green, int blue) {
        Map<String, Integer> scores = new LinkedHashMap<>();
        scores.put("red", red);
        scores.put("green", green);
        scores.put("blue", blue);
        return scores;
    }

    @Test
    void splitsPoolProportionallyAndAddsWinnerBonus() {
        Map<String, Integer> result = WarScore.calculateVictoryPoints(scores(500, 300, 200), 10, 2);
        assertEquals(7, result.get("red"));
        assertEquals(3, result.get("green"));
        assertEquals(2, result.get("blue"));
    }

    @Test
    void inactiveAllianceGetsNothing() {
        Map<String, Integer> result = WarScore.calculateVictoryPoints(scores(400, 100, 0), 10, 2);
        assertEquals(10, result.get("red"));
        assertEquals(2, result.get("green"));
        assertEquals(0, result.get("blue"));
    }

    @Test
    void poolIsAlwaysFullyDistributed() {
        Map<String, Integer> result = WarScore.calculateVictoryPoints(scores(1, 1, 1), 10, 0);
        assertEquals(10, result.values().stream().mapToInt(Integer::intValue).sum());
    }

    @Test
    void tieForFirstGetsNoBonus() {
        Map<String, Integer> result = WarScore.calculateVictoryPoints(scores(300, 300, 0), 10, 2);
        assertEquals(5, result.get("red"));
        assertEquals(5, result.get("green"));
        assertEquals(0, result.get("blue"));
    }

    @Test
    void noScoreAwardsNothing() {
        Map<String, Integer> result = WarScore.calculateVictoryPoints(scores(0, 0, 0), 60, 0);
        assertEquals(0, result.values().stream().mapToInt(Integer::intValue).sum());
    }
}

package de.erethon.factions.war;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScoringConfigTest {

    private static YamlConfiguration defaultFile() {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(ScoringConfigTest.class.getClassLoader().getResourceAsStream("defaults/scoring.yml")),
                StandardCharsets.UTF_8));
    }

    @Test
    void defaultFileIsValidAndMatchesBuiltInDefaults() {
        YamlConfiguration file = defaultFile();
        assertEquals(List.of(), ScoringConfig.validate(file));
        ScoringConfig loaded = ScoringConfig.load(file);
        ScoringConfig defaults = ScoringConfig.defaults();
        for (WarObjectiveTier tier : WarObjectiveTier.values()) {
            assertEquals(defaults.getCaptureScore(tier, false), loaded.getCaptureScore(tier, false));
        }
        assertEquals(defaults.getHoldingFactor(), loaded.getHoldingFactor());
        assertEquals(defaults.getHoldScore(), loaded.getHoldScore());
        assertEquals(defaults.getRepeatVictimMinutes(), loaded.getRepeatVictimMinutes());
    }

    @Test
    void leaderBountyRaisesCaptureScore() {
        ScoringConfig config = ScoringConfig.defaults();
        assertEquals(40, config.getCaptureScore(WarObjectiveTier.FORTRESS, false));
        assertEquals(50, config.getCaptureScore(WarObjectiveTier.FORTRESS, true));
    }

    @Test
    void repeatKillsScoreLess() {
        ScoringConfig config = ScoringConfig.defaults();
        assertEquals(3, config.getDefenseKillScore(0));
        assertEquals(1, config.getDefenseKillScore(1));
        assertEquals(0, config.getDefenseKillScore(2));
        assertEquals(1, config.getKillScore(0));
        assertEquals(0, config.getKillScore(1));
    }

    @Test
    void killHistoryCountsOnlyInsideWindow() {
        KillHistory history = new KillHistory();
        UUID killer = UUID.randomUUID();
        UUID victim = UUID.randomUUID();
        assertEquals(0, history.record(killer, victim, 0, 1000));
        assertEquals(1, history.record(killer, victim, 500, 1000));
        assertEquals(1, history.record(killer, victim, 1200, 1000));
        assertEquals(0, history.record(killer, UUID.randomUUID(), 1200, 1000));
    }

    @Test
    void validationReportsBadValues() {
        YamlConfiguration file = defaultFile();
        file.set("holding.factor", "lots");
        file.set("capture.camp", -1);
        file.set("kills.repeatFactor", null);
        List<String> errors = ScoringConfig.validate(file);
        assertEquals(3, errors.size());
        assertTrue(errors.stream().anyMatch(e -> e.contains("holding.factor")));
    }
}

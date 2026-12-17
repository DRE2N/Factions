package de.erethon.factions.alliance;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PopulationConfigTest {

    private static final long DAY = 24L * 60 * 60 * 1000;

    private YamlConfiguration defaultFile() {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(getClass().getClassLoader().getResourceAsStream("defaults/population.yml")),
                StandardCharsets.UTF_8));
    }

    @Test
    void defaultFileIsValid() {
        YamlConfiguration file = defaultFile();
        assertEquals(List.of(), PopulationConfig.validate(file));
        PopulationConfig config = PopulationConfig.load(file);
        assertEquals(14, config.getActiveDays());
        assertEquals(0.40, config.getDominantShare(), 1e-9);
        assertEquals(List.of(), config.getRecruitCommands());
    }

    @Test
    void brokenValuesAreReported() {
        YamlConfiguration file = defaultFile();
        file.set("dominantShare", 0.2);
        file.set("recruit.commands", "give %player% diamond");
        List<String> problems = PopulationConfig.validate(file);
        assertEquals(2, problems.size(), problems.toString());
    }

    @Test
    void smallestNeedsAClearMinimumAndEnoughPlayers() {
        PopulationConfig config = PopulationConfig.defaults();
        assertEquals(3, config.smallest(Map.of(1, 20, 2, 18, 3, 9)));
        assertEquals(-1, config.smallest(Map.of(1, 20, 2, 9, 3, 9)), "tie");
        assertEquals(-1, config.smallest(Map.of(1, 4, 2, 3, 3, 1)), "too few players");
        assertEquals(-1, config.smallest(Map.of(1, 30)), "single alliance");
    }

    @Test
    void dominantAboveShare() {
        PopulationConfig config = PopulationConfig.defaults();
        assertTrue(config.isDominant(Map.of(1, 50, 2, 30, 3, 20), 1));
        assertFalse(config.isDominant(Map.of(1, 40, 2, 30, 3, 30), 1));
        assertFalse(config.isDominant(Map.of(1, 5, 2, 1, 3, 1), 1), "too few players");
    }

    @Test
    void freeSwitchEndsByLevelOrTime() {
        PopulationConfig config = PopulationConfig.defaults();
        long joined = 1_000 * DAY;
        assertTrue(config.isFreeSwitch(joined, joined + 3 * DAY, 5));
        assertTrue(config.isFreeSwitch(joined, joined + 3 * DAY, -1), "level unknown");
        assertFalse(config.isFreeSwitch(joined, joined + 3 * DAY, 10));
        assertFalse(config.isFreeSwitch(joined, joined + 8 * DAY, 5));
        assertFalse(config.isFreeSwitch(0, joined, 1), "never joined");
    }

    @Test
    void allianceIdFromSavedState() {
        assertEquals(2, AlliancePopulation.allianceId("uuid: x\nalliance: 2\nfaction: -1\n"));
        assertEquals(-1, AlliancePopulation.allianceId("uuid: x\n"));
        assertEquals(-1, AlliancePopulation.allianceId(null));
    }
}

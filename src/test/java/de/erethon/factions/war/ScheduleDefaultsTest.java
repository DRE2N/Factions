package de.erethon.factions.war;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class ScheduleDefaultsTest {

    private static final long DAY = 86_400_000L;

    @Test
    void everyDayOfTheDefaultScheduleLastsExactly24Hours() {
        YamlConfiguration config = YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(getClass().getClassLoader().getResourceAsStream("defaults/schedule.yml")), StandardCharsets.UTF_8));
        ConfigurationSection schedule = config.getConfigurationSection("schedule");
        assertNotNull(schedule);
        int scoringWindows = 0;
        for (String week : schedule.getKeys(false)) {
            ConfigurationSection days = schedule.getConfigurationSection(week);
            for (String day : days.getKeys(false)) {
                long total = 0;
                ConfigurationSection stage = days.getConfigurationSection(day);
                while (stage != null) {
                    WarPhase.valueOf(stage.getString("phase").toUpperCase());
                    if ("scoring".equals(stage.getString("phase"))) {
                        scoringWindows++;
                    }
                    total += stage.getLong("duration");
                    stage = stage.getConfigurationSection("next");
                }
                assertEquals(DAY, total, "week " + week + " day " + day);
            }
        }
        assertEquals(3, scoringWindows, "three war nights per week (weeks 1-4 share one section)");
    }

    @Test
    void objectiveDefaultsAreValid() {
        YamlConfiguration file = YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(getClass().getResourceAsStream("/defaults/objectives.yml")), StandardCharsets.UTF_8));
        assertEquals(java.util.List.of(), ObjectiveConfig.validate(file));
    }
}

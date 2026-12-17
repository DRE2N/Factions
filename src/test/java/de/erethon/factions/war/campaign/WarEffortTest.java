package de.erethon.factions.war.campaign;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WarEffortTest {

    private static CampaignConfig config() {
        YamlConfiguration file = new YamlConfiguration();
        file.set("effort.goals.weapons", 100);
        file.set("effort.goals.supplies", 50);
        file.set("effort.tiers", List.of(
                Map.of("name", "One", "factor", 1.0),
                Map.of("name", "Two", "factor", 2.0)));
        file.set("effort.leaderFactor", 1.5);
        file.set("effort.dailyTownCap", 80);
        return CampaignConfig.load(file);
    }

    @Test
    void tiersNeedEveryGoal() {
        CampaignConfig config = config();
        WarEffort effort = new WarEffort();
        effort.add("weapons", 100);
        assertEquals(0, effort.getTier(config, false));
        assertEquals(0.5, effort.getProgressToNext(config, false), 1e-9);
        effort.add("supplies", 50);
        assertEquals(1, effort.getTier(config, false));
        effort.add("weapons", 100);
        effort.add("supplies", 50);
        assertEquals(2, effort.getTier(config, false));
        assertEquals(1.0, effort.getProgressToNext(config, false));
    }

    @Test
    void leaderNeedsMoreFromTheSecondTier() {
        CampaignConfig config = config();
        assertEquals(100, WarEffort.required(config, 100, 0, true));
        assertEquals(300, WarEffort.required(config, 100, 1, true));
        WarEffort effort = new WarEffort();
        effort.add("weapons", 200);
        effort.add("supplies", 100);
        assertEquals(2, effort.getTier(config, false));
        assertEquals(1, effort.getTier(config, true));
        assertEquals(100, effort.getRoom(config, "weapons", true));
        assertEquals(0, effort.getRoom(config, "weapons", false));
        assertEquals(0, effort.getRoom(config, "wine", false));
    }

    @Test
    void bonusTiersAndDailyCapPersist() {
        CampaignConfig config = config();
        WarEffort effort = new WarEffort();
        effort.addBonusTiers(5);
        assertEquals(2, effort.getTier(config, false));
        effort.recordTownGift(7, 60);
        assertEquals(20, effort.getTownAllowance(7, config.getDailyTownCap()));
        assertEquals(80, effort.getTownAllowance(8, config.getDailyTownCap()));
        effort.add("weapons", 42);

        YamlConfiguration saved = new YamlConfiguration();
        saved.set("warEffort", effort.serialize());
        YamlConfiguration reloaded = YamlConfiguration.loadConfiguration(new java.io.StringReader(saved.saveToString()));
        WarEffort loaded = new WarEffort();
        loaded.load(reloaded.getConfigurationSection("warEffort"));
        assertEquals(42, loaded.get("weapons"));
        assertEquals(5, loaded.getBonusTiers());
        assertEquals(20, loaded.getTownAllowance(7, config.getDailyTownCap()));

        loaded.reset();
        assertEquals(0, loaded.get("weapons"));
        assertEquals(0, loaded.getTier(config, false));
    }
}

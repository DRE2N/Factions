package de.erethon.factions.region.living;

import de.erethon.factions.region.living.SiteFinder.Ground;
import de.erethon.factions.region.living.SiteFinder.Kind;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LivingRulesTest {

    private static YamlConfiguration defaults() throws Exception {
        try (var in = LivingRulesTest.class.getResourceAsStream("/defaults/living.yml")) {
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
    }

    @Test
    void defaultsAreValid() throws Exception {
        assertEquals(List.of(), LivingConfig.validate(defaults()));
        LivingConfig config = LivingConfig.load(defaults());
        assertTrue(config.enabled());
        assertEquals(5, config.themes().size());
        assertEquals(4, config.contracts().bands().size());
        assertEquals(11, config.contracts().band(13).from());
        assertEquals(16, config.contracts().band(40).from());
        for (int level = 1; level <= 20; level++) assertTrue(config.themeFor(level, level).fits(level), "level " + level);
        assertEquals("cursed", config.themeFor(60, 3).id());
    }

    @Test
    void reportsMistakesInsteadOfBreaking() throws Exception {
        YamlConfiguration config = defaults();
        config.set("threat.risePerHour", "much");
        config.set("themes.orcs.names", List.of());
        config.set("activeRegions.minimum", 9);
        config.set("contracts.bands", List.of(Map.of("from", 1, "to", 5, "xp", 1, "supplies", 0), Map.of("from", 7, "to", 9, "xp", 1, "supplies", 0)));
        List<String> problems = LivingConfig.validate(config);
        assertEquals(4, problems.size(), problems.toString());
        assertFalse(LivingConfig.load(config).themes().containsKey("orcs"));
        assertNotNull(LivingConfig.load(new YamlConfiguration()));
    }

    @Test
    void threatHasFourSteps() {
        assertEquals(Threat.CALM, Threat.of(24.9));
        assertEquals(Threat.UNEASY, Threat.of(25));
        assertEquals(Threat.THREATENED, Threat.of(74));
        assertEquals(Threat.OCCUPIED, Threat.of(100));
    }

    @Test
    void influenceStaysWhole() throws Exception {
        LivingConfig.InfluenceRules rules = LivingConfig.load(defaults()).influence();
        Map<String, Double> shares = new HashMap<>(Map.of("home", 33.33, "a", 33.33, "b", 33.33));
        for (int i = 0; i < 100; i++) Influence.settle(shares, "home", rules.homeShare(), 1);
        assertEquals(60, shares.get("home"), 0.01);
        assertEquals(20, shares.get("a"), 0.01);
        assertEquals(Influence.Standing.DOMINANT, Influence.standing(shares, "home", rules));
        assertEquals(Influence.Standing.STRANGER, Influence.standing(shares, "a", rules));
        assertEquals(Influence.Standing.STRANGER, Influence.standing(shares, null, rules));

        Influence.add(shares, "a", 35);
        assertEquals(55, shares.get("a"), 0.01);
        assertEquals(100, shares.values().stream().mapToDouble(Double::doubleValue).sum(), 0.01);
        assertEquals(3, shares.get("home") / shares.get("b"), 0.01);
        assertEquals(Influence.Standing.DOMINANT, Influence.standing(shares, "a", rules));
        assertEquals(Influence.Standing.TOLERATED, Influence.standing(shares, "home", rules));

        Influence.add(shares, "a", 500);
        assertEquals(100, shares.get("a"), 0.01);
        Influence.settle(shares, "home", rules.homeShare(), 2);
        assertEquals(98, shares.get("a"), 1.01);
    }

    /** Grass at height 64, with whatever a test puts on it. */
    private static final class Field implements SiteFinder.Terrain {
        private final Map<Long, Ground> grounds = new HashMap<>();
        private final Map<Long, Integer> heights = new HashMap<>();

        private static long key(int x, int z) {
            return (long) x << 32 | z & 0xFFFFFFFFL;
        }

        private Field fill(int x1, int z1, int x2, int z2, Ground ground, int height) {
            for (int x = x1; x <= x2; x++) {
                for (int z = z1; z <= z2; z++) {
                    grounds.put(key(x, z), ground);
                    heights.put(key(x, z), height);
                }
            }
            return this;
        }

        @Override
        public int height(int x, int z) {
            return heights.getOrDefault(key(x, z), 64);
        }

        @Override
        public @NotNull Ground ground(int x, int z) {
            return x < 0 || z < 0 || x > 255 || z > 255 ? Ground.NONE : grounds.getOrDefault(key(x, z), Ground.NATURAL);
        }
    }

    @Test
    void findsPlacesWithCharacterAwayFromBuildings() {
        Field field = new Field().fill(0, 100, 255, 103, Ground.ROAD, 64).fill(60, 60, 75, 75, Ground.BUILT, 70).fill(0, 200, 255, 255, Ground.WATER, 62);
        List<SiteFinder.Found> found = SiteFinder.find(field, 0, 0, 255, 255, 6, 72, List.of(new int[]{200, 120}));
        assertFalse(found.isEmpty());
        assertTrue(found.stream().anyMatch(place -> place.kind() == Kind.ROAD));
        assertTrue(found.stream().anyMatch(place -> place.kind() == Kind.SHORE));
        for (SiteFinder.Found place : found) {
            assertTrue(SiteFinder.isUsable(field, place.x(), place.z()));
            assertTrue(Math.hypot(place.x() - 200, place.z() - 120) >= 72);
            assertTrue(Math.hypot(place.x() - 67, place.z() - 67) > 24, place.toString());
            for (SiteFinder.Found other : found) assertTrue(place == other || Math.hypot(place.x() - other.x(), place.z() - other.z()) >= 72);
        }
    }

    @Test
    void refusesSlopesAndKnowsRidges() {
        assertNull(SiteFinder.rate(new Field().fill(100, 90, 110, 110, Ground.NATURAL, 80), 97, 100));
        assertNull(SiteFinder.rate(new Field().fill(98, 98, 99, 99, Ground.TREE, 70), 100, 100));
        assertEquals(Kind.RIDGE, SiteFinder.rate(new Field().fill(90, 90, 110, 110, Ground.NATURAL, 80), 100, 100).kind());
        Field forest = new Field().fill(80, 80, 120, 120, Ground.TREE, 72).fill(90, 90, 110, 110, Ground.NATURAL, 64);
        assertEquals(Kind.CLEARING, SiteFinder.rate(forest, 100, 100).kind());
        assertEquals(Kind.OPEN, SiteFinder.rate(new Field(), 100, 100).kind());
    }

    private static ContractPlanner.Offer offer(int region, int site, Contract.Task task, boolean foreign, int players, boolean solo) {
        return offer(1, region, site, task, foreign, players, solo);
    }

    private static ContractPlanner.Offer offer(int level, int region, int site, Contract.Task task, boolean foreign, int players, boolean solo) {
        LocalText text = new LocalText("a", "a");
        return new ContractPlanner.Offer(new Contract("", level, level + 4, task, region, task.name(), site, "", foreign, players, solo, 10, text, text), 10);
    }

    @Test
    void contractsKeepTheMix() throws Exception {
        LivingConfig.ContractRules rules = LivingConfig.load(defaults()).contracts();
        List<ContractPlanner.Offer> offers = new ArrayList<>();
        for (int region = 1; region <= 6; region++) {
            for (Contract.Task task : Contract.Task.values()) {
                offers.add(offer(region, region * 10, task, region > 3, 1, true));
                offers.add(offer(region, region * 10 + 1, task, region > 3, 1, false));
                offers.add(offer(region, region * 10 + 2, task, region > 3, 3, false));
            }
        }
        for (long seed = 0; seed < 200; seed++) {
            List<Contract> plan = ContractPlanner.plan(offers, rules, seed);
            assertEquals(plan, ContractPlanner.plan(offers, rules, seed));
            assertEquals(8, plan.size());
            assertEquals(3, plan.stream().filter(Contract::foreign).count());
            assertEquals(3, plan.stream().filter(contract -> contract.players() == 1 && contract.solo()).count());
            assertEquals(2, plan.stream().filter(contract -> contract.players() > 1).count());
            assertTrue(plan.stream().map(Contract::task).distinct().count() >= 4);
        }
        // Better a few that do not fit the mix than an empty board.
        assertEquals(2, ContractPlanner.plan(List.of(offers.get(0), offers.get(4)), rules, 1).size());
        assertEquals(1, ContractPlanner.plan(List.of(offers.get(0), offers.get(3)), rules, 1).size(), "one place cannot have two contracts");
        assertEquals(List.of(), ContractPlanner.plan(List.of(), rules, 1));
    }

    @Test
    void everyLevelHasContracts() throws Exception {
        LivingConfig.ContractRules rules = LivingConfig.load(defaults()).contracts();
        List<ContractPlanner.Offer> offers = new ArrayList<>();
        for (int region = 0; region < 8; region++) {
            for (Contract.Task task : List.of(Contract.Task.HUNT, Contract.Task.SCOUT, Contract.Task.RESCUE, Contract.Task.REPAIR)) {
                for (int site = 0; site < 4; site++) offers.add(offer(1 + region % 4 * 5, region, region * 10 + site, task, region > 3, site == 3 ? 3 : 1, site < 2));
            }
        }
        for (long seed = 0; seed < 200; seed++) {
            List<Contract> plan = ContractPlanner.plan(offers, rules, seed);
            assertEquals(8, plan.size());
            assertTrue(plan.stream().filter(contract -> contract.isInReach(1, rules.reach())).count() >= 2, plan.toString());
            for (int level : List.of(6, 11, 16)) assertTrue(plan.stream().anyMatch(contract -> contract.minLevel() == level), level + ": " + plan);
        }
        assertTrue(offers.get(4 * 4).contract().isInReach(4, 2));
        assertFalse(offers.get(4 * 4).contract().isInReach(3, 2));
    }

    @Test
    void leadersSurviveARestart() throws Exception {
        LivingConfig config = LivingConfig.load(defaults());
        for (int seed = 0; seed < 50; seed++) {
            Leader leader = Leader.create(seed, config.themeFor(8, seed), 12, 100, new Random(seed));
            assertTrue(leader.traits().size() >= 2 && leader.traits().size() <= 3 && leader.traits().stream().distinct().count() == leader.traits().size());
            leader.hold();
            leader.moveTo(13, 102);
            YamlConfiguration saved = new YamlConfiguration();
            leader.save(saved);
            YamlConfiguration read = new YamlConfiguration();
            read.loadFromString(saved.saveToString());
            Leader loaded = Leader.load(read);
            assertEquals(leader.fullName(java.util.Locale.GERMAN), loaded.fullName(java.util.Locale.GERMAN));
            assertEquals(leader.traits(), loaded.traits());
            assertEquals(13, loaded.region());
            assertEquals(1, loaded.moves());
            assertEquals(1, loaded.held());
            assertEquals(100, loaded.since());
        }
    }
}

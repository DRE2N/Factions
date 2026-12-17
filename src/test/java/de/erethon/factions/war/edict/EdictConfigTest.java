package de.erethon.factions.war.edict;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EdictConfigTest {

    private static YamlConfiguration defaultFile() {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(EdictConfigTest.class.getClassLoader().getResourceAsStream("defaults/edicts.yml")),
                StandardCharsets.UTF_8));
    }

    @Test
    void defaultFileIsValid() {
        YamlConfiguration file = defaultFile();
        assertEquals(List.of(), EdictConfig.validate(file));
        EdictConfig config = EdictConfig.load(file);
        assertEquals(2, config.getEdictsPerReign());
        assertEquals(0.15, config.getRevengeDiscount(), 1e-9);
        assertTrue(config.getVotable().size() >= 4, "the design asks for at least 4 votable edicts");
        assertEquals(List.of("legacy"), config.getAlways().stream().map(Edict::id).toList());
        // Every mechanical effect is represented at least once in the default pool.
        for (EdictEffect effect : EdictEffect.values()) {
            assertTrue(config.getEdicts().values().stream().anyMatch(edict -> edict.effect() == effect), effect.name());
        }
    }

    @Test
    void targetsSplitEmperorAndOthers() {
        assertTrue(EdictTarget.EMPEROR.appliesTo(true));
        assertFalse(EdictTarget.EMPEROR.appliesTo(false));
        assertTrue(EdictTarget.OTHERS.appliesTo(false));
        assertFalse(EdictTarget.OTHERS.appliesTo(true));
        assertTrue(EdictTarget.ALL.appliesTo(true) && EdictTarget.ALL.appliesTo(false));
    }

    @Test
    void validationReportsBrokenEdicts() {
        YamlConfiguration file = new YamlConfiguration();
        file.set("edictsPerReign", 4);
        file.set("edicts.Bad-Id.name.en", "Bad");
        file.set("edicts.Bad-Id.description.en", "Bad");
        file.set("edicts.Bad-Id.effect", "PRODUCTION");
        file.set("edicts.too_much.name.en", "Too much");
        file.set("edicts.too_much.description.en", "Too much");
        file.set("edicts.too_much.effect", "PRODUCTION");
        file.set("edicts.too_much.value", 2.0);
        file.set("edicts.unknown.name.en", "Unknown");
        file.set("edicts.unknown.effect", "TELEPORT");
        file.set("edicts.unknown.target", "NOBODY");
        file.set("edicts.unknown.icon", "NOT_A_BLOCK");
        List<String> problems = EdictConfig.validate(file);
        assertTrue(problems.stream().anyMatch(p -> p.contains("Bad-Id: id")), problems.toString());
        assertTrue(problems.stream().anyMatch(p -> p.contains("too_much.value")), problems.toString());
        assertTrue(problems.stream().anyMatch(p -> p.contains("unknown.effect")), problems.toString());
        assertTrue(problems.stream().anyMatch(p -> p.contains("unknown.target")), problems.toString());
        assertTrue(problems.stream().anyMatch(p -> p.contains("unknown.icon")), problems.toString());
        assertTrue(problems.stream().anyMatch(p -> p.contains("unknown.description.en")), problems.toString());
        assertTrue(problems.stream().anyMatch(p -> p.startsWith("At least 4")), problems.toString());

        // The lenient loader skips what it cannot use and clamps the rest.
        EdictConfig loaded = EdictConfig.load(file);
        assertEquals(List.of("too_much"), List.copyOf(loaded.getEdicts().keySet()));
        assertEquals(0.5, loaded.getEdict("too_much").value(), 1e-9);
    }
}

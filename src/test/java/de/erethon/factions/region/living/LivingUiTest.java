package de.erethon.factions.region.living;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LivingUiTest {

    @Test
    void pagesHoldSix() {
        assertEquals(0, LivingUi.clampPage(3, 6));
        assertEquals(1, LivingUi.clampPage(3, 7));
        assertEquals(0, LivingUi.clampPage(-1, 7));
        assertEquals(0, LivingUi.clampPage(0, 0));
    }

    @Test
    void everyTaskAndTraitHasItsIcon() {
        for (Contract.Task task : Contract.Task.values()) assertTrue(new File("src/main/rhea/icons/" + LivingUi.icon(task) + ".svg").isFile(), task.name());
        for (LeaderTrait trait : LeaderTrait.values()) assertTrue(new File("src/main/rhea/icons/" + LivingUi.icon(trait) + ".svg").isFile(), trait.name());
    }

    /** Labels are looked up by name, so a missing one would only be noticed in the game. */
    @Test
    void labelsExist() throws IOException {
        String source = Files.readString(Path.of("src/main/java/de/erethon/factions/region/living/LivingUi.java"));
        List<String> keys = Pattern.compile("tr\\((?:player|clicker), [^)]*?\\)").matcher(source).results()
                .flatMap(call -> Pattern.compile("\"([a-z_]+)\"").matcher(call.group()).results().map(key -> key.group(1))).toList();
        assertTrue(keys.size() > 15);
        for (String language : List.of("english", "german")) {
            YamlConfiguration file = YamlConfiguration.loadConfiguration(new File("src/main/resources/languages/" + language + ".yml"));
            for (String key : keys) if (!key.endsWith("_")) assertNotNull(file.getString("rhea.living_" + key), language + ": " + key);
            for (String key : List.of("no_alliance", "no_contracts", "no_leaders", "no_regions", "days", "moves", "held")) assertNotNull(file.getString("rhea.living_" + key), key);
            for (LeaderTrait trait : LeaderTrait.values()) assertNotNull(file.getString("rhea.living_trait_" + trait.id()), trait.name());
        }
    }
}

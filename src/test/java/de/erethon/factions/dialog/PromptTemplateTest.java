package de.erethon.factions.dialog;

import de.erethon.rhea.RheaPrompt;
import de.erethon.rhea.RheaTemplate;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PromptTemplateTest {

    @Test
    void everyPageHoldsTextAndItsTurnButtons() {
        for (String id : RheaPrompt.pages()) {
            RheaTemplate template = read(id);
            template.slot("title");
            if (!id.equals("prompt-input")) {
                for (String slot : new String[]{"body_previous", "body_page", "body_next"}) template.slot(slot);
                assertTrue(template.actions().containsAll(Set.of("body:previous", "body:next")), id);
            }
            RheaTemplate.Slot body = template.slot("body");
            assertTrue(body.height() / body.lineAdvance() >= 3, id + " has too little room for text");
        }
    }

    @Test
    void choicePagesPaintExactlyTheirChoices() {
        for (int count = 1; count <= RheaPrompt.MAX_CHOICES; count++) {
            RheaTemplate template = read("prompt-" + count);
            assertEquals(count, template.actions().stream().filter(action -> action.startsWith("option:")).count());
            for (int i = 0; i < count; i++) template.slot("option_" + i);
        }
        RheaTemplate confirm = read("prompt-confirm");
        confirm.slot("yes");
        confirm.slot("no");
        assertTrue(confirm.actions().containsAll(Set.of("answer:yes", "answer:no")));
    }

    private RheaTemplate read(String id) {
        return RheaTemplate.read(getClass().getResourceAsStream("/rhea/templates/" + id + ".json"));
    }
}

package de.erethon.factions.integration.qxl;

import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.player.FPlayer;
import de.erethon.questsxl.common.Quester;
import de.erethon.questsxl.common.script.ExecutionContext;
import de.erethon.questsxl.common.script.QVariable;
import de.erethon.questsxl.player.QPlayer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import org.jetbrains.annotations.NotNull;

/**
 * What quests and dialogues can say about an alliance: %alliance_2_active% is the number of active players,
 * %alliance_2_note% a sentence about the recruit bonus or crowding, or nothing.
 */
public final class AllianceVariables {

    private AllianceVariables() {
    }

    public static void register(@NotNull Factions plugin) {
        for (Alliance alliance : plugin.getAllianceCache()) {
            String prefix = "alliance_" + alliance.getId() + "_";
            ExecutionContext.registerShared(prefix + "active", new ExecutionContext.SharedVariable("Factions", true,
                    quester -> new QVariable(plugin.getAlliancePopulation().getActive(alliance))));
            ExecutionContext.registerShared(prefix + "note", new ExecutionContext.SharedVariable("Factions", false,
                    quester -> new QVariable(note(plugin, quester, alliance))));
        }
    }

    private static String note(Factions plugin, Quester quester, Alliance alliance) {
        if (!(quester instanceof QPlayer qPlayer) || qPlayer.getPlayer() == null) return "";
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(qPlayer.getPlayer());
        Component note = fPlayer == null ? null : plugin.getAllianceChoice().envoyNote(fPlayer, alliance);
        return note == null ? "" : PlainTextComponentSerializer.plainText().serialize(GlobalTranslator.render(note, qPlayer.getPlayer().locale()));
    }
}

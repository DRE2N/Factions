package de.erethon.factions.dialog;

import de.erethon.bedrock.chat.MessageUtil;
import de.erethon.factions.Factions;
import de.erethon.factions.data.FConfig;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public class EditNameDialog {

    private static final String KEY = "factions.dialog.edit_name.";

    public static void show(FPlayer fplayer, Faction faction, Player player) {
        if (faction == null) {
            fplayer.sendMessage("Internal error: faction is null");
            return;
        }
        FConfig config = Factions.get().getFConfig();
        FDialogFactory.showInputs(player, Component.translatable(KEY + "title"), List.of(Component.translatable(KEY + "hint")),
                List.of(FDialogFactory.field(player, "name", Component.translatable(KEY + "input.name"), faction.getName(), config.getMaximumNameChars()),
                        FDialogFactory.field(player, "short_name", Component.translatable(KEY + "input.short_name"), faction.getShortName(), config.getMaximumShortNameChars()),
                        FDialogFactory.field(player, "long_name", Component.translatable(KEY + "input.long_name"), faction.getLongName(), config.getMaximumLongNameChars())),
                Component.translatable(KEY + "button.save"), (submitter, response) -> {
                    String name = text(response.getText("name"));
                    if (name == null) {
                        MessageUtil.sendMessage(submitter, Component.translatable(KEY + "empty"));
                        return;
                    }
                    Faction existing = Factions.get().getFactionCache().getByName(name);
                    if (existing != null && existing != faction) {
                        submitter.sendMessage(FMessage.ERROR_NAME_IN_USE.message(name));
                        return;
                    }
                    String shortName = text(response.getText("short_name"));
                    String longName = text(response.getText("long_name"));
                    if (config.isNameForbidden(name) || shortName != null && config.isNameForbidden(shortName)
                            || longName != null && config.isNameForbidden(longName)) {
                        submitter.sendMessage(FMessage.ERROR_NAME_IS_FORBIDDEN.message());
                        return;
                    }
                    faction.setName(name);
                    faction.setShortName(shortName);
                    faction.setLongName(longName);
                    MessageUtil.sendMessage(submitter, Component.translatable(KEY + "success"));
                });
    }

    private static @Nullable String text(@Nullable String input) {
        return input == null || input.isBlank() ? null : input.strip();
    }
}

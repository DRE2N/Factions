package de.erethon.factions.command;

import de.erethon.bedrock.chat.MessageUtil;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.economy.gui.FactionEconomyUi;
import de.erethon.factions.war.WarScore;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Opens the war window. The console gets the scores as text. */
public class WarCommand extends FCommand {

    public WarCommand() {
        setCommand("war");
        setMinMaxArgs(0, 0);
        setPlayerCommand(true);
        setConsoleCommand(true);
        setPermissionFromName();
        setFUsage(getCommand());
        setDescription("Opens the war window");
        setRegisterSeparately(true);
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        if (sender instanceof Player player) {
            FactionEconomyUi.get().war().open(player);
            return;
        }
        MessageUtil.sendCenteredMessage(sender, FMessage.WAR_COMMAND_HEADER.message());
        sender.sendMessage(FMessage.WAR_COMMAND_PHASE.message(plugin.getCurrentWarPhase().name()));
        WarScore score = plugin.getWar().getScore();
        for (Alliance alliance : plugin.getAllianceCache()) {
            sender.sendMessage(FMessage.WAR_COMMAND_SCORE_LINE.message(
                    alliance.getName(),
                    String.valueOf(score.getTotalScore(alliance)),
                    String.valueOf(score.getPotentialPointsNextTick(alliance)),
                    String.valueOf(alliance.getWarScore())));
        }
    }
}

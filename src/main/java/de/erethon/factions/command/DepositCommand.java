package de.erethon.factions.command;

import de.erethon.factions.command.logic.FCommand;
import de.erethon.factions.economy.FEconomy;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import de.erethon.tyche.EconomyService;
import de.erethon.tyche.exceptions.InsufficientFundsException;
import de.erethon.tyche.models.OwnerType;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.UUID;
import java.util.concurrent.CompletionException;

/**
 * Moves herones from the executing player's account into their faction's account.
 */
public class DepositCommand extends FCommand {

    public DepositCommand() {
        setCommand("deposit");
        setMinMaxArgs(1, 1);
        setPermissionFromName();
        setFUsage(getCommand() + " [amount]");
        setDescription("Zahlt Herone in die Fraktionskasse ein");
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        Player player = (Player) sender;
        FPlayer fPlayer = getFPlayer(sender);
        Faction faction = getFaction(fPlayer);
        if (!plugin.hasEconomyProvider()) {
            player.sendMessage(Component.translatable("factions.cmd.deposit.unavailable"));
            return;
        }
        long amount = parseAmount(args[1]);
        if (amount <= 0) {
            player.sendMessage(Component.translatable("factions.cmd.deposit.invalidAmount", Component.text(args[1])));
            return;
        }

        UUID playerId = player.getUniqueId();
        String formatted = faction.getFAccount().getFormatted(amount);
        EconomyService economy = plugin.getEconomyService();
        economy.transfer(playerId, OwnerType.PLAYER, faction.getUniqueId(), OwnerType.FACTION, FEconomy.TAX_CURRENCY, amount,
                        "Deposit by " + player.getName() + " to " + faction.getName(), playerId)
                .whenComplete((transaction, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
                    if (error == null) {
                        faction.sendMessage(Component.translatable("factions.cmd.deposit.success",
                                Component.text(player.getName()), Component.text(formatted)));
                        return;
                    }
                    Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
                    if (cause instanceof InsufficientFundsException) {
                        player.sendMessage(Component.translatable("factions.cmd.deposit.notEnoughMoney", Component.text(formatted)));
                        return;
                    }
                    plugin.getLogger().severe("Failed to deposit " + amount + " herones from " + player.getName() + " to faction " + faction.getName() + ": " + cause.getMessage());
                    player.sendMessage(Component.translatable("factions.cmd.deposit.failed", Component.text(String.valueOf(cause.getMessage()))));
                }));
    }

    private long parseAmount(String arg) {
        try {
            return Long.parseLong(arg);
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}

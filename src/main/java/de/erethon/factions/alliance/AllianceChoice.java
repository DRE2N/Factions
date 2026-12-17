package de.erethon.factions.alliance;

import de.erethon.hecate.hint.Hint;
import de.erethon.hecate.hint.Hints;
import de.erethon.aergia.util.DateUtil;
import de.erethon.factions.Factions;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.event.FPlayerChangeAllianceEvent;
import de.erethon.factions.player.FPlayer;
import de.erethon.hecate.Hecate;
import de.erethon.hecate.data.HCharacter;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Choosing and switching alliances: a dialog that shows each
 * alliance's active population, the recruit bonus for the smallest alliance, a confirmation for a
 * dominant one, and the free switch for new players.
 */
public final class AllianceChoice {

    private final Factions plugin;

    public AllianceChoice(@NotNull Factions plugin) {
        this.plugin = plugin;
    }

    /* Dialogs */

    public void showChooser(@NotNull Player player) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        if (fPlayer == null) {
            return;
        }
        AlliancePopulation population = plugin.getAlliancePopulation();
        Alliance smallest = population.getSmallest();
        List<Component> body = new ArrayList<>();
        body.add(Component.translatable("factions.alliance.choose.intro",
                Component.text(plugin.getPopulationConfig().getActiveDays())));
        List<FDialogFactory.Button> buttons = new ArrayList<>();
        for (Alliance alliance : plugin.getAllianceCache()) {
            Component line = Component.translatable("factions.alliance.choose.line", alliance.getColoredName(),
                    Component.text(population.getActive(alliance)), Component.text(Math.round(population.getShare(alliance) * 100)));
            if (alliance == fPlayer.getAlliance()) {
                line = line.append(Component.text(" ")).append(Component.translatable("factions.alliance.choose.tagCurrent"));
            } else if (alliance == smallest && recruitEligible(fPlayer)) {
                line = line.append(Component.text(" ")).append(Component.translatable("factions.alliance.choose.tagRecruit"));
            } else if (population.isDominant(alliance)) {
                line = line.append(Component.text(" ")).append(Component.translatable("factions.alliance.choose.tagDominant"));
            }
            body.add(line);
            String description = alliance.getDescription();
            buttons.add(FDialogFactory.button(alliance.getColoredName(),
                    description == null || description.isBlank() ? null : Component.text(description),
                    clicked -> showConfirm(clicked, alliance)));
        }
        body.add(switchInfo(player, fPlayer));
        FDialogFactory.showMultiAction(player, Component.translatable("factions.alliance.choose.title"), body, buttons);
    }

    public void showConfirm(@NotNull Player player, @NotNull Alliance alliance) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        if (fPlayer == null) {
            return;
        }
        List<Component> body = new ArrayList<>();
        String description = alliance.getDescription();
        if (description != null && !description.isBlank()) {
            body.add(Component.text(description, NamedTextColor.GRAY));
        }
        body.addAll(statusLines(player, fPlayer, alliance));
        FDialogFactory.showConfirmation(player, Component.translatable("factions.alliance.choose.confirmTitle", alliance.getColoredName()), body,
                FDialogFactory.closingButton(Component.translatable("factions.alliance.choose.confirm"), null, clicked -> choose(clicked, alliance)),
                FDialogFactory.button(Component.translatable("factions.alliance.choose.back"), null, this::showChooser));
    }

    /**
     * What a player should know before joining: active players, the recruit bonus or a crowding warning,
     * and the switch rules. Also sent by alliance envoys in the tutorial.
     */
    public @NotNull List<Component> statusLines(@NotNull Player player, @NotNull FPlayer fPlayer, @NotNull Alliance alliance) {
        AlliancePopulation population = plugin.getAlliancePopulation();
        PopulationConfig config = plugin.getPopulationConfig();
        List<Component> body = new ArrayList<>();
        body.add(Component.translatable("factions.alliance.choose.line", alliance.getColoredName(),
                Component.text(population.getActive(alliance)), Component.text(Math.round(population.getShare(alliance) * 100))));
        if (alliance == population.getSmallest() && recruitEligible(fPlayer)) {
            body.add(Component.translatable("factions.alliance.choose.recruitInfo", Component.text(config.getRecruitDays())));
        }
        if (population.isDominant(alliance)) {
            body.add(Component.translatable("factions.alliance.choose.dominantWarning",
                    Component.text(Math.round(population.getShare(alliance) * 100))));
        }
        if (fPlayer.isRecruit() && fPlayer.getAlliance() != null && fPlayer.getAlliance() != alliance) {
            body.add(Component.translatable("factions.alliance.choose.recruitLoseWarning"));
        }
        body.add(switchInfo(player, fPlayer));
        return body;
    }

    private Component switchInfo(Player player, FPlayer fPlayer) {
        PopulationConfig config = plugin.getPopulationConfig();
        if (fPlayer.getAlliance() == null) {
            return Component.translatable("factions.alliance.choose.freeInfo",
                    Component.text(config.getFreeSwitchMaxLevel()), Component.text(config.getFreeSwitchDays()));
        }
        if (isFreeSwitch(player, fPlayer)) {
            return Component.translatable("factions.alliance.choose.freeActive");
        }
        return Component.translatable("factions.alliance.choose.cooldownInfo",
                Component.text(DateUtil.formatDateDiff(fPlayer.getLastAllianceJoinDate() + plugin.getFConfig().getAllianceJoinCooldown())));
    }

    /* Rules */

    /** The recruit bonus is handed out once, on the first choice or during the free switch. */
    private boolean recruitEligible(FPlayer fPlayer) {
        if (fPlayer.isRecruitGranted()) {
            return false;
        }
        Player player = fPlayer.getPlayer();
        return fPlayer.getAlliance() == null || (player != null && isFreeSwitch(player, fPlayer));
    }

    public boolean isFreeSwitch(@NotNull Player player, @NotNull FPlayer fPlayer) {
        return plugin.getPopulationConfig().isFreeSwitch(fPlayer.getFirstAllianceJoinDate(), System.currentTimeMillis(), level(player));
    }

    private static int level(Player player) {
        if (!Bukkit.getPluginManager().isPluginEnabled("Hecate")) {
            return -1;
        }
        HCharacter character = Hecate.getInstance().getDatabaseManager().getCurrentCharacter(player);
        return character == null ? -1 : character.getLevel();
    }

    /** Joins or switches to the alliance if the rules allow it; tells the player either way. */
    public boolean choose(@NotNull Player player, @NotNull Alliance alliance) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        if (fPlayer == null) {
            return false;
        }
        Alliance old = fPlayer.getAlliance();
        long now = System.currentTimeMillis();
        if (old == alliance) {
            player.sendMessage(FMessage.CMD_ALLIANCE_CHOOSE_ALREADY.message(alliance.getName()));
            return false;
        }
        boolean free = old != null && isFreeSwitch(player, fPlayer);
        if (old != null && !free && !fPlayer.isBypassRaw()) {
            long cooldownEnd = fPlayer.getLastAllianceJoinDate() + plugin.getFConfig().getAllianceJoinCooldown();
            if (cooldownEnd > now) {
                player.sendMessage(FMessage.CMD_ALLIANCE_CHOOSE_ON_COOLDOWN.message(DateUtil.formatDateDiff(cooldownEnd)));
                return false;
            }
        }
        boolean recruit = alliance == plugin.getAlliancePopulation().getSmallest() && recruitEligible(fPlayer);
        if (!fPlayer.setAlliance(alliance)) {
            player.sendMessage(FMessage.ERROR_CANNOT_CHOOSE_ALLIANCE.message());
            return false;
        }
        new FPlayerChangeAllianceEvent(fPlayer, old).callEvent();
        Hints.show(player, Hint.ALLIANCE);
        if (old == null && fPlayer.getFirstAllianceJoinDate() <= 0) {
            fPlayer.setFirstAllianceJoinDate(now);
        }
        if (old != null && fPlayer.isRecruit() && !recruit) {
            fPlayer.setRecruitUntil(0);
            player.sendMessage(FMessage.CMD_ALLIANCE_CHOOSE_RECRUIT_LOST.message());
        }
        if (recruit) {
            grantRecruit(player, fPlayer, now);
        }
        // A free switch keeps the original cooldown start so it can't be used to reset it.
        fPlayer.setLastAllianceJoinDate(free ? fPlayer.getLastAllianceJoinDate() : now);
        plugin.getAlliancePopulation().moved(old, alliance);
        plugin.ensureTeamForPlayer(player);
        player.sendMessage(FMessage.CMD_ALLIANCE_CHOOSE_SUCCESS.message(alliance.getName()));
        return true;
    }

    private void grantRecruit(Player player, FPlayer fPlayer, long now) {
        PopulationConfig config = plugin.getPopulationConfig();
        fPlayer.setRecruitGranted(true);
        fPlayer.setRecruitUntil(now + config.getRecruitMillis());
        for (String command : config.getRecruitCommands()) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.replace("%player%", player.getName()));
        }
        player.sendMessage(FMessage.CMD_ALLIANCE_CHOOSE_RECRUIT.message(String.valueOf(config.getRecruitDays())));
    }
}

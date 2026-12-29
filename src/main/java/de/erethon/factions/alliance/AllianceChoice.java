package de.erethon.factions.alliance;

import java.util.concurrent.TimeUnit;
import de.erethon.factions.util.FException;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.economy.gui.FactionEconomyUi;
import de.erethon.rhea.RheaTemplate;
import de.erethon.rhea.Rhea;
import de.erethon.hecate.hint.Hint;
import de.erethon.hecate.hint.Hints;
import de.erethon.aergia.util.DateUtil;
import de.erethon.factions.Factions;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.event.FPlayerChangeAllianceEvent;
import de.erethon.factions.player.FPlayer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Choosing and switching alliances: a dialog that shows each
 * alliance's active population, the recruit bonus for the smallest alliance, a confirmation for a
 * dominant one, and free switching until the first oath to a faction.
 */
public final class AllianceChoice {

    private static final int COLUMNS = 3;

    private final Factions plugin;
    private Rhea rhea;
    private RheaTemplate chooser;

    public AllianceChoice(@NotNull Factions plugin) {
        this.plugin = plugin;
    }

    /* Dialogs */

    /** All alliances next to each other: what they stand for, where they start and how many play there. */
    public void showChooser(@NotNull Player player) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        if (fPlayer == null) {
            return;
        }
        if (rhea == null) {
            rhea = new Rhea(plugin);
            chooser = RheaTemplate.read(plugin, "rhea/templates/alliance-choice.json");
        }
        AlliancePopulation population = plugin.getAlliancePopulation();
        PopulationConfig config = plugin.getPopulationConfig();
        Alliance smallest = population.getSmallest();
        Rhea.DialogBuilder page = rhea.dialog(chooser, tr(player, "title"), tr(player, "close"));
        page.route("alliance-choice", this::showChooser);
        put(player, page, "title", tr(player, "title"));
        put(player, page, "subtitle", tr(player, "intro"));
        for (Alliance alliance : plugin.getAllianceCache()) {
            int i = alliance.getId(); // The page has a picture for each one
            if (i >= COLUMNS) {
                continue;
            }
            TextColor color = TextColor.lerp(0.35f, alliance.getColor(), NamedTextColor.WHITE);
            PopulationConfig.Profile profile = config.getProfile(alliance);
            boolean current = alliance == fPlayer.getAlliance();
            put(player, page, "name_" + i, Component.text(alliance.getLongName() == null ? alliance.getName() : alliance.getLongName(), color));
            put(player, page, "about_" + i, Component.text(profile.about().in(player.locale())));
            put(player, page, "start_label_" + i, tr(player, "start"));
            put(player, page, "start_" + i, Component.text(profile.start().in(player.locale())));
            put(player, page, "active_label_" + i, tr(player, "active"));
            put(player, page, "active_" + i, tr(player, "activeValue", Component.text(population.getActive(alliance)),
                    Component.text(Math.round(population.getShare(alliance) * 100))));
            page.meter("share_" + i, Math.clamp(population.getShare(alliance), 0, 1), color);
            if (!current && alliance == smallest && recruitEligible(fPlayer)) {
                put(player, page, "tag_" + i, tr(player, "tagRecruit"));
            } else if (!current && population.isDominant(alliance)) {
                put(player, page, "tag_" + i, tr(player, "tagDominant"));
            }
            put(player, page, "join_" + i, tr(player, current ? "current" : "confirm"));
            if (!current) {
                page.action("join:" + i, clicked -> showConfirm(clicked, alliance));
            }
        }
        put(player, page, "hint", switchInfo(player, fPlayer));
        page.show(player);
    }

    private static Component tr(Player player, String key, Component... args) {
        return FDialogFactory.localize(player, Component.translatable("factions.alliance.choose." + key, args));
    }

    private static void put(Player player, Rhea.DialogBuilder page, String slot, Component text) {
        page.slot(slot, FactionEconomyUi.printable(FDialogFactory.localize(player, text)));
    }

    public void showConfirm(@NotNull Player player, @NotNull Alliance alliance) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        if (fPlayer == null) {
            return;
        }
        List<Component> body = new ArrayList<>();
        PopulationConfig.Profile profile = plugin.getPopulationConfig().getProfile(alliance);
        String about = profile.about().in(player.locale());
        if (!about.isBlank()) {
            body.add(Component.text(about, NamedTextColor.GRAY));
        }
        String start = profile.start().in(player.locale());
        if (!start.isBlank()) {
            body.add(Component.translatable("factions.alliance.choose.startLine", Component.text(start)));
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

    /** @return what an envoy adds to the number of players, or null if there is nothing to say */
    public @Nullable Component envoyNote(@NotNull FPlayer fPlayer, @NotNull Alliance alliance) {
        AlliancePopulation population = plugin.getAlliancePopulation();
        if (alliance == population.getSmallest() && recruitEligible(fPlayer)) {
            return Component.translatable("factions.alliance.choose.envoyRecruit", Component.text(plugin.getPopulationConfig().getRecruitDays()));
        }
        if (population.isDominant(alliance)) {
            return Component.translatable("factions.alliance.choose.envoyDominant", Component.text(Math.round(population.getShare(alliance) * 100)));
        }
        return null;
    }

    private Component switchInfo(Player player, FPlayer fPlayer) {
        if (!fPlayer.hasSwornOath()) {
            return Component.translatable("factions.alliance.choose.freeInfo");
        }
        if (fPlayer.getFaction() != null) {
            return Component.translatable("factions.alliance.choose.oathInfo", Component.text(fPlayer.getFaction().getName()));
        }
        long end = lockedUntil(fPlayer);
        return end <= System.currentTimeMillis() ? Component.translatable("factions.alliance.choose.unlockedInfo")
                : Component.translatable("factions.alliance.choose.cooldownInfo", Component.text(DateUtil.formatDateDiff(end)));
    }

    /**
     * Asks a player before the oath to their first faction, because it binds them to its alliance. They may come from
     * another alliance, so a wrong choice at the start does not keep anyone from their friends.
     */
    public void showOath(@NotNull Player player, @NotNull Faction faction) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        if (fPlayer == null) {
            return;
        }
        Alliance alliance = faction.getAlliance();
        List<Component> body = new ArrayList<>();
        if (fPlayer.getAlliance() != alliance) {
            body.add(Component.translatable("factions.oath.switches", alliance.getColoredName()));
            if (fPlayer.isRecruit() && alliance != plugin.getAlliancePopulation().getSmallest()) {
                body.add(Component.translatable("factions.alliance.choose.recruitLoseWarning"));
            }
        }
        body.add(Component.translatable("factions.oath.binds", alliance.getColoredName(),
                Component.text(TimeUnit.MILLISECONDS.toDays(plugin.getFConfig().getAllianceJoinCooldown()))));
        FDialogFactory.showConfirmation(player, Component.translatable("factions.oath.title", Component.text(faction.getName())), body,
                FDialogFactory.closingButton(Component.translatable("factions.oath.confirm"), null, clicked -> swear(clicked, faction)),
                FDialogFactory.closingButton(Component.translatable("factions.oath.cancel"), null, clicked -> {}));
    }

    private void swear(Player player, Faction faction) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        // The window may have been open for a while
        if (fPlayer == null || fPlayer.hasSwornOath() || plugin.getFactionCache().getById(faction.getId()) != faction) {
            return;
        }
        if (!faction.isOpen() && !faction.isInvitedPlayer(fPlayer)) {
            player.sendMessage(FMessage.CMD_JOIN_NOT_INVITED.message());
            return;
        }
        if (faction.getMembers().size() >= faction.getMaxMembers()) {
            player.sendMessage(FMessage.ERROR_FACTION_IS_FULL.message(faction.getName(), String.valueOf(faction.getMaxMembers())));
            return;
        }
        if (fPlayer.getAlliance() != faction.getAlliance() && !choose(player, faction.getAlliance())) {
            return;
        }
        try {
            faction.playerJoin(fPlayer);
            player.sendMessage(FMessage.CMD_JOIN_SUCCESS.message(faction.getName()));
        } catch (FException e) {
            player.sendMessage(e.getPlayerMessage());
        }
    }

    /* Rules */

    /** The recruit bonus is handed out once, on the first choice or on a switch before the first oath. */
    private boolean recruitEligible(FPlayer fPlayer) {
        return !fPlayer.isRecruitGranted() && (fPlayer.getAlliance() == null || !fPlayer.hasSwornOath());
    }

    private long lockedUntil(FPlayer fPlayer) {
        return lockedUntil(fPlayer.hasSwornOath(), fPlayer.getLastAllianceJoinDate(), fPlayer.getLastFactionJoinDate(),
                plugin.getFConfig().getAllianceJoinCooldown());
    }

    /** @return when a player without a faction may switch their alliance again, 0 for one who never had a faction */
    static long lockedUntil(boolean sworn, long lastAllianceJoin, long lastOath, long cooldown) {
        return sworn ? Math.max(lastAllianceJoin, lastOath) + cooldown : 0;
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
        if (fPlayer.hasFaction()) {
            player.sendMessage(FMessage.ERROR_CANNOT_CHOOSE_ALLIANCE.message());
            return false;
        }
        if (old != null && !fPlayer.isBypassRaw()) {
            long cooldownEnd = lockedUntil(fPlayer);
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
        fPlayer.setLastAllianceJoinDate(now);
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

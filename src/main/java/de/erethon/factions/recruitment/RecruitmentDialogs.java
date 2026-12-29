package de.erethon.factions.recruitment;

import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.dialog.FDialogFactory.Button;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.recruitment.Recruitment.Request;
import de.erethon.factions.util.FException;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static de.erethon.factions.recruitment.RecruitmentService.text;

/** The windows of the faction boards: posters, the poster editor and join requests. */
public final class RecruitmentDialogs {

    private RecruitmentDialogs() {
    }

    private static RecruitmentService service() {
        return Factions.get().getRecruitmentService();
    }

    private static FPlayer fPlayer(Player player) {
        return Factions.get().getFPlayerCache().getByPlayer(player);
    }

    private static Component members(Faction faction) {
        return text("poster.members", Component.text(faction.getMembers().size()), Component.text(faction.getMaxMembers()),
                Component.text(faction.getMembers().getOnlinePlayers().size()));
    }

    /** All posters of an alliance. There are none on a board in a region without one. */
    public static void showBoard(@NotNull Player player, @Nullable Alliance alliance) {
        FPlayer fPlayer = fPlayer(player);
        List<Faction> posters = service().posters(alliance);
        List<Component> body = new ArrayList<>();
        List<Button> buttons = new ArrayList<>();
        body.add(text(posters.isEmpty() ? "board.empty" : "board.intro"));
        Faction own = fPlayer.getFaction();
        if (own == null) {
            if (!fPlayer.hasAlliance()) {
                body.add(text("problem.noAlliance"));
                buttons.add(FDialogFactory.button(text("board.chooseAlliance"), null, Factions.get().getAllianceChoice()::showChooser));
            }
            List<Faction> asked = service().requestedBy(player.getUniqueId());
            if (!asked.isEmpty()) {
                body.add(text("board.asked", Component.join(JoinConfiguration.commas(true),
                        asked.stream().map(faction -> Component.text(faction.getName())).toList())));
            }
        } else {
            if (own.isPrivileged(fPlayer)) {
                buttons.add(FDialogFactory.button(text("requests.button", Component.text(service().requests(own).size())), null, RecruitmentDialogs::showRequests));
            }
            if (mayEdit(fPlayer, own)) buttons.add(FDialogFactory.button(text("editor.title"), null, RecruitmentDialogs::showEditor));
        }
        for (Faction faction : posters) {
            buttons.add(FDialogFactory.button(Component.text(faction.getName(), faction.getAlliance().getColor()), members(faction),
                    clicker -> showPoster(clicker, faction, alliance)));
        }
        FDialogFactory.showMultiAction(player, text("board.title"), body, buttons, clicker -> showBoard(clicker, alliance));
    }

    /** One faction's poster. {@code board} is the alliance whose board it hangs on. */
    public static void showPoster(@NotNull Player player, @NotNull Faction faction, @Nullable Alliance board) {
        FPlayer fPlayer = fPlayer(player);
        Recruitment recruitment = faction.getRecruitment();
        List<Component> body = new ArrayList<>();
        List<Button> buttons = new ArrayList<>();
        body.add(Component.text(recruitment.getPoster() == null ? "" : recruitment.getPoster()));
        body.add(Component.empty());
        body.add(text("poster.alliance", faction.getAlliance().getColoredName()));
        body.add(text("poster.level", Component.text(Factions.get().getFactionTitles().faction(faction, player.locale()))));
        body.add(members(faction));
        if (fPlayer.getFaction() == faction) {
            if (mayEdit(fPlayer, faction)) buttons.add(FDialogFactory.button(text("editor.title"), null, RecruitmentDialogs::showEditor));
        } else if (recruitment.hasRequest(player.getUniqueId(), System.currentTimeMillis(), service().settings().requestMillis())) {
            body.add(text("poster.asked"));
            buttons.add(FDialogFactory.button(text("poster.withdraw"), null, clicker -> {
                service().withdraw(clicker.getUniqueId(), faction);
                showPoster(clicker, faction, board);
            }));
        } else {
            Component problem = service().problem(fPlayer, faction);
            if (problem == null) {
                buttons.add(FDialogFactory.button(text("poster.ask"), null, clicker -> askToJoin(clicker, faction)));
            } else {
                body.add(problem);
                if (!fPlayer.hasSwornOath() && fPlayer.getAlliance() != faction.getAlliance()) {
                    buttons.add(FDialogFactory.button(text("board.chooseAlliance"), null, Factions.get().getAllianceChoice()::showChooser));
                }
            }
        }
        buttons.add(FDialogFactory.button(text("poster.others"), null, clicker -> showBoard(clicker, board)));
        FDialogFactory.showMultiAction(player, Component.text(faction.getName()), body, buttons);
    }

    private static void askToJoin(Player player, Faction faction) {
        List<Component> intro = fPlayer(player).hasSwornOath() ? List.of(text("ask.intro"))
                : List.of(text("ask.intro"), Component.translatable("factions.oath.binds", faction.getAlliance().getColoredName(),
                        Component.text(java.util.concurrent.TimeUnit.MILLISECONDS.toDays(Factions.get().getFConfig().getAllianceJoinCooldown()))));
        FDialogFactory.showTextInput(player, text("ask.title", Component.text(faction.getName())), intro,
                text("ask.message"), service().settings().maximumMessageChars(), text("ask.send"),
                (message, sender) -> service().request(sender, faction, message));
    }

    // For the faction

    private static boolean mayEdit(FPlayer fPlayer, Faction faction) {
        return faction.isAdmin(fPlayer) || fPlayer.isBypass();
    }

    public static void showEditor(@NotNull Player player) {
        Faction faction = fPlayer(player).getFaction();
        if (faction == null || !mayEdit(fPlayer(player), faction)) {
            player.sendMessage(text("editor.notAllowed"));
            return;
        }
        Recruitment recruitment = faction.getRecruitment();
        List<Component> body = new ArrayList<>();
        List<Button> buttons = new ArrayList<>();
        body.add(text(recruitment.isPosted() ? "editor.posted" : "editor.notPosted"));
        if (recruitment.getPoster() != null) body.add(Component.text(recruitment.getPoster()));
        body.add(text(faction.getFlag() == null ? "editor.noBanner" : "editor.banner"));
        buttons.add(FDialogFactory.button(text("editor.write"), null, clicker -> write(clicker, faction)));
        buttons.add(FDialogFactory.button(text("editor.useBanner"), text("editor.useBannerHint"), clicker -> useBanner(clicker, faction)));
        if (recruitment.getPoster() != null) {
            boolean posted = recruitment.isPosted();
            buttons.add(FDialogFactory.button(text(posted ? "editor.takeDown" : "editor.putUp"), null, clicker -> {
                if (mayEdit(fPlayer(clicker), faction)) service().setPosted(faction, !posted);
                showEditor(clicker);
            }));
        }
        FDialogFactory.showMultiAction(player, text("editor.title"), body, buttons);
    }

    private static void write(Player player, Faction faction) {
        String text = faction.getRecruitment().getPoster();
        int limit = service().settings().maximumPosterChars();
        FDialogFactory.showTextInput(player, text("editor.title"), List.of(text("editor.writeIntro", Component.text(limit))),
                text("editor.text"), text == null ? faction.getDescription() : text, limit, text("editor.save"), (written, writer) -> {
                    if (!mayEdit(fPlayer(writer), faction)) return;
                    String poster = written.strip();
                    if (poster.isEmpty() || poster.length() > limit) {
                        writer.sendMessage(text(poster.isEmpty() ? "editor.empty" : "editor.tooLong", Component.text(limit)));
                        return;
                    }
                    service().post(faction, poster);
                    showEditor(writer);
                });
    }

    private static void useBanner(Player player, Faction faction) {
        if (!mayEdit(fPlayer(player), faction)) return;
        try {
            faction.setFlag(player.getInventory().getItemInMainHand());
        } catch (FException e) {
            player.sendMessage(e.getPlayerMessage());
            return;
        }
        service().refresh();
        showEditor(player);
    }

    public static void showRequests(@NotNull Player player) {
        Faction faction = fPlayer(player).getFaction();
        if (faction == null || !faction.isPrivileged(player)) {
            player.sendMessage(text("requests.notAllowed"));
            return;
        }
        List<Request> requests = service().requests(faction);
        List<Component> body = new ArrayList<>();
        body.add(text(requests.isEmpty() ? "requests.none" : "requests.intro"));
        body.add(members(faction));
        List<Button> buttons = requests.stream().map(request -> FDialogFactory.button(Component.text(request.name()),
                request.message().isEmpty() ? null : Component.text(request.message()),
                clicker -> showRequest(clicker, faction, request))).toList();
        FDialogFactory.showMultiAction(player, text("requests.title"), body, buttons, RecruitmentDialogs::showRequests);
    }

    private static void showRequest(Player player, Faction faction, Request request) {
        long hours = TimeUnit.MILLISECONDS.toHours(System.currentTimeMillis() - request.time());
        List<Component> body = new ArrayList<>();
        body.add(request.message().isEmpty() ? text("requests.noMessage") : Component.text(request.message()));
        body.add(Component.empty());
        body.add(hours < 1 ? text("requests.justNow") : hours < 48 ? text("requests.hours", Component.text(hours))
                : text("requests.days", Component.text(hours / 24)));
        FDialogFactory.showConfirmation(player, Component.text(request.name()), body,
                FDialogFactory.button(text("requests.accept"), null, clicker -> {
                    service().accept(clicker, faction, request);
                    showRequests(clicker);
                }),
                FDialogFactory.button(text("requests.decline"), null, clicker -> {
                    service().decline(clicker, faction, request);
                    showRequests(clicker);
                }));
    }
}

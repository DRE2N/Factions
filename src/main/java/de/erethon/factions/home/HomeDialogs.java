package de.erethon.factions.home;

import de.erethon.factions.Factions;
import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.dialog.FDialogFactory.Button;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.home.HomeConfig.Furnishing;
import de.erethon.factions.home.HomeConfig.Gift;
import de.erethon.factions.home.HomeConfig.Perk;
import de.erethon.factions.home.HomeConfig.Resident;
import de.erethon.factions.home.HomeService.Place;
import de.erethon.factions.player.FPlayer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** The windows about resting and residents. */
public final class HomeDialogs {

    private HomeDialogs() {
    }

    private static HomeService service() {
        return Factions.get().getHomeService();
    }

    private static Component text(String key, Component... args) {
        return Component.translatable("factions.home." + key, args);
    }

    static Component percent(double share) {
        return Component.text(Math.round(share * 100));
    }

    private static Component list(List<? extends Component> parts) {
        return Component.join(JoinConfiguration.commas(true), parts);
    }

    /** What a perk does, one sentence for each effect. */
    static @NotNull Component perk(@NotNull Perk perk) {
        List<Component> effects = new ArrayList<>();
        if (perk.minutes() > 0) effects.add(text("perk.minutes", Component.text(perk.minutes())));
        if (perk.gallop() > 1) effects.add(text("perk.gallop", percent(perk.gallop() - 1)));
        Component jobs = perk.jobs().isEmpty() ? text("perk.allJobs") : list(perk.jobs().stream().map(job -> text("job." + job)).toList());
        if (perk.craftingTimeSaved() > 0) effects.add(text("perk.craftingTime", percent(perk.craftingTimeSaved()), jobs));
        if (perk.professionXp() > 0) effects.add(text("perk.professionXp", percent(perk.professionXp()), jobs));
        return Component.join(JoinConfiguration.separator(Component.space()), effects);
    }

    public static void showHearth(@NotNull Player player) {
        HomeService service = service();
        HomeConfig config = service.getConfig();
        FPlayer fPlayer = Factions.get().getFPlayerCache().getByPlayer(player);
        Place place = service.placeAt(player);
        List<Component> body = new ArrayList<>();
        if (fPlayer.isRested()) {
            body.add(text("hearth.rested", Component.text(Math.max(1, (fPlayer.getRestedUntil() - System.currentTimeMillis()) / 60_000))));
            Resident helper = fPlayer.getRestingWith() == null ? null : config.residents().get(fPlayer.getRestingWith());
            if (helper != null) body.add(text("rested.helper", Component.text(helper.name()), perk(helper.perk())));
        } else {
            body.add(text("hearth.intro"));
        }
        if (service.isPaused()) body.add(text("hearth.paused"));
        long boosted = service.boostedExperience(fPlayer);
        if (boosted > 0) body.add(text("hearth.experience", Component.text(fPlayer.getRestedExperience()), Component.text(boosted)));
        body.add(text("hearth.effects", percent(config.rested().recovery() - 1), percent(config.rested().digSpeed()), percent(config.rested().experienceBonus())));
        if (config.rested().noHunger()) body.add(text("hearth.noHunger"));
        List<Button> buttons = new ArrayList<>();
        if (place == null) {
            body.add(text("hearth.none"));
        } else {
            int minutes = service.minutes(place, null);
            if (place.faction() == null) {
                body.add(text("hearth.inn", Component.text(minutes)));
            } else {
                List<Furnishing> found = service.furnishings(place);
                body.add(text("hearth.comfort", Component.text(found.size()), Component.text(minutes)));
                List<Component> missing = config.furnishings().values().stream().filter(kind -> !found.contains(kind))
                        .map(kind -> (Component) Component.text(kind.name().get(player.locale()))).toList();
                if (!missing.isEmpty() && minutes < config.rested().maxMinutes()) {
                    body.add(text("hearth.missing", list(missing)));
                }
            }
            if (config.rested().companyMinutes(1) > 0) {
                int companions = service.companions(player, place);
                body.add(text("hearth.company", Component.text(config.rested().minutesPerCompanion()), Component.text(config.rested().maxCompanions()),
                        Component.text(companions)));
            }
            for (Resident resident : service.helpers(player, place)) {
                buttons.add(choose(fPlayer, resident, perk(resident.perk()), HomeDialogs::showHearth));
            }
        }
        buttons.add(FDialogFactory.button(text("residents.title"), null, HomeDialogs::showResidents));
        FDialogFactory.showMultiAction(player, text("hearth.title"), body, buttons);
    }

    private static Button choose(FPlayer fPlayer, Resident resident, Component tooltip, Consumer<Player> next) {
        boolean chosen = resident.id().equals(fPlayer.getChosenResident());
        return FDialogFactory.button(text(chosen ? "hearth.chosen" : "hearth.choose", Component.text(resident.name())), tooltip,
                chosen ? null : player -> {
                    service().choose(player, resident);
                    next.accept(player);
                });
    }

    public static void showResidents(@NotNull Player player) {
        HomeService service = service();
        FPlayer fPlayer = Factions.get().getFPlayerCache().getByPlayer(player);
        Faction faction = fPlayer.getFaction();
        List<Component> body = new ArrayList<>();
        List<Button> buttons = new ArrayList<>();
        body.add(text("residents.intro"));
        int waiting = 0;
        for (Resident resident : service.getConfig().residents().values()) {
            if (!fPlayer.getRescuedResidents().contains(resident.id()) && (faction == null || !service.livesIn(faction, resident.id()))) {
                waiting++;
                continue;
            }
            List<Component> homes = service.homes(player, resident);
            body.add(text(homes.isEmpty() ? "residents.homeless" : "residents.line", Component.text(resident.name()),
                    Component.text(resident.trade().get(player.locale())), list(homes)));
            buttons.add(FDialogFactory.button(Component.text(resident.name()), perk(resident.perk()), clicker -> showResident(clicker, resident)));
        }
        if (waiting > 0) body.add(text("residents.waiting", Component.text(waiting)));
        buttons.add(FDialogFactory.button(text("hearth.title"), null, HomeDialogs::showHearth));
        FDialogFactory.showMultiAction(player, text("residents.title"), body, buttons);
    }

    public static void showResident(@NotNull Player player, @NotNull Resident resident) {
        HomeService service = service();
        FPlayer fPlayer = Factions.get().getFPlayerCache().getByPlayer(player);
        Faction town = service.ownTown(player);
        Faction faction = fPlayer.getFaction();
        boolean rescued = fPlayer.getRescuedResidents().contains(resident.id());
        boolean settled = town != null && service.getPlaces().town(town.getId()).containsKey(resident.id());
        List<Component> body = new ArrayList<>();
        body.add(Component.text(resident.greeting().get(player.locale())));
        body.add(text("resident.perk", perk(resident.perk())));
        List<Button> buttons = new ArrayList<>();
        if (rescued || faction != null && service.livesIn(faction, resident.id())) {
            buttons.add(choose(fPlayer, resident, text("resident.chooseHint"), clicker -> showResident(clicker, resident)));
        } else {
            body.add(text("resident.stranger"));
        }
        if (rescued || settled && town.isPrivileged(fPlayer)) {
            Gift gift = settled || !resident.gift().isNeeded() ? null : resident.gift();
            if (gift != null) body.add(text("invite.gift", gift(player, gift)));
            String problem = service.inviteProblem(player, resident);
            buttons.add(FDialogFactory.button(text(settled ? "invite.move" : "invite.button"),
                    problem == null ? text("invite.hint") : Component.translatable(problem),
                    problem == null ? clicker -> confirmInvite(clicker, resident, gift) : null));
        }
        if (buttons.isEmpty()) buttons.add(FDialogFactory.button(text("hearth.title"), null, HomeDialogs::showHearth));
        FDialogFactory.showMultiAction(player, text("resident.title", Component.text(resident.name()),
                Component.text(resident.trade().get(player.locale()))), body, buttons);
    }

    private static Component gift(Player player, Gift gift) {
        return Component.text(gift.amount() + " " + gift.name().get(player.locale()));
    }

    private static void confirmInvite(Player player, Resident resident, @Nullable Gift gift) {
        List<Component> body = new ArrayList<>();
        body.add(text("invite.confirm", Component.text(resident.name())));
        if (gift != null) body.add(text("invite.cost", gift(player, gift)));
        FDialogFactory.showConfirmation(player, text("invite.title"), body,
                FDialogFactory.closingButton(text("invite.yes"), null, clicker -> service().invite(clicker, resident)),
                FDialogFactory.button(text("invite.no"), null, clicker -> showResident(clicker, resident)));
    }
}

package de.erethon.factions.economy.project;

import de.erethon.factions.Factions;
import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.dialog.FDialogFactory.Button;
import de.erethon.factions.economy.EconomyRules;
import de.erethon.factions.economy.contract.TownContract;
import de.erethon.factions.economy.contract.TownContractDialogs;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.region.living.LivingUi;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static de.erethon.factions.economy.project.TownProjects.text;

/** The windows for looking at town projects and for starting one. */
public final class ProjectDialogs {

    private static final int MOST_GOODS = 3;
    private static final int SHOWN_HELPERS = 5;
    private static final int TITLE_LENGTH = 32;
    private static final int PURPOSE_LENGTH = 100;

    /** What an officer has filled in so far. */
    private static final class Draft {
        private String title = "";
        private String purpose = "";
        private final Map<Resource, Integer> goods = new EnumMap<>(Resource.class);
        private final List<String> options = new ArrayList<>();
    }

    private ProjectDialogs() {
    }

    private static TownProjects service() {
        return Factions.get().getTownProjects();
    }

    private static Component time(long ends) {
        long hours = Math.max(1, (ends - System.currentTimeMillis()) / 3_600_000);
        return hours < 48 ? text("hours", Component.text(hours)) : text("days", Component.text(hours / 24));
    }

    // Looking

    public static void showAll(@NotNull Player player) {
        List<TownProject> projects = service().visibleTo(player);
        List<Button> buttons = new ArrayList<>();
        for (TownProject project : projects) {
            buttons.add(FDialogFactory.button(Component.text(project.title()), Component.text(service().faction(project).getName()), clicker -> show(clicker, project.id())));
        }
        List<Component> body = new ArrayList<>();
        if (projects.isEmpty()) body.add(text("none"));
        Faction faction = Factions.get().getFPlayerCache().getByPlayer(player).getFaction();
        if (faction != null && service().mayManage(player, faction) && service().of(faction) == null) {
            Component problem = service().problem(player);
            if (problem == null) buttons.add(FDialogFactory.button(text("new"), null, clicker -> write(clicker, new Draft())));
            else body.add(problem);
        }
        FDialogFactory.showMultiAction(player, text("title"), body, buttons, ProjectDialogs::showAll);
    }

    public static void show(@NotNull Player player, @NotNull UUID id) {
        TownProject project = service().get(id);
        Faction faction = project == null ? null : service().faction(project);
        if (faction == null) {
            showAll(player);
            return;
        }
        Map<String, ProjectRules.Service> services = service().rules().services();
        List<Component> body = new ArrayList<>();
        List<Button> buttons = new ArrayList<>();
        body.add(text("town", Component.text(faction.getName())));
        if (!project.purpose().isBlank()) body.add(Component.text(project.purpose()));
        if (project.service() != null) {
            body.add(text("service", name(services, project.service(), player)));
            body.add(text("place", Component.text(Math.round(project.place().x()) + ", " + Math.round(project.place().z()))));
            body.add(text("visitors", Component.text(project.visitors())));
        } else {
            for (Resource resource : project.goods()) {
                body.add(text("progress", resource.displayName(), Component.text(project.delivered(resource)), Component.text(project.needed(resource))));
            }
            for (String option : project.options()) {
                body.add(text("votes", name(services, option, player), Component.text(project.votes(option))));
            }
        }
        body.add(text("left", time(project.ends())));
        List<UUID> helpers = project.helpers(0);
        if (!helpers.isEmpty()) {
            body.add(text("helpers", Component.text(String.join(", ", helpers.stream().limit(SHOWN_HELPERS).map(project::name).toList())
                    + (helpers.size() > SHOWN_HELPERS ? " +" + (helpers.size() - SHOWN_HELPERS) : ""))));
        }
        TownContract contract = Factions.get().getTownContracts().of(faction.getAlliance()).stream().filter(other -> id.equals(other.project())).findFirst().orElse(null);
        if (contract != null && Factions.get().getFPlayerCache().getByPlayer(player).getAlliance() == faction.getAlliance()) {
            buttons.add(FDialogFactory.button(text("help"), null, clicker -> LivingUi.showDeliveries(clicker, null, contract.id())));
        }
        if (project.mayVote(player.getUniqueId())) {
            for (String option : project.options()) {
                if (option.equals(project.voteOf(player.getUniqueId()))) continue;
                buttons.add(FDialogFactory.button(text("vote", name(services, option, player)), null, clicker -> {
                    service().vote(clicker, id, option);
                    show(clicker, id);
                }));
            }
        }
        if (project.service() == null && service().mayManage(player, faction)) {
            buttons.add(FDialogFactory.button(text("cancel"), text("cancelHint"), clicker -> confirmCancel(clicker, project)));
        }
        buttons.add(FDialogFactory.button(text("all"), null, ProjectDialogs::showAll));
        FDialogFactory.showMultiAction(player, Component.text(project.title()), body, buttons, clicker -> show(clicker, id));
    }

    private static Component name(Map<String, ProjectRules.Service> services, String id, Player player) {
        ProjectRules.Service service = services.get(id);
        return service == null ? Component.text(id) : TownProjects.serviceName(service, player);
    }

    private static void confirmCancel(Player player, TownProject project) {
        FDialogFactory.showConfirmation(player, text("cancel"), List.of(Component.text(project.title()), text("cancelHint")),
                FDialogFactory.button(text("cancel"), null, clicker -> {
                    service().cancel(clicker, project.id());
                    showAll(clicker);
                }),
                FDialogFactory.button(text("back"), null, clicker -> show(clicker, project.id())));
    }

    // Starting

    private static void write(Player player, Draft draft) {
        FDialogFactory.showInputs(player, text("new"), List.of(text("atBuilding")),
                List.of(FDialogFactory.field(player, "title", text("name"), draft.title, TITLE_LENGTH), FDialogFactory.field(player, "purpose", text("purpose"), draft.purpose, PURPOSE_LENGTH)),
                text("next"), (writer, response) -> {
                    draft.title = line(response.getText("title"), TITLE_LENGTH);
                    draft.purpose = line(response.getText("purpose"), PURPOSE_LENGTH);
                    if (draft.title.isEmpty()) write(writer, draft);
                    else goods(writer, draft);
                });
    }

    private static String line(@Nullable String text, int most) {
        String line = text == null ? "" : text.replaceAll("[\\p{Cntrl}§]+", " ").strip();
        return line.length() > most ? line.substring(0, most) : line;
    }

    private static void goods(Player player, Draft draft) {
        List<Component> body = new ArrayList<>();
        body.add(text("goods", Component.text(draft.goods.size()), Component.text(MOST_GOODS)));
        draft.goods.forEach((resource, units) -> body.add(text("amountOf", resource.displayName(), Component.text(units))));
        List<Button> buttons = new ArrayList<>();
        if (!draft.goods.isEmpty()) {
            buttons.add(FDialogFactory.button(text("next"), null, clicker -> options(clicker, draft)));
            buttons.add(FDialogFactory.button(text("clear"), null, clicker -> {
                draft.goods.clear();
                goods(clicker, draft);
            }));
        }
        if (draft.goods.size() < MOST_GOODS) {
            for (Resource resource : Factions.get().getEconomyRules().deliveries().keySet()) {
                if (resource.isRetired() || draft.goods.containsKey(resource)) continue;
                buttons.add(FDialogFactory.button(resource.displayName(), null, clicker -> amount(clicker, draft, resource)));
            }
        }
        FDialogFactory.showMultiAction(player, Component.text(draft.title), body, buttons, clicker -> goods(clicker, draft));
    }

    private static void amount(Player player, Draft draft, Resource resource) {
        EconomyRules rules = Factions.get().getEconomyRules();
        EconomyRules.Delivery delivery = rules.deliveries().get(resource);
        if (delivery == null) return;
        int most = rules.townContracts().maximumUnits();
        FDialogFactory.showInputs(player, resource.displayName(),
                List.of(text("unit", Component.text(delivery.itemsPerUnit()), TownContractDialogs.itemName(player, delivery.item())), text("most", Component.text(most))),
                List.of(FDialogFactory.field(player, "amount", text("amount"), "", 9)), text("next"), (writer, response) -> {
                    int units = number(response.getText("amount"));
                    if (units >= 1 && units <= most) draft.goods.put(resource, units);
                    goods(writer, draft);
                });
    }

    private static void options(Player player, Draft draft) {
        List<Button> buttons = new ArrayList<>();
        service().rules().services().forEach((id, option) -> {
            if (draft.options.contains(id)) return;
            buttons.add(FDialogFactory.button(TownProjects.serviceName(option, player), text("effect." + option.effect().name().toLowerCase(java.util.Locale.ROOT)), clicker -> {
                draft.options.add(id);
                if (draft.options.size() < 2) options(clicker, draft);
                else reward(clicker, draft);
            }));
        });
        buttons.add(FDialogFactory.button(text("back"), null, clicker -> {
            draft.options.clear();
            goods(clicker, draft);
        }));
        FDialogFactory.showMultiAction(player, text("choice", Component.text(draft.options.size() + 1)), List.of(text("choiceHint")), buttons, clicker -> options(clicker, draft));
    }

    private static void reward(Player player, Draft draft) {
        int units = draft.goods.values().stream().mapToInt(Integer::intValue).sum();
        long most = Factions.get().getEconomyRules().townContracts().maximumReward(units);
        FDialogFactory.showInputs(player, text("reward"), List.of(text("rewardLimit", Component.text(draft.goods.size()), Component.text(most))),
                List.of(FDialogFactory.field(player, "reward", text("rewardField"), "", 9)), text("next"),
                (writer, response) -> confirm(writer, draft, number(response.getText("reward"))));
    }

    private static int number(@Nullable String text) {
        try {
            return text == null ? 0 : Integer.parseInt(text.strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static void confirm(Player player, Draft draft, int reward) {
        Component problem = service().problem(draft.goods, reward);
        List<Component> body = new ArrayList<>();
        draft.goods.forEach((resource, units) -> body.add(text("amountOf", resource.displayName(), Component.text(units))));
        draft.options.forEach(option -> body.add(text("option", name(service().rules().services(), option, player))));
        body.add(problem == null ? text("cost", Component.text(reward)) : problem);
        List<Button> buttons = new ArrayList<>();
        if (problem == null) {
            buttons.add(FDialogFactory.closingButton(text("start"), null, clicker -> service().start(clicker, draft.title, draft.purpose, List.copyOf(draft.options), draft.goods, reward,
                    project -> show(clicker, project.id()))));
        }
        buttons.add(FDialogFactory.button(text("back"), null, clicker -> {
            draft.options.clear();
            goods(clicker, draft);
        }));
        FDialogFactory.showMultiAction(player, Component.text(draft.title), body, buttons, clicker -> confirm(clicker, draft, reward));
    }
}

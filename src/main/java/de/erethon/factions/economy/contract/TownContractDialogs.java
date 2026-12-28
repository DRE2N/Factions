package de.erethon.factions.economy.contract;

import de.erethon.factions.Factions;
import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.dialog.FDialogFactory.Button;
import de.erethon.factions.economy.EconomyRules;
import de.erethon.factions.economy.contract.TownContracts.Problem;
import de.erethon.factions.economy.project.ProjectDialogs;
import de.erethon.factions.economy.project.TownProject;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.recruitment.BoardPlaces.Board;
import de.erethon.factions.region.living.LivingUi;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static de.erethon.factions.economy.contract.TownContracts.text;

/** The windows for delivering to a town and for posting a contract. */
public final class TownContractDialogs {

    private static final int STACK = 64;

    private TownContractDialogs() {
    }

    private static TownContracts service() {
        return Factions.get().getTownContracts();
    }

    /** The name of an item. Painted windows need its letters, so it has to come from the language files. */
    public static @NotNull Component itemName(@NotNull Player player, @NotNull Material item) {
        Component name = FDialogFactory.localize(player, Component.translatable("factions.rhea.living_item_" + item.getKey().getKey()));
        return name instanceof TranslatableComponent ? Component.translatable(item.translationKey()) : name;
    }

    // Delivering

    public static void show(@NotNull Player player, @NotNull UUID id, @Nullable Board board) {
        TownContracts service = service();
        TownContract contract = service.get(id);
        if (contract == null) {
            LivingUi.showDeliveries(player, board, null);
            return;
        }
        Faction faction = service.faction(contract);
        EconomyRules.Delivery delivery = service.delivery(contract.resource());
        int perUnit = delivery.itemsPerUnit();
        List<Component> body = new ArrayList<>();
        List<Button> buttons = new ArrayList<>();
        TownProject project = contract.project() == null ? null : Factions.get().getTownProjects().get(contract.project());
        if (project != null) body.add(text("project", Component.text(project.title())));
        body.add(text("goods", itemName(player, delivery.item())));
        body.add(text("open", Component.text((long) contract.open() * perUnit)));
        body.add(text("rest", Component.text(contract.unpaid())));
        body.add(text("held", Component.text(service.held(player, contract))));
        Problem problem = service.problem(player, contract, board);
        if (problem != null) {
            body.add(problem.message());
        } else {
            int all = service.deliverable(player, contract);
            int stack = Math.max(1, STACK / perUnit);
            if (all > stack) buttons.add(deliver(contract, stack, perUnit, board));
            buttons.add(deliver(contract, all, perUnit, board));
        }
        if (service.mayWithdraw(player, contract)) {
            buttons.add(FDialogFactory.button(text("withdraw"), text("withdrawHint", Component.text(contract.unpaid())), clicker -> confirmWithdraw(clicker, id, board)));
        }
        if (project != null) buttons.add(FDialogFactory.button(text("toProject"), null, clicker -> ProjectDialogs.show(clicker, project.id())));
        buttons.add(FDialogFactory.button(text("others"), null, clicker -> LivingUi.showDeliveries(clicker, board, id)));
        FDialogFactory.showMultiAction(player, Component.text(faction.getName()), body, buttons, clicker -> show(clicker, id, board));
    }

    private static Button deliver(TownContract contract, int units, int perUnit, @Nullable Board board) {
        return FDialogFactory.button(text("deliver", Component.text(units * perUnit), Component.text(contract.pay(units))), null,
                clicker -> service().deliver(clicker, contract.id(), units, board, () -> show(clicker, contract.id(), board)));
    }

    private static void confirmWithdraw(Player player, UUID id, @Nullable Board board) {
        TownContract contract = service().get(id);
        if (contract == null) return;
        FDialogFactory.showConfirmation(player, text("withdraw"), List.of(contract.resource().displayName(), text("withdrawHint", Component.text(contract.unpaid()))),
                FDialogFactory.button(text("withdraw"), null, clicker -> {
                    service().withdraw(clicker, id);
                    LivingUi.showDeliveries(clicker, board, null);
                }),
                FDialogFactory.button(text("back"), null, clicker -> show(clicker, id, board)));
    }

    // Posting

    public static void choose(@NotNull Player player, @Nullable Board board) {
        if (!service().mayPost(player)) return;
        Faction faction = Factions.get().getFPlayerCache().getByPlayer(player).getFaction();
        List<Button> buttons = Factions.get().getEconomyRules().deliveries().keySet().stream().filter(resource -> !resource.isRetired())
                .map(resource -> FDialogFactory.button(resource.displayName(), stock(faction, resource), clicker -> write(clicker, resource, board))).toList();
        FDialogFactory.showMultiAction(player, text("new"), List.of(text("choose"),
                text("count", Component.text(service().count(faction)), Component.text(service().rules().perTown()))), buttons);
    }

    private static Component stock(Faction faction, Resource resource) {
        return text("stock", Component.text(faction.getStorage().getResource(resource)), Component.text(faction.getStorage().getResourceLimit(resource)));
    }

    private static void write(Player player, Resource resource, @Nullable Board board) {
        EconomyRules.Delivery delivery = service().delivery(resource);
        if (delivery == null || !service().mayPost(player)) return;
        EconomyRules.TownContracts rules = service().rules();
        Faction faction = Factions.get().getFPlayerCache().getByPlayer(player).getFaction();
        List<Component> body = new ArrayList<>();
        body.add(stock(faction, resource));
        body.add(text("unit", Component.text(delivery.itemsPerUnit()), itemName(player, delivery.item())));
        body.add(text("limits", Component.text(rules.maximumUnits()), Component.text(rules.maximumPerUnit())));
        body.add(text("duration", Component.text(rules.days())));
        FDialogFactory.showInputs(player, resource.displayName(), body,
                List.of(FDialogFactory.field(player, "amount", text("amount"), "", 9), FDialogFactory.field(player, "reward", text("reward"), "", 9)),
                text("next"), (writer, response) -> confirm(writer, resource, number(response.getText("amount")), number(response.getText("reward")), board));
    }

    private static int number(@Nullable String text) {
        try {
            return text == null ? 0 : Integer.parseInt(text.strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static void confirm(Player player, Resource resource, int amount, int reward, @Nullable Board board) {
        if (!service().mayPost(player)) return;
        Component problem = service().problem(Factions.get().getFPlayerCache().getByPlayer(player).getFaction(), resource, amount, reward);
        if (problem != null) {
            player.sendMessage(problem);
            write(player, resource, board);
            return;
        }
        int items = amount * service().delivery(resource).itemsPerUnit();
        FDialogFactory.showConfirmation(player, text("new"), List.of(
                        text("goods", itemName(player, service().delivery(resource).item())), text("open", Component.text(items)), text("cost", Component.text(reward))),
                FDialogFactory.button(text("post"), null, clicker -> service().post(clicker, resource, amount, reward, () -> LivingUi.showDeliveries(clicker, board, null))),
                FDialogFactory.button(text("back"), null, clicker -> write(clicker, resource, board)));
    }
}

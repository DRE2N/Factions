package de.erethon.factions.economy.gui;

import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.building.BuildSite;
import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.economy.EconomyRules;
import de.erethon.factions.economy.population.PopulationLevel;
import de.erethon.factions.economy.report.EconomyCycleReport;
import de.erethon.factions.economy.report.ResourceFlowReport;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.faction.Faction;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Short economy view for members who are not leaders or officers: how the town is doing, what it sends to the
 * war, what it gives back, and one thing to do about it.
 */
public final class MemberEconomyDialog {

    private MemberEconomyDialog() {
    }

    public static void show(@NotNull Player player, @NotNull Faction faction) {
        boolean de = player.locale().getLanguage().equals("de");
        EconomyRules rules = Factions.get().getEconomyRules();
        EconomyCycleReport report = faction.getEconomy().getLastReport();

        int people = 0;
        double weighted = 0;
        for (PopulationLevel level : PopulationLevel.values()) {
            int pop = faction.getPopulation(level);
            double happiness = faction.getHappiness(level);
            people += pop;
            weighted += pop * (Double.isNaN(happiness) ? 0 : happiness);
        }
        int prosperity = people == 0 ? 0 : (int) Math.round(100 * weighted / people);
        Alliance alliance = faction.getAlliance();
        int supplies = alliance == null ? 0 : alliance.getWarChest().get(null);
        long buildings = faction.getFactionBuildings().stream().filter(BuildSite::isActive).count();

        List<Component> body = new ArrayList<>();
        body.add(line(de ? "Wohlstand" : "Prosperity", prosperity + "%", prosperity >= 60 ? NamedTextColor.GREEN : prosperity >= 30 ? NamedTextColor.GOLD : NamedTextColor.RED));
        body.add(Component.text(de ? "  Wie gut die Bedürfnisse der Bürger gedeckt sind. Höher heißt mehr Steuern und Aufstiege."
                : "  How well your citizens' needs are met. Higher means more tax and promotions.", NamedTextColor.GRAY));
        body.add(line(de ? "Kriegsvorräte der Allianz" : "Alliance war supplies", String.valueOf(supplies), NamedTextColor.AQUA));
        body.add(line(de ? "Vorteile" : "Perks", Factions.get().getFactionTitles().faction(faction, player.locale()) + ", "
                + buildings + (de ? " Gebäude in Betrieb" : " working buildings"), NamedTextColor.YELLOW));
        if (faction.getEconomy().getLastUpkeepCost() > 0) {
            body.add(Component.text((de ? "  Landunterhalt: " : "  Land upkeep: ") + Math.round(faction.getEconomy().getLastUpkeepCost())
                    + " Herone" + (faction.getEconomy().isLastUpkeepPaid() ? "" : (de ? " (nicht bezahlt, weniger Produktion)" : " (unpaid, production reduced)")),
                    faction.getEconomy().isLastUpkeepPaid() ? NamedTextColor.GRAY : NamedTextColor.RED));
        }

        List<FDialogFactory.Button> buttons = new ArrayList<>();
        Resource need = mostNeeded(report, rules, faction);
        if (need == null) {
            body.add(Component.empty());
            body.add(Component.text(de ? "Die Stadt braucht gerade nichts, das du liefern kannst." : "The town needs nothing you can deliver right now.", NamedTextColor.GREEN));
        } else {
            EconomyRules.Delivery delivery = rules.deliveries().get(need);
            int held = count(player, delivery.item());
            body.add(Component.empty());
            body.add(Component.text(de ? "Die Stadt braucht am dringendsten: " : "The town needs most: ", NamedTextColor.WHITE)
                    .append(need.displayName().color(NamedTextColor.GOLD)));
            body.add(Component.text((de ? "  Liefere " : "  Deliver ") + delivery.item().name().toLowerCase().replace('_', ' ')
                    + (delivery.itemsPerUnit() > 1 ? " (" + delivery.itemsPerUnit() + (de ? " pro Einheit)" : " per unit)") : "")
                    + (de ? ". Du hast " : ". You have ") + held + ".", NamedTextColor.GRAY));
            buttons.add(FDialogFactory.button(Component.text(de ? "Liefern" : "Deliver", NamedTextColor.GREEN),
                    Component.text(de ? "Bis zu " + rules.deliveryBatch() + " Gegenstände abgeben" : "Hand in up to " + rules.deliveryBatch() + " items"),
                    clicker -> {
                        deliver(clicker, faction, need);
                        show(clicker, faction);
                    }));
        }
        if (Factions.get().getTownCharters().enabled()) {
            var charter = Factions.get().getTownCharters().of(faction);
            buttons.add(FDialogFactory.button(Component.text((de ? "Stadtrecht: " : "Charter: ") + (charter == null ? (de ? "keines" : "none") : charter.name(de))),
                    charter == null ? null : Component.text(charter.description(de)),
                    clicker -> CharterDialog.show(clicker, faction)));
        }
        if (faction.getAlliance() != null) {
            buttons.add(FDialogFactory.button(Component.text(de ? "Kriegsvorräte ansehen" : "View war supplies"), null,
                    clicker -> FactionEconomyUi.get().war().showChest(clicker, faction, 0, 0)));
        }
        FDialogFactory.showMultiAction(player, Component.text(faction.getName() + (de ? " – Wirtschaft" : " – Economy")), body, buttons);
    }

    private static @Nullable Resource mostNeeded(@NotNull EconomyCycleReport report, @NotNull EconomyRules rules, @NotNull Faction faction) {
        return rules.deliveries().keySet().stream()
                .filter(resource -> !faction.getStorage().isFull(resource))
                .filter(resource -> {
                    ResourceFlowReport flow = report.resources().get(resource);
                    return flow != null && flow.net() < 0;
                })
                .min(Comparator.comparingDouble(resource -> report.resources().get(resource).net()))
                .orElse(null);
    }

    private static void deliver(@NotNull Player player, @NotNull Faction faction, @NotNull Resource resource) {
        boolean de = player.locale().getLanguage().equals("de");
        EconomyRules.Delivery delivery = Factions.get().getEconomyRules().deliveries().get(resource);
        if (delivery == null) {
            return;
        }
        int room = Math.max(0, faction.getStorage().getResourceLimit(resource) - faction.getStorage().getResource(resource));
        int items = Math.min(count(player, delivery.item()), Factions.get().getEconomyRules().deliveryBatch());
        int units = Math.min(room, items / delivery.itemsPerUnit());
        if (units <= 0) {
            player.sendMessage(Component.text(de ? "Nichts zu liefern: zu wenige Gegenstände oder das Lager ist voll."
                    : "Nothing to deliver: not enough items, or the storage is full.", NamedTextColor.RED));
            return;
        }
        int taken = units * delivery.itemsPerUnit();
        Map<Integer, ItemStack> missing = player.getInventory().removeItem(new ItemStack(delivery.item(), taken));
        int notTaken = missing.values().stream().mapToInt(ItemStack::getAmount).sum();
        units = (taken - notTaken) / delivery.itemsPerUnit();
        faction.getStorage().addResource(resource, units);
        player.sendMessage(Component.text(de ? "Geliefert: " + units + " " : "Delivered " + units + " ", NamedTextColor.GREEN)
                .append(resource.displayName()));
    }

    private static int count(@NotNull Player player, @NotNull org.bukkit.Material item) {
        int total = 0;
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack != null && stack.getType() == item && !stack.hasItemMeta()) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    private static @NotNull Component line(@NotNull String label, @NotNull String value, @NotNull NamedTextColor color) {
        return Component.text(label + ": ", NamedTextColor.WHITE).append(Component.text(value, color));
    }

    private static @NotNull String pretty(@NotNull String name) {
        String lower = name.toLowerCase().replace('_', ' ');
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }
}

package de.erethon.factions.economy.gui;

import de.erethon.factions.Factions;
import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.economy.charter.TownCharters;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/** Shows the town's charter. Leaders and officers can pick a different one when the cooldown allows it. */
public final class CharterDialog {

    private CharterDialog() {
    }

    public static void show(@NotNull Player player, @NotNull Faction faction) {
        boolean de = player.locale().getLanguage().equals("de");
        TownCharters charters = Factions.get().getTownCharters();
        if (!charters.enabled() || charters.charters().isEmpty()) {
            player.sendMessage(Component.text(de ? "Stadtrechte sind derzeit deaktiviert." : "Town charters are currently disabled.", NamedTextColor.RED));
            return;
        }
        FPlayer fPlayer = Factions.get().getFPlayerCache().getByPlayer(player);
        boolean privileged = fPlayer != null && faction.isPrivileged(fPlayer);
        TownCharters.Charter current = charters.of(faction);
        long remaining = charters.remainingCooldown(faction);

        List<Component> body = new ArrayList<>();
        body.add(Component.text(de ? "Ein Stadtrecht macht eure Stadt zum Spezialisten, den die Allianz braucht."
                : "A charter makes your town a specialist your alliance needs.", NamedTextColor.GRAY));
        body.add(Component.empty());
        body.add(Component.text(de ? "Aktuell: " : "Current: ", NamedTextColor.WHITE)
                .append(current == null ? Component.text(de ? "keines" : "none", NamedTextColor.DARK_GRAY)
                        : Component.text(current.name(de) + " – " + current.description(de), NamedTextColor.GOLD)));
        if (remaining > 0) {
            long hours = Math.max(1, remaining / 3_600_000L);
            body.add(Component.text(de ? "Wechsel möglich in " + format(hours, true) : "Can change in " + format(hours, false), NamedTextColor.GRAY));
        }
        if (!privileged) {
            body.add(Component.text(de ? "Nur Anführer und Offiziere können das Stadtrecht ändern." : "Only leaders and officers can change the charter.", NamedTextColor.GRAY));
        }

        List<FDialogFactory.Button> buttons = new ArrayList<>();
        if (privileged && remaining <= 0) {
            for (TownCharters.Charter charter : charters.charters().values()) {
                if (charter.isHidden() || current != null && current.id().equals(charter.id())) continue;
                buttons.add(FDialogFactory.closingButton(Component.text(charter.name(de), NamedTextColor.GOLD),
                        Component.text(charter.description(de)),
                        clicker -> choose(clicker, faction, charter)));
            }
        }
        FDialogFactory.showMultiAction(player, Component.text(faction.getName() + (de ? " – Stadtrecht" : " – Charter")), body, buttons);
    }

    private static void choose(@NotNull Player player, @NotNull Faction faction, @NotNull TownCharters.Charter charter) {
        boolean de = player.locale().getLanguage().equals("de");
        TownCharters charters = Factions.get().getTownCharters();
        FPlayer fPlayer = Factions.get().getFPlayerCache().getByPlayer(player);
        if (fPlayer == null || !faction.isPrivileged(fPlayer) || charters.remainingCooldown(faction) > 0) {
            player.sendMessage(Component.text(de ? "Das Stadtrecht kann gerade nicht geändert werden." : "The charter cannot be changed right now.", NamedTextColor.RED));
            return;
        }
        faction.setCharter(charter.id());
        faction.sendMessage(Component.text(de ? player.getName() + " hat das Stadtrecht " + charter.name(true) + " gewählt: " + charter.description(true)
                : player.getName() + " chose the charter " + charter.name(false) + ": " + charter.description(false), NamedTextColor.GOLD));
    }

    private static @NotNull String format(long hours, boolean de) {
        if (hours >= 48) return (hours / 24) + (de ? " Tagen" : " days");
        return hours + (de ? " Stunden" : " hours");
    }
}

package de.erethon.factions.region.living;

import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.dialog.FDialogFactory.Button;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.recruitment.BoardPlaces.Board;
import de.erethon.factions.region.PvERegion;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionMap;
import de.erethon.factions.region.living.Contract.Task;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import static de.erethon.factions.region.living.LivingRegions.text;

/** The windows with contracts, wanted leaders and the state of the regions. */
public final class LivingDialogs {

    private LivingDialogs() {
    }

    private static @Nullable LivingRegions living() {
        return Factions.get().getLivingRegions();
    }

    private static @Nullable Alliance alliance(Player player) {
        FPlayer fPlayer = Factions.get().getFPlayerCache().getByPlayer(player);
        return fPlayer == null ? null : fPlayer.getAlliance();
    }

    /** @param board the one the player stands at, or null anywhere else */
    public static void showContracts(@NotNull Player player, @Nullable Board board) {
        LivingRegions living = living();
        if (living == null) return;
        List<Contract> contracts = living.contracts().of(player);
        List<Component> body = new ArrayList<>();
        List<Button> buttons = new ArrayList<>();
        if (alliance(player) == null) body.add(text("board.noAlliance"));
        else if (contracts.isEmpty()) body.add(text("board.none"));
        else body.add(text("board.count", Component.text(contracts.stream().filter(contract -> living.contracts().isDone(player, contract)).count()), Component.text(contracts.size())));
        for (Contract contract : contracts) {
            Component label = Component.text(contract.name().in(player.locale()));
            Region region = Factions.get().getRegionManager().getRegionById(contract.region());
            if (living.contracts().isDone(player, contract)) label = label.color(NamedTextColor.DARK_GRAY);
            Component where = region == null ? Component.empty() : Component.text(region.getName(true));
            buttons.add(FDialogFactory.button(label, Component.join(JoinConfiguration.separator(Component.text(" · ")), contract.task().displayName(), where),
                    clicker -> showContract(clicker, contract, board)));
        }
        buttons.add(FDialogFactory.button(text("wanted.title"), null, clicker -> showWanted(clicker, board)));
        buttons.add(FDialogFactory.button(text("regions.title"), null, clicker -> showRegions(clicker, board)));
        FDialogFactory.showMultiAction(player, text("board.title"), body, buttons, clicker -> showContracts(clicker, board));
    }

    private static void showContract(Player player, Contract contract, @Nullable Board board) {
        LivingRegions living = living();
        if (living == null) return;
        Contracts contracts = living.contracts();
        Region region = Factions.get().getRegionManager().getRegionById(contract.region());
        List<Component> body = new ArrayList<>();
        List<Button> buttons = new ArrayList<>();
        if (!contract.reason().in(player.locale()).isBlank()) {
            body.add(Component.text(contract.reason().in(player.locale())));
            body.add(Component.empty());
        }
        body.add(text("contract.task", contract.task().displayName()));
        if (region != null) {
            Component name = Component.text(region.getName(true));
            if (region.getAlliance() != null) name = name.append(Component.text(" (")).append(region.getAlliance().getColoredName()).append(Component.text(")"));
            body.add(text("contract.region", name));
            if (contract.task() != Task.DELIVER) body.add(text("contract.threat", living.threat(region).displayName()));
        }
        Location place = contracts.destination(contract);
        if (place != null) body.add(text("contract.place", Component.text(place.getBlockX() + ", " + place.getBlockZ())));
        body.add(text("contract.group", contract.groupName()));
        body.add(text("contract.minutes", Component.text(contract.minutes())));
        Contracts.Reward reward = contracts.reward(player, contract);
        List<Component> rewards = new ArrayList<>();
        if (reward.xp() > 0) rewards.add(text("reward.xp", Component.text(reward.xp())));
        reward.items().forEach((id, amount) -> {
            ItemStack item = Contracts.item(id);
            if (item != null) rewards.add(Component.text(amount + " ").append(item.effectiveName()));
        });
        if (reward.supplies() > 0) rewards.add(text("reward.supplies", Component.text(reward.supplies())));
        body.add(text("contract.reward", Component.join(JoinConfiguration.commas(true), rewards)));
        if (contracts.isDone(player, contract)) {
            body.add(text("contract.finished"));
        } else if (contract.task() == Task.DELIVER) {
            if (contracts.isCarrying(player, contract)) body.add(text("contract.carrying"));
            else if (board == null || board.id().equals(contract.board())) body.add(text("contract.fetch"));
            else buttons.add(FDialogFactory.button(text("contract.take"), null, clicker -> {
                contracts.takeLetters(clicker, contract);
                showContract(clicker, contract, board);
            }));
        }
        // Letters only lead somewhere once they have been picked up.
        boolean open = !contracts.isDone(player, contract) && (contract.task() != Task.DELIVER || contracts.isCarrying(player, contract));
        if (open && place != null && place.getWorld().equals(player.getWorld())) {
            buttons.add(FDialogFactory.closingButton(text("contract.way"), null, clicker -> lead(clicker, contract)));
        }
        buttons.add(FDialogFactory.button(text("board.title"), null, clicker -> showContracts(clicker, board)));
        FDialogFactory.showMultiAction(player, Component.text(contract.name().in(player.locale())), body, buttons);
    }

    private static void lead(Player player, Contract contract) {
        LivingRegions living = living();
        // The team may have moved the place since the window was opened.
        Location place = living == null ? null : living.contracts().destination(contract);
        if (place != null) lead(player, place, contract.name().in(player.locale()));
    }

    private static void lead(Player player, Location place, String name) {
        RegionMap map = Bukkit.getServicesManager().load(RegionMap.class);
        if (place.getWorld().equals(player.getWorld()) && map != null
                && map.navigate(player, place.getBlockX(), place.getBlockZ(), Component.text(name))) return;
        LivingRegions.tell(List.of(player), "contract.noWay", Component.text(place.getBlockX() + ", " + place.getBlockZ()));
    }

    private static void showWanted(Player player, @Nullable Board board) {
        LivingRegions living = living();
        if (living == null) return;
        List<Component> body = new ArrayList<>();
        List<Button> buttons = new ArrayList<>();
        if (living.leaders().isEmpty()) body.add(text("wanted.none"));
        for (Leader leader : living.leaders()) {
            Region region = Factions.get().getRegionManager().getRegionById(leader.region());
            if (region == null) continue;
            buttons.add(FDialogFactory.button(Component.text(leader.fullName(player.locale())), Component.text(region.getName(true)), clicker -> showLeader(clicker, leader, board)));
        }
        buttons.add(FDialogFactory.button(text("board.title"), null, clicker -> showContracts(clicker, board)));
        FDialogFactory.showMultiAction(player, text("wanted.title"), body, buttons, clicker -> showWanted(clicker, board));
    }

    private static void showLeader(Player player, Leader leader, @Nullable Board board) {
        LivingRegions living = living();
        if (living == null) return;
        Region region = Factions.get().getRegionManager().getRegionById(leader.region());
        Theme theme = living.config().themes().get(leader.theme());
        List<Component> body = new ArrayList<>();
        if (theme != null) body.add(text("wanted.leads", Component.text(theme.name().in(player.locale()))));
        if (region != null) body.add(text("wanted.region", Component.text(region.getName(true))));
        body.add(text("wanted.traits", Component.join(JoinConfiguration.commas(true), leader.traits().stream().map(LeaderTrait::displayName).toList())));
        body.add(text("wanted.days", Component.text(Math.max(1, living.day() - leader.since() + 1))));
        body.add(text("wanted.moves", Component.text(leader.moves() + 1)));
        body.add(text("wanted.held", Component.text(leader.held())));
        List<Button> buttons = new ArrayList<>();
        Location hideout = hideout(living, leader);
        if (hideout != null) {
            body.add(text("contract.place", Component.text(hideout.getBlockX() + ", " + hideout.getBlockZ())));
            if (hideout.getWorld().equals(player.getWorld())) {
                buttons.add(FDialogFactory.closingButton(text("contract.way"), null, clicker -> lead(clicker, hideout, leader.fullName(clicker.locale()))));
            }
        }
        buttons.add(FDialogFactory.button(text("wanted.title"), null, clicker -> showWanted(clicker, board)));
        FDialogFactory.showMultiAction(player, Component.text(leader.fullName(player.locale())), body, buttons);
    }

    private static @Nullable Location hideout(LivingRegions living, Leader leader) {
        SiteStore.Site site = living.hideout(leader);
        World world = site == null ? null : Bukkit.getWorld(site.world());
        return world == null ? null : new Location(world, site.x(), site.y(), site.z());
    }

    private static void showRegions(Player player, @Nullable Board board) {
        LivingRegions living = living();
        if (living == null) return;
        Alliance own = alliance(player);
        List<Component> body = new ArrayList<>();
        List<Region> regions = living.activeRegions().stream()
                .sorted(Comparator.comparing((Region region) -> region.getAlliance() != own).thenComparing(Comparator.comparingDouble(living::threatValue).reversed())).toList();
        body.add(text(regions.isEmpty() ? "regions.none" : "regions.standings"));
        for (Region region : regions) {
            Component name = Component.text(region.getName(true));
            if (region.getAlliance() != null) name = name.color(region.getAlliance().getColor());
            Influence.Standing standing = region instanceof PvERegion pve ? living.standing(pve, own) : Influence.Standing.STRANGER;
            body.add(text("regions.line", name, living.threat(region).displayName(), text("standing." + standing.name().toLowerCase(Locale.ROOT))));
        }
        FDialogFactory.showMultiAction(player, text("regions.title"), body,
                List.of(FDialogFactory.button(text("board.title"), null, clicker -> showContracts(clicker, board))), clicker -> showRegions(clicker, board));
    }
}

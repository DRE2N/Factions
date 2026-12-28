package de.erethon.factions.economy.contract;

import de.erethon.factions.Factions;
import de.erethon.factions.buildpalette.BuildPaletteManager;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.economy.EconomyRules;
import de.erethon.factions.economy.FEconomy;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.home.Items;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.recruitment.BoardPlaces.Board;
import de.erethon.factions.region.Region;
import de.erethon.factions.util.FLogger;
import de.erethon.tyche.EconomyService;
import de.erethon.tyche.exceptions.InsufficientFundsException;
import de.erethon.tyche.models.OwnerType;
import de.erethon.tyche.models.Transaction;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Contracts that towns give out for goods. The reward leaves the treasury when a contract is posted and waits on an
 * account of its own, so it can never be paid twice or be missing later. Everything here runs on the main thread.
 */
public final class TownContracts {

    private static final int CHECK_TICKS = 1200;
    private static final int BOARD_RADIUS = 16;

    /** Why someone cannot deliver. */
    public enum Problem {
        GONE, OTHER_ALLIANCE, OWN, TOO_FAR, STORAGE_FULL, FROM_DEPOT, NO_GOODS;

        public @NotNull Component message() {
            return text("problem." + name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    private final Factions plugin;
    private final Map<UUID, TownContract> contracts = new HashMap<>();
    /** Contracts with payments on their way, and how many. They stay open until all have arrived. */
    private final Map<UUID, Integer> paying = new HashMap<>();
    private final Set<UUID> busy = new HashSet<>();
    private final Set<Integer> posting = new HashSet<>();
    private final BukkitTask task;

    public TownContracts(@NotNull Factions plugin) {
        this.plugin = plugin;
        for (TownContract contract : plugin.getDatabaseManager().loadTownContracts()) contracts.put(contract.id(), contract);
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::closeOld, CHECK_TICKS, CHECK_TICKS);
    }

    public void shutdown() {
        task.cancel();
    }

    static @NotNull Component text(@NotNull String key, @NotNull Component... args) {
        return Component.translatable("factions.townContract." + key, args);
    }

    public @NotNull EconomyRules.TownContracts rules() {
        return plugin.getEconomyRules().townContracts();
    }

    public @Nullable TownContract get(@NotNull UUID id) {
        TownContract contract = contracts.get(id);
        return contract == null || !isOpen(contract) ? null : contract;
    }

    public @Nullable Faction faction(@NotNull TownContract contract) {
        return plugin.getFactionCache().getById(contract.faction());
    }

    public @Nullable EconomyRules.Delivery delivery(@NotNull Resource resource) {
        return plugin.getEconomyRules().deliveries().get(resource);
    }

    private boolean isOpen(TownContract contract) {
        return contract.open() > 0 && contract.expires() > System.currentTimeMillis() && faction(contract) != null && delivery(contract.resource()) != null;
    }

    /** The open contracts of all towns of an alliance, those that end first in front. */
    public @NotNull List<TownContract> of(@Nullable Alliance alliance) {
        if (alliance == null || !rules().enabled()) return List.of();
        return contracts.values().stream().filter(contract -> isOpen(contract) && faction(contract).getAlliance() == alliance)
                .sorted(Comparator.comparingLong(TownContract::expires).thenComparing(TownContract::id)).toList();
    }

    public long count(@NotNull Faction faction) {
        return contracts.values().stream().filter(contract -> contract.faction() == faction.getId() && contract.project() == null).count();
    }

    public boolean mayPost(@NotNull Player player) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        return rules().enabled() && plugin.hasEconomyProvider() && fPlayer != null && fPlayer.getFaction() != null && fPlayer.getFaction().isPrivileged(fPlayer);
    }

    public boolean mayWithdraw(@NotNull Player player, @NotNull TownContract contract) {
        Faction faction = faction(contract);
        return faction != null && contract.project() == null && faction.isPrivileged(player);
    }

    // Posting

    public void post(@NotNull Player player, @NotNull Resource resource, int amount, long reward, @NotNull Runnable done) {
        if (!mayPost(player)) return;
        Faction faction = plugin.getFPlayerCache().getByPlayer(player).getFaction();
        Component problem = problem(faction, resource, amount, reward);
        if (problem != null) {
            player.sendMessage(problem);
            return;
        }
        long expires = System.currentTimeMillis() + TimeUnit.DAYS.toMillis(rules().days());
        post(player, faction, resource, amount, reward, expires, null, posted -> {
            if (!posted) return;
            faction.sendMessage(text("posted", Component.text(player.getName()), resource.displayName(), Component.text(reward)));
            done.run();
        });
    }

    /** Asks for one of the goods of a project. It hangs on the boards like all others. */
    public void postForProject(@NotNull Player player, @NotNull Faction faction, @NotNull Resource resource, int amount, long reward, long expires, @NotNull UUID project,
                               @NotNull Consumer<Boolean> done) {
        post(player, faction, resource, amount, reward, expires, project, done);
    }

    private void post(Player player, Faction faction, Resource resource, int amount, long reward, long expires, @Nullable UUID project, Consumer<Boolean> done) {
        if (!posting.add(faction.getId())) {
            done.accept(false);
            return;
        }
        TownContract contract = new TownContract(UUID.randomUUID(), faction.getId(), faction.getAlliance().getId(), player.getUniqueId(), resource, amount, 0,
                reward, 0, expires, project);
        // Saved before the money moves: without its money a contract pays nobody, but money without a contract would be lost.
        plugin.getDatabaseManager().insertTownContract(contract)
                .thenCompose(saved -> transfer(faction.getUniqueId(), OwnerType.FACTION, contract.id(), OwnerType.SYSTEM, reward,
                        "Town contract of " + faction.getName() + ": " + amount + " " + resource.getId(), player.getUniqueId()))
                .whenComplete((transaction, error) -> onMain(() -> {
                    posting.remove(faction.getId());
                    if (error != null) {
                        plugin.getDatabaseManager().deleteTownContract(contract.id());
                        if (!isBroke(error)) FLogger.ERROR.log("Could not post the contract of " + faction.getName() + ": " + error);
                        player.sendMessage(text(isBroke(error) ? "treasuryEmpty" : "failed", Component.text(reward)));
                        done.accept(false);
                        return;
                    }
                    contracts.put(contract.id(), contract);
                    refreshBoards();
                    done.accept(true);
                }));
    }

    public @Nullable Component problem(@NotNull Faction faction, @NotNull Resource resource, int amount, long reward) {
        EconomyRules.TownContracts rules = rules();
        if (delivery(resource) == null) return text("problem.gone");
        if (count(faction) >= rules.perTown()) return text("tooMany", Component.text(rules.perTown()));
        if (amount < 1 || amount > rules.maximumUnits()) return text("badAmount", Component.text(rules.maximumUnits()));
        long most = rules.maximumReward(amount);
        return reward < 1 || reward > most ? text("badReward", Component.text(most)) : null;
    }

    // Delivering

    /** Goods are handed in at a board or in the town itself. */
    private boolean isThere(Player player, Faction faction, @Nullable Board board) {
        if (board != null && player.getWorld().equals(board.loadedWorld())
                && Math.hypot(player.getX() - board.x(), player.getZ() - board.z()) <= BOARD_RADIUS) return true;
        Region region = plugin.getRegionManager().getRegionByLocation(player.getLocation());
        return region != null && faction.getRegions().contains(region);
    }

    public int held(@NotNull Player player, @NotNull TownContract contract) {
        EconomyRules.Delivery delivery = delivery(contract.resource());
        return delivery == null ? 0 : Items.count(player, delivery.item().getKey().toString());
    }

    /** Units the player can hand in right now. */
    public int deliverable(@NotNull Player player, @NotNull TownContract contract) {
        EconomyRules.Delivery delivery = delivery(contract.resource());
        return delivery == null ? 0 : Math.max(0, Math.min(Math.min(contract.open(), room(contract)), held(player, contract) / delivery.itemsPerUnit()));
    }

    public int room(@NotNull TownContract contract) {
        Faction faction = faction(contract);
        // The goods of a project are used up by it.
        if (contract.project() != null) return contract.open();
        return faction == null ? 0 : faction.getStorage().getResourceLimit(contract.resource()) - faction.getStorage().getResource(contract.resource());
    }

    public @Nullable Problem problem(@NotNull Player player, @NotNull TownContract contract, @Nullable Board board) {
        if (get(contract.id()) == null || !rules().enabled() || !plugin.hasEconomyProvider()) return Problem.GONE;
        Faction faction = faction(contract);
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        if (fPlayer == null || fPlayer.getAlliance() != faction.getAlliance()) return Problem.OTHER_ALLIANCE;
        if (contract.author().equals(player.getUniqueId())) return Problem.OWN;
        if (!isThere(player, faction, board)) return Problem.TOO_FAR;
        if (room(contract) <= 0) return Problem.STORAGE_FULL;
        if (tookFreeBlocks(player, contract.resource())) return Problem.FROM_DEPOT;
        return deliverable(player, contract) <= 0 ? Problem.NO_GOODS : null;
    }

    /** Nobody is paid for goods that a town gave away for free the same day. */
    private boolean tookFreeBlocks(Player player, Resource resource) {
        BuildPaletteManager depot = plugin.getBuildPaletteManager();
        return depot != null && depot.getPalettes().stream().anyMatch(palette -> palette.resource() == resource && depot.getUsedToday(player.getUniqueId(), palette) > 0);
    }

    public void deliver(@NotNull Player player, @NotNull UUID id, int most, @Nullable Board board, @NotNull Runnable done) {
        UUID uuid = player.getUniqueId();
        if (busy.contains(uuid)) return;
        TownContract contract = get(id);
        Problem problem = contract == null ? Problem.GONE : problem(player, contract, board);
        if (problem != null) {
            player.sendMessage(problem.message());
            return;
        }
        Faction faction = faction(contract);
        EconomyRules.Delivery delivery = delivery(contract.resource());
        int units = Math.min(most, deliverable(player, contract));
        if (units <= 0) return;
        int items = units * delivery.itemsPerUnit();
        long pay = contract.pay(units);
        Items.take(player, delivery.item().getKey().toString(), items);
        if (contract.project() == null) faction.getStorage().addResource(contract.resource(), units);
        change(contract, units, pay);
        busy.add(uuid);
        paying.merge(id, 1, Integer::sum);
        CompletableFuture<Transaction> payment = pay == 0 ? CompletableFuture.completedFuture(null)
                : transfer(id, OwnerType.SYSTEM, uuid, OwnerType.PLAYER, pay, "Delivery to " + faction.getName() + ": " + units + " " + contract.resource().getId(), uuid);
        payment.whenComplete((transaction, error) -> onMain(() -> {
            busy.remove(uuid);
            paying.computeIfPresent(id, (key, count) -> count > 1 ? count - 1 : null);
            TownContract now = contracts.get(id);
            if (error != null) {
                FLogger.ERROR.log("Could not pay " + pay + " herones to " + uuid + " for the contract " + id + ": " + error);
                if (contract.project() == null) faction.getStorage().removeResource(contract.resource(), units);
                change(now, -units, -pay);
                giveBack(player, delivery, items);
                player.sendMessage(text("failed"));
                if (isBroke(error)) close(now);
            } else {
                player.sendMessage(text("delivered", Component.text(items), itemName(player, delivery), Component.text(pay)));
                if (contract.project() != null && !plugin.getTownProjects().delivered(contract.project(), uuid, player.getName(), contract.resource(), units)) {
                    faction.getStorage().addResource(contract.resource(), units);
                }
                if (now.open() <= 0) {
                    faction.sendMessage(text("complete", contract.resource().displayName()));
                    close(now);
                }
            }
            done.run();
        }));
    }

    private static Component itemName(Player player, EconomyRules.Delivery delivery) {
        return Component.translatable(delivery.item().translationKey());
    }

    private void change(TownContract contract, int units, long pay) {
        contracts.put(contract.id(), contract.with(units, pay));
        plugin.getDatabaseManager().changeTownContract(contract.id(), units, pay);
    }

    private static void giveBack(Player player, EconomyRules.Delivery delivery, int items) {
        if (!player.isOnline()) {
            FLogger.ERROR.log(player.getUniqueId() + " left before getting back " + items + " " + delivery.item());
            return;
        }
        int size = delivery.item().getMaxStackSize();
        for (int left = items; left > 0; left -= size) {
            player.getInventory().addItem(new ItemStack(delivery.item(), Math.min(left, size))).values()
                    .forEach(rest -> player.getWorld().dropItemNaturally(player.getLocation(), rest));
        }
    }

    // Ending

    public void withdraw(@NotNull Player player, @NotNull UUID id) {
        TownContract contract = get(id);
        if (contract == null || !mayWithdraw(player, contract)) return;
        player.sendMessage(close(contract) ? text("withdrawn", Component.text(contract.unpaid())) : text("failed"));
    }

    /** Takes down what is left of a project. The rest of the reward goes back to the town. */
    public void closeProject(@NotNull UUID project) {
        List.copyOf(contracts.values()).stream().filter(contract -> project.equals(contract.project())).forEach(contract -> {
            // Those with payments on their way end with the next check.
            if (!close(contract)) contracts.put(contract.id(), ended(contracts.getOrDefault(contract.id(), contract)));
        });
    }

    private void closeOld() {
        List.copyOf(contracts.values()).stream()
                .filter(contract -> contract.open() <= 0 || contract.expires() <= System.currentTimeMillis() || faction(contract) == null)
                .forEach(this::close);
    }

    /** Takes a contract down and gives back what is left of the reward. */
    private boolean close(TownContract contract) {
        if (paying.containsKey(contract.id()) || !plugin.hasEconomyProvider() || contracts.remove(contract.id()) == null) return false;
        refreshBoards();
        Faction faction = faction(contract);
        Alliance alliance = plugin.getAllianceCache().getById(contract.alliance());
        UUID owner = faction != null ? faction.getUniqueId() : alliance != null ? alliance.getUniqueId() : null;
        if (contract.unpaid() <= 0 || owner == null) {
            plugin.getDatabaseManager().deleteTownContract(contract.id());
            return true;
        }
        transfer(contract.id(), OwnerType.SYSTEM, owner, OwnerType.FACTION, contract.unpaid(), "Rest of a town contract", null)
                .whenComplete((transaction, error) -> {
                    // Without money it had been given back before the server stopped.
                    if (error == null || isBroke(error)) {
                        plugin.getDatabaseManager().deleteTownContract(contract.id());
                        return;
                    }
                    FLogger.ERROR.log("Could not give back the rest of the contract " + contract.id() + ", trying again: " + error);
                    onMain(() -> contracts.put(contract.id(), ended(contract)));
                });
        return true;
    }

    private static TownContract ended(TownContract contract) {
        return new TownContract(contract.id(), contract.faction(), contract.alliance(), contract.author(), contract.resource(), contract.amount(),
                contract.delivered(), contract.reward(), contract.paid(), 0, contract.project());
    }

    // Helpers

    private CompletableFuture<Transaction> transfer(UUID from, OwnerType fromType, UUID to, OwnerType toType, long amount, String reason, @Nullable UUID initiator) {
        EconomyService economy = plugin.getEconomyService();
        return economy.transfer(from, fromType, to, toType, FEconomy.TAX_CURRENCY, amount, reason, initiator);
    }

    private static boolean isBroke(Throwable error) {
        Throwable cause = error;
        while (cause instanceof CompletionException && cause.getCause() != null) cause = cause.getCause();
        return cause instanceof InsufficientFundsException;
    }

    private void onMain(Runnable action) {
        if (plugin.isEnabled()) Bukkit.getScheduler().runTask(plugin, action);
    }

    private void refreshBoards() {
        if (plugin.getLivingRegions() != null) plugin.getLivingRegions().contracts().boards().update();
    }
}

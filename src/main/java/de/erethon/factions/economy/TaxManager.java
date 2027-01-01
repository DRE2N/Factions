package de.erethon.factions.economy;

import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.event.FactionDisbandEvent;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.util.FLogger;
import de.erethon.factions.util.FUtil;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;

/**
 * @author Fyreum
 */
public class TaxManager {

    private static final long CHECK_TICKS = 20L * 60;
    private static final String LAST_PAYDAY = "lastPayday";
    private static final String UNFINISHED = "unfinished";

    final Factions plugin = Factions.get();
    private final File stateFile = new File(plugin.getDataFolder(), "payday-state.yml");
    private BukkitTask factionTaxTask;
    private LocalDate lastPayday;
    private final Deque<Integer> due = new ArrayDeque<>();
    private BukkitTask paydayTask;

    /** Checks every minute, so neither lag nor a restart at noon can skip a day. */
    public void runFactionTaxTask() {
        if (factionTaxTask != null) {
            factionTaxTask.cancel();
        }
        YamlConfiguration state = YamlConfiguration.loadConfiguration(stateFile);
        String saved = state.getString(LAST_PAYDAY);
        try {
            lastPayday = saved == null ? null : LocalDate.parse(saved);
        } catch (DateTimeParseException e) {
            FLogger.ERROR.log("Invalid date in " + stateFile.getName() + ": " + saved);
        }
        if (lastPayday == null) { // Nobody pays for the time before the first payday
            setLastPayday(latestPayday(FUtil.getDateTime()));
        }
        List<Integer> left = state.getIntegerList(UNFINISHED);
        if (!left.isEmpty()) {
            save(List.of()); // First here as well
            tax(left);
        }
        // Run this on the main thread, as effects might spawn entities, access blocks, etc.
        factionTaxTask = Bukkit.getScheduler().runTaskTimer(plugin, this::checkPayday, CHECK_TICKS, CHECK_TICKS);
    }

    private void checkPayday() {
        LocalDate latest = latestPayday(FUtil.getDateTime());
        if (!latest.isAfter(lastPayday)) {
            return;
        }
        // Saved first, so nobody pays twice if the server stops in between. Days without a server are not made up for.
        setLastPayday(latest);
        taxFactions();
    }

    /** @return the day of the last 12:00h that has passed */
    static @NotNull LocalDate latestPayday(@NotNull ZonedDateTime now) {
        return now.toLocalTime().isBefore(LocalTime.NOON) ? now.toLocalDate().minusDays(1) : now.toLocalDate();
    }

    /** @return the next 12:00h */
    public static @NotNull ZonedDateTime nextPayday(@NotNull ZonedDateTime now) {
        return latestPayday(now).plusDays(1).atTime(LocalTime.NOON).atZone(now.getZone());
    }

    private void setLastPayday(LocalDate day) {
        lastPayday = day;
        save(List.of());
    }

    private void save(Collection<Integer> unfinished) {
        YamlConfiguration state = new YamlConfiguration();
        state.set(LAST_PAYDAY, lastPayday.toString());
        state.set(UNFINISHED, unfinished.isEmpty() ? null : List.copyOf(unfinished));
        try {
            state.save(stateFile);
        } catch (IOException e) {
            FLogger.ERROR.log("Could not save " + stateFile.getName() + ": " + e.getMessage());
        }
    }

    /**
     * This method is called each day at 12:00h. The factions take their turn one after the other, as each of them is a
     * lot of work. A turn takes a few ticks, because nothing goes on before the economy has confirmed what was paid.
     */
    public void taxFactions() {
        List<Integer> factions = new ArrayList<>();
        plugin.getFactionCache().forEach(faction -> factions.add(faction.getId()));
        tax(factions);
    }

    /** Whether factions still wait for their turn. Starting another payday now would tax them twice. */
    public boolean isRunning() {
        return paydayTask != null;
    }

    private void tax(List<Integer> factions) {
        due.addAll(factions);
        if (paydayTask == null) {
            paydayTask = Bukkit.getScheduler().runTaskTimer(plugin, this::taxNext, 1, 1);
        }
    }

    private void taxNext() {
        if (plugin.getPayments().isBusy()) {
            return; // The faction before still waits for its bookings
        }
        Faction faction = null;
        while (faction == null && !due.isEmpty()) {
            faction = plugin.getFactionCache().getById(due.poll()); // Some may be gone by now
        }
        if (faction == null) {
            paydayTask.cancel();
            paydayTask = null;
            return;
        }
        try {
            taxFaction(faction);
        } catch (RuntimeException e) {
            FLogger.ERROR.log("Payday of faction '" + faction.getId() + "' failed: " + e);
            e.printStackTrace();
        }
    }

    /** Those who did not have their turn yet get it after the next start. The turn that has begun must be {@link Payments#finish finished} before. */
    public void shutdown() {
        if (!due.isEmpty() && lastPayday != null) {
            save(due);
            due.clear();
        }
    }

    private void taxFaction(Faction faction) {
        if (!faction.hasAlliance()) {
            FLogger.ECONOMY.detail("Faction " + faction.getName() + " has no alliance, skipped.");
            return;
        }
        Alliance alliance = faction.getAlliance();
        faction.getEconomy().doEconomyCalculations(() -> {
            double amount = Math.round(faction.calculateRegionTaxes());
            if (amount > 0) {
                new TaxCollection(plugin.getPayments(), faction.getFAccount(), faction.getName(), alliance.getFAccount(), alliance.getName(),
                        new Town(faction, alliance)).collect(amount);
            }
        });
    }

    private class Town implements TaxCollection.Town {

        private final Faction faction;
        private final Alliance alliance;

        private Town(Faction faction, Alliance alliance) {
            this.faction = faction;
            this.alliance = alliance;
        }

        @Override
        public double getDebt() {
            return faction.getCurrentTaxDebt();
        }

        @Override
        public void debtPaid(double amount) {
            faction.removeCurrentTaxDebt(amount);
            FLogger.ECONOMY.detail("Faction '" + faction.getId() + "' paid off " + amount + " of their debt: Missing " + faction.getCurrentTaxDebt());
        }

        @Override
        public void share(double amount, @NotNull String what) {
            payAlliance(alliance, faction, amount, what);
        }

        @Override
        public void paid(double amount) {
            FLogger.ECONOMY.detail("Faction '" + faction.getId() + "' was taxed " + amount);
            faction.sendMessage(FMessage.FACTION_INFO_PAYED_DAILY_TAXES.message(faction.getFAccount().getFormatted(amount)));
        }

        @Override
        public void owes(double amount, double missing) {
            faction.addCurrentTaxDebt(missing);
            FLogger.ECONOMY.log("Faction '" + faction.getId() + "' was not able to pay the taxed amount of " + amount + ": Missing " + missing);
            alliance.sendMessage(FMessage.ALLIANCE_INFO_FACTION_CANNOT_AFFORD_DAILY_TAXES.message(faction.getName()));

            if (faction.getCurrentTaxDebt() > plugin.getFConfig().getMaximumFactionDebts().get(faction.getLevel()) && isStillThere(faction)) {
                faction.disband(FactionDisbandEvent.Reason.TOO_MUCH_TAX_DEBT);
            }
        }
    }

    private boolean isStillThere(Faction faction) {
        return plugin.getFactionCache().getById(faction.getId()) == faction;
    }

    /** Gives taxes that the faction has already paid to the alliance, and its share to the empire. */
    private void payAlliance(Alliance alliance, Faction faction, double amount, String what) {
        double rate = plugin.getFConfig().getTaxConversionRate();
        double imperial = plugin.getEdictService().getImperialTaxShare(alliance, amount);
        alliance.getFAccount().deposit((amount - imperial) * rate, FEconomy.TAX_CURRENCY, what + " from " + faction.getName(), faction.getUniqueId());
        plugin.getEdictService().payTreasury(imperial * rate, "Imperial tax from " + faction.getName(), faction.getUniqueId());
    }

}

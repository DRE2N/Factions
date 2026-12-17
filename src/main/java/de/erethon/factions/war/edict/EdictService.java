package de.erethon.factions.war.edict;

import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.economy.FEconomy;
import de.erethon.factions.util.FBroadcastUtil;
import de.erethon.factions.util.FLogger;
import net.kyori.adventure.text.Component;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The reign of the emperor (last season's winner): which edicts are active and what they change.
 * Every effect hook asks this service for a summed modifier, so edicts never touch stored data and
 * end cleanly when the next reign begins.
 */
public final class EdictService {

    private final Factions plugin;
    private final File file;
    private final List<String> active = new ArrayList<>();

    public EdictService(@NotNull Factions plugin, @NotNull File file) {
        this.plugin = plugin;
        this.file = file;
        YamlConfiguration state = YamlConfiguration.loadConfiguration(file);
        active.addAll(state.getStringList("active"));
    }

    private EdictConfig config() {
        return plugin.getEdictConfig();
    }

    /* Reign */

    public @Nullable Alliance getEmperor() {
        for (Alliance alliance : plugin.getAllianceCache()) {
            if (alliance.isCurrentEmperor()) {
                return alliance;
            }
        }
        return null;
    }

    public boolean isEmperor(@Nullable Alliance alliance) {
        return alliance != null && alliance.isCurrentEmperor();
    }

    /**
     * Starts a new reign: old edicts end, the always-on edicts apply at once, and the emperor's
     * members vote on the rest.
     */
    public void beginReign(@NotNull Alliance emperor) {
        active.clear();
        config().getAlways().forEach(edict -> active.add(edict.id()));
        save();
        FBroadcastUtil.broadcastWar(FMessage.WAR_EDICT_REIGN_BEGINS, emperor.getColoredLongName(),
                Component.text(config().getEdictsPerReign()));
        if (config().getVotable().size() >= config().getEdictsPerReign()) {
            emperor.addPoll(new EdictPoll(emperor), config().getPollHours() * 72_000L /* ticks */);
        }
    }

    /** Called by the emperor's poll with the winning votable edicts. */
    public void enact(@NotNull Alliance emperor, @NotNull List<String> chosen) {
        active.clear();
        config().getAlways().forEach(edict -> active.add(edict.id()));
        for (String id : chosen) {
            if (!active.contains(id) && config().getEdict(id) != null) {
                active.add(id);
            }
        }
        save();
        String names = getActive().stream().map(edict -> edict.name(false)).collect(Collectors.joining(", "));
        FLogger.WAR.log("Emperor " + emperor.getName() + " enacted edicts: " + names);
        FBroadcastUtil.broadcastWar(FMessage.WAR_EDICT_ENACTED, emperor.getColoredLongName(), Component.text(names));
    }

    /** Active edicts that still exist in war/edicts.yml, in file order. */
    public @NotNull List<Edict> getActive() {
        return config().getEdicts().values().stream().filter(edict -> active.contains(edict.id())).toList();
    }

    public boolean isActive(@NotNull String id) {
        return active.contains(id);
    }

    /* Effects */

    /** Sum of the values of active edicts with this effect that apply to the alliance. */
    public double getModifier(@NotNull EdictEffect effect, @Nullable Alliance alliance) {
        if (alliance == null || getEmperor() == null) {
            return 0;
        }
        boolean emperor = isEmperor(alliance);
        double sum = 0;
        for (Edict edict : getActive()) {
            if (edict.effect() == effect && edict.appliesTo(emperor)) {
                sum += edict.value();
            }
        }
        return sum;
    }

    /** Multiplier for a percent effect, never below 10 %. */
    public double getFactor(@NotNull EdictEffect effect, @Nullable Alliance alliance) {
        return Math.max(0.1, 1 + getModifier(effect, alliance));
    }

    /** Null-safe {@link #getFactor} for hooks that also run in tests without a plugin. */
    public static double factor(@NotNull EdictEffect effect, @Nullable Alliance alliance) {
        Factions plugin = Factions.get();
        return plugin == null || plugin.getEdictServiceOrNull() == null ? 1 : plugin.getEdictServiceOrNull().getFactor(effect, alliance);
    }

    /** Null-safe {@link #getRevengeDiscount}. */
    public static double revengeDiscount(@Nullable Alliance alliance) {
        Factions plugin = Factions.get();
        return plugin == null || plugin.getEdictServiceOrNull() == null ? 0 : plugin.getEdictServiceOrNull().getRevengeDiscount(alliance);
    }

    /** Revenge discount on front upgrades for every alliance except the emperor's. */
    public double getRevengeDiscount(@Nullable Alliance alliance) {
        if (alliance == null || isEmperor(alliance) || getEmperor() == null) {
            return 0;
        }
        return config().getRevengeDiscount();
    }

    /**
     * Part of an alliance tax payment that an edict raised above the normal rate and that goes to
     * the emperor instead. Zero for the emperor itself and without a tax-raising edict.
     */
    public double getImperialTaxShare(@Nullable Alliance alliance, double paid) {
        if (isEmperor(alliance)) {
            return 0;
        }
        double factor = getFactor(EdictEffect.REGION_TAX, alliance);
        return factor <= 1 ? 0 : paid - paid / factor;
    }

    /** Pays herone into the emperor's treasury, if there is an emperor. */
    public void payTreasury(double amount, @NotNull String reason, @NotNull UUID initiator) {
        Alliance emperor = getEmperor();
        if (emperor != null && amount > 0) {
            emperor.getFAccount().deposit(amount, FEconomy.TAX_CURRENCY, reason, initiator);
        }
    }

    private void save() {
        YamlConfiguration state = new YamlConfiguration();
        state.set("active", new ArrayList<>(active));
        try {
            state.save(file);
        } catch (IOException e) {
            FLogger.ERROR.log("Could not save " + file.getName() + ": " + e.getMessage());
        }
    }
}

package de.erethon.factions.war.edict;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Content configuration for imperial edicts, stored in {@code war/edicts.yml}.
 * <p>
 * The season winner rules Theanor for the next season. Its members vote {@link #getEdictsPerReign()}
 * edicts from the pool; edicts marked {@code always} are enacted without a vote. The other alliances
 * get revenge: cheaper front upgrades for the whole reign.
 */
public final class EdictConfig {

    public static final int DEFAULT_EDICTS_PER_REIGN = 2;
    public static final int DEFAULT_POLL_HOURS = 24;
    public static final double DEFAULT_REVENGE_DISCOUNT = 0.15;
    private static final Pattern ID = Pattern.compile("[a-z0-9_]+");

    private final int edictsPerReign;
    private final int pollHours;
    private final double revengeDiscount;
    private final Map<String, Edict> edicts;

    private EdictConfig(int edictsPerReign, int pollHours, double revengeDiscount, Map<String, Edict> edicts) {
        this.edictsPerReign = edictsPerReign;
        this.pollHours = pollHours;
        this.revengeDiscount = revengeDiscount;
        this.edicts = Collections.unmodifiableMap(edicts);
    }

    /** Built-in fallback: no edicts, so a missing file only disables the feature. */
    public static @NotNull EdictConfig empty() {
        return new EdictConfig(DEFAULT_EDICTS_PER_REIGN, DEFAULT_POLL_HOURS, DEFAULT_REVENGE_DISCOUNT, new LinkedHashMap<>());
    }

    /** Lenient loader: invalid edicts are skipped and numbers are clamped. Use {@link #validate} to report problems. */
    public static @NotNull EdictConfig load(@NotNull ConfigurationSection config) {
        int perReign = clamp(config.getInt("edictsPerReign", DEFAULT_EDICTS_PER_REIGN), 1, 5);
        int pollHours = clamp(config.getInt("pollHours", DEFAULT_POLL_HOURS), 1, 168);
        double revenge = Math.clamp(config.getDouble("revenge.upgradeDiscount", DEFAULT_REVENGE_DISCOUNT), 0, 0.5);
        Map<String, Edict> edicts = new LinkedHashMap<>();
        ConfigurationSection section = config.getConfigurationSection("edicts");
        if (section != null) {
            for (String id : section.getKeys(false)) {
                ConfigurationSection entry = section.getConfigurationSection(id);
                Edict edict = entry == null || !ID.matcher(id).matches() ? null : parse(id, entry);
                if (edict != null) {
                    edicts.put(id, edict);
                }
            }
        }
        return new EdictConfig(perReign, pollHours, revenge, edicts);
    }

    private static @Nullable Edict parse(String id, ConfigurationSection entry) {
        EdictEffect effect = EdictEffect.parse(entry.getString("effect"));
        EdictTarget target = EdictTarget.parse(entry.getString("target", "ALL"));
        Material icon = Material.matchMaterial(entry.getString("icon", "PAPER"));
        String nameEn = entry.getString("name.en", "");
        if (effect == null || target == null || nameEn.isBlank()) {
            return null;
        }
        double value = Math.clamp(entry.getDouble("value", 0), effect.getMin(), effect.getMax());
        return new Edict(id, nameEn, entry.getString("name.de", ""), entry.getString("description.en", ""),
                entry.getString("description.de", ""), icon == null ? Material.PAPER : icon, effect, target, value,
                entry.getBoolean("always", false));
    }

    /** Problems the content team must fix; an empty list means the file is valid. */
    public static @NotNull List<String> validate(@NotNull ConfigurationSection config) {
        List<String> problems = new ArrayList<>();
        int perReign = config.getInt("edictsPerReign", DEFAULT_EDICTS_PER_REIGN);
        if (perReign < 1 || perReign > 5) {
            problems.add("edictsPerReign must be between 1 and 5.");
        }
        int pollHours = config.getInt("pollHours", DEFAULT_POLL_HOURS);
        if (pollHours < 1 || pollHours > 168) {
            problems.add("pollHours must be between 1 and 168.");
        }
        double revenge = config.getDouble("revenge.upgradeDiscount", DEFAULT_REVENGE_DISCOUNT);
        if (revenge < 0 || revenge > 0.5) {
            problems.add("revenge.upgradeDiscount must be between 0 and 0.5.");
        }
        ConfigurationSection section = config.getConfigurationSection("edicts");
        if (section == null || section.getKeys(false).isEmpty()) {
            problems.add("edicts must contain at least one edict.");
            return problems;
        }
        int votable = 0;
        for (String id : section.getKeys(false)) {
            String where = "edicts." + id;
            if (!ID.matcher(id).matches()) {
                problems.add(where + ": id may only contain lowercase letters, digits and underscores.");
            }
            ConfigurationSection entry = section.getConfigurationSection(id);
            if (entry == null) {
                problems.add(where + " must be a section.");
                continue;
            }
            if (entry.getString("name.en", "").isBlank()) {
                problems.add(where + ".name.en is required.");
            }
            if (entry.getString("description.en", "").isBlank()) {
                problems.add(where + ".description.en is required.");
            }
            String icon = entry.getString("icon");
            if (icon != null && Material.matchMaterial(icon) == null) {
                problems.add(where + ".icon '" + icon + "' is not a known material.");
            }
            EdictEffect effect = EdictEffect.parse(entry.getString("effect"));
            if (effect == null) {
                problems.add(where + ".effect must be one of " + List.of(EdictEffect.values()) + ".");
            } else {
                double value = entry.getDouble("value", 0);
                if (value < effect.getMin() || value > effect.getMax()) {
                    problems.add(where + ".value must be between " + effect.getMin() + " and " + effect.getMax() + " for " + effect + ".");
                }
            }
            if (EdictTarget.parse(entry.getString("target", "ALL")) == null) {
                problems.add(where + ".target must be one of " + List.of(EdictTarget.values()) + ".");
            }
            if (!entry.getBoolean("always", false)) {
                votable++;
            }
        }
        if (votable < perReign) {
            problems.add("At least " + perReign + " edicts without 'always' are needed for the vote (found " + votable + ").");
        }
        return problems;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /* Getters */

    public int getEdictsPerReign() {
        return edictsPerReign;
    }

    public int getPollHours() {
        return pollHours;
    }

    public double getRevengeDiscount() {
        return revengeDiscount;
    }

    public @NotNull Map<String, Edict> getEdicts() {
        return edicts;
    }

    public @Nullable Edict getEdict(@NotNull String id) {
        return edicts.get(id);
    }

    /** Edicts the emperor votes on, in file order. */
    public @NotNull List<Edict> getVotable() {
        return edicts.values().stream().filter(edict -> !edict.always()).toList();
    }

    public @NotNull List<Edict> getAlways() {
        return edicts.values().stream().filter(Edict::always).toList();
    }
}

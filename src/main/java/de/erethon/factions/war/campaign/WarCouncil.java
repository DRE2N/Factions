package de.erethon.factions.war.campaign;

import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Buffs an alliance earned for its next war night, for example by winning its meta. They wait until a war phase
 * with PvP starts, stay for that night and are cleared when it ends.
 */
public class WarCouncil {

    public enum Buff {
        /** Objective guards spawn with more health. */
        GUARD_HEALTH,
        /** Some castle blocks are repaired without using up supplies. */
        REPAIRS;

        public static @Nullable Buff parse(@Nullable String raw) {
            if (raw == null) return null;
            try {
                return valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    private final Set<Buff> buffs = EnumSet.noneOf(Buff.class);
    private boolean nightStarted;

    public void load(@Nullable ConfigurationSection section) {
        buffs.clear();
        nightStarted = false;
        if (section == null) return;
        for (String raw : section.getStringList("buffs")) {
            Buff buff = Buff.parse(raw);
            if (buff != null) buffs.add(buff);
        }
        nightStarted = section.getBoolean("nightStarted", false);
    }

    public @NotNull Map<String, Object> serialize() {
        Map<String, Object> map = new HashMap<>();
        List<String> names = new ArrayList<>();
        buffs.forEach(buff -> names.add(buff.name()));
        map.put("buffs", names);
        map.put("nightStarted", nightStarted);
        return map;
    }

    /** @return true if the buff was new */
    public boolean grant(@NotNull Buff buff) {
        return buffs.add(buff);
    }

    public boolean has(@NotNull Buff buff) {
        return buffs.contains(buff);
    }

    /** True while the buff applies: it was earned and a war night is running. */
    public boolean isActive(@NotNull Buff buff, boolean pvpPhase) {
        return pvpPhase && buffs.contains(buff);
    }

    public @NotNull Set<Buff> getBuffs() {
        return Set.copyOf(buffs);
    }

    /**
     * Follows the war phases.
     *
     * @return true if the state changed and should be saved
     */
    public boolean onPhaseChange(boolean pvpBefore, boolean pvpAfter) {
        if (buffs.isEmpty()) return false;
        if (!pvpBefore && pvpAfter && !nightStarted) {
            nightStarted = true;
            return true;
        }
        if (pvpBefore && !pvpAfter && nightStarted) {
            buffs.clear();
            nightStarted = false;
            return true;
        }
        return false;
    }
}

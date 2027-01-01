package de.erethon.factions.alliance;

import de.erethon.factions.Factions;
import de.erethon.factions.entity.FEntityCache;
import de.erethon.factions.util.FLogger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * @author Fyreum
 */
public class AllianceCache extends FEntityCache<Alliance> {

    public AllianceCache(@NotNull File folder) {
        super(folder);
    }

    @Override
    protected @Nullable Alliance create(@NotNull File file) {
        try {
            int id = Integer.parseInt(file.getName().replace(".yml", ""));
            return new Alliance(file, Factions.get().getDatabaseManager().loadAllianceId(id).orElse(null));
        } catch (NumberFormatException e) {
            FLogger.ERROR.log("Couldn't load alliance file '" + file.getName() + "': Invalid ID");
            return null;
        }
    }

    @Override
    public void loadAll() {
        super.loadAll();
        FLogger.INFO.log("Loaded " + cache.size() + " alliances");
    }

    /** Whether the state of every alliance could be read. */
    public boolean isComplete() {
        return cache.values().stream().allMatch(Alliance::isReadable);
    }

    /**
     * @return all alliances sorted by war score, highest first
     */
    public @NotNull List<Alliance> ranked() {
        return cache.values().stream().sorted(Comparator.comparingDouble(Alliance::getWarScore).reversed()).collect(Collectors.toList());
    }
}

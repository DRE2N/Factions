package de.erethon.factions.war.structure;

import de.erethon.factions.Factions;
import de.erethon.factions.data.db.FDatabaseManager;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.RegionStructure;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.war.ObjectiveConfig;
import io.papermc.paper.math.Position;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * An objective that is fought over. {@link WarObjectives} ticks all of them once per second. The region file only holds where
 * they are; what happened to them goes to the database.
 */
public abstract class WarStructure extends RegionStructure {

    private boolean changed;

    protected WarStructure(@NotNull WarRegion region, @NotNull ConfigurationSection config) {
        super(region, config);
    }

    protected WarStructure(@NotNull WarRegion region, @NotNull ConfigurationSection config, @NotNull Position a, @NotNull Position b) {
        super(region, config, a, b);
    }

    /**
     * @param fighters everyone in the region who fights for an alliance
     * @param open     whether the region can be attacked right now
     */
    public abstract void tick(@NotNull List<FPlayer> fighters, boolean open);

    /** Removes everything temporary from the world. */
    public void hide() {
    }

    /** Puts the objective back in order for a new season. */
    public abstract void restore();

    protected abstract void loadState(@NotNull ConfigurationSection state);

    protected abstract void saveState(@NotNull ConfigurationSection state);

    /** Call this from the constructor, once the fields exist. */
    protected final void loadState() {
        String state = plugin.getDatabaseManager().loadStructureState(region, name).orElse("");
        loadState(FDatabaseManager.fromString(state));
    }

    protected final void markChanged() {
        changed = true;
    }

    public final void saveIfChanged() {
        if (!changed) {
            return;
        }
        changed = false;
        YamlConfiguration state = new YamlConfiguration();
        saveState(state);
        plugin.getDatabaseManager().saveStructureState(region, name, state.saveToString());
    }

    @Override
    public void deleteStructure() {
        hide();
        super.deleteStructure();
        plugin.getDatabaseManager().deleteStructureState(region, name);
    }

    protected final @NotNull ObjectiveConfig config() {
        return Factions.get().getObjectiveConfig();
    }

    protected final boolean isLoaded(@NotNull Position position) {
        return region.getWorld().isChunkLoaded(position.blockX() >> 4, position.blockZ() >> 4);
    }
}

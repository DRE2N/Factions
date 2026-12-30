package de.erethon.factions.building;

import de.erethon.factions.Factions;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import net.kyori.adventure.text.Component;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * @author Malfrador
 */
public class BuildingEffect {
    protected final BuildingEffectData data;
    protected final BuildSite site;
    protected Faction faction;

    public BuildingEffect(@NotNull BuildingEffectData data, BuildSite site) {
        this.data = data;
        this.site = site;
        this.faction = site.getRegion().getFaction();
    }

    public void tick() {
    }

    public boolean requiresTicking() {
        return false;
    }

    public void apply() {
    }

    public void remove() {
    }

    public void onBreakBlock(FPlayer player, Block block, Set<BuildSiteSection> sections, Cancellable event) {
    }

    public void onBreakBlockRegion(FPlayer player, Block block, Cancellable event) {
    }

    public void onPlaceBlock(FPlayer player, Block block, Set<BuildSiteSection> sections, Cancellable event) {
    }

    public void onPlaceBlockRegion(FPlayer player, Block block, Cancellable event) {
    }

    public void onEntityKill(FPlayer player, EntityDeathEvent event) {
    }

    public void onEnter(FPlayer player) {
    }

    public void onLeave(FPlayer player) {
    }

    public void onFactionJoin(FPlayer player) {
    }

    public void onFactionLeave(FPlayer player) {
    }

    public void onInteract(FPlayer player) {
    }

    public void onPrePayday() {
    }

    /** Asks for the money for this payday. {@link #onPayday} follows once the economy has answered. */
    public @Nullable CompletableFuture<?> payUpkeep() {
        return null;
    }

    public void onPayday() {
    }

    public void onChunkLoad() {
    }

    public void onChunkUnload() {
    }

    public @NotNull Set<BuildingContainerType> getRequiredContainers() {
        return Set.of();
    }

    public @NotNull List<Component> getStatusLines() {
        return List.of();
    }

    public @NotNull List<Component> getDetailLines() {
        return getStatusLines();
    }

    public @NotNull Component getDisplayName() {
        return data.getDisplayName();
    }

    public @NotNull BuildSite getSite() {
        return site;
    }

    public @NotNull Faction getFaction() {
        return faction;
    }

    protected void disableOtherEffects() {
        site.getEffects().forEach(effect -> {
            if (effect != this) {
                effect.remove();
            }
        });
    }

    protected void enableOtherEffects() {
        if (!Factions.get().isEnabled()) {
            return; // The server stops, and they start anew with the next one
        }
        site.getEffects().forEach(effect -> {
            if (effect != this) {
                effect.apply();
            }
        });
    }
}

package de.erethon.factions.building;

import de.erethon.hecate.hint.Hint;
import de.erethon.hecate.hint.Hints;
import de.erethon.factions.Factions;
import de.erethon.factions.building.effects.AddHousing;
import de.erethon.factions.economy.population.PopulationLevel;
import de.erethon.factions.economy.population.PopulationRequirementLines;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.ClaimableRegion;
import de.erethon.factions.region.Region;
import de.erethon.factions.util.FLogger;
import de.erethon.factions.util.FUtil;
import de.erethon.factions.util.IntRange;
import de.erethon.factions.util.Visuals;
import io.papermc.paper.math.Position;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.Cancellable;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.NumberConversions;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Predicate;
import java.util.logging.Level;

/**
 * @author Malfrador
 */
public class BuildSite extends YamlConfiguration {

    Factions plugin = Factions.get();
    BuildingManager buildingManager = plugin.getBuildingManager();

    private UUID uuid;

    private File file;
    private String databaseState;
    private Building building;
    private ClaimableRegion region;
    private Location corner;
    private Location otherCorner;
    private final Set<BuildSiteSection> sections = new HashSet<>();
    private final HashMap<String, Position> namedPositions = new HashMap<>();
    private long chunkKey;
    private Location interactive;
    private String problemMessage = null;
    private Map<Material, Integer> placedBlocks = new HashMap<>();
    private final Map<Material, Set<BuildSiteCoordinate>> blocksOfInterest = new HashMap<>();
    private BuildSiteState state = BuildSiteState.PLACED;
    private boolean finished;
    private boolean active;
    private boolean hasTicket = false;
    private boolean isBusy = false;
    /** Nothing may bring a removed site back, such as a count of its blocks that is still running. */
    private boolean removed = false;
    private boolean changedWhileBusy = false;
    /** How much of its resource inputs the site got this payday, from 0 to 1. */
    private double inputShare = 1;
    private boolean upgradeReady = false;
    private boolean upgradeInProgress = false;
    private String upgradeTargetBuilding;
    private int upgradeSatisfiedPaydays = 0;
    private final Set<BuildingEffect> buildingEffects = new HashSet<>();

    private final Set<ItemStack> inputItems = new HashSet<>();
    private final Set<ItemStack> outputItems = new HashSet<>();
    private final List<ItemStack> inputBuffer = new ArrayList<>();
    private final List<ItemStack> outputBuffer = new ArrayList<>();
    private int inputBufferSlots = 54;
    private int outputBufferSlots = 54;
    private boolean requiresInputChest = false;
    private boolean requiresOutputChest = false;
    private final Set<Position> chestPositions = new HashSet<>();
    private final HashMap<String, String> additionalData = new HashMap<>();

    private static final int PANEL_LINE_WIDTH = 1000;
    private UUID progressHoloUUID = null;
    private UUID panelTextUUID = null;
    private UUID hologramInteractionUUID = null;

    private int blockChangeCounter = 0;
    private TextDisplay progressHolo;
    private TextDisplay panelText;
    private Interaction hologramInteraction;
    private Location inputChestLocation;
    private Location outputChestLocation;

    private Map<FSetTag, Integer> placedBlocksByTag = new HashMap<>();
    private Map<Material, Integer> upgradePlacedBlocks = new HashMap<>();
    private Map<FSetTag, Integer> upgradePlacedBlocksByTag = new HashMap<>();

    public BuildSite(@NotNull Building building, @NotNull ClaimableRegion region, @NotNull Location loc1, @NotNull Location loc2, @NotNull Location center) {
        this.building = building;
        this.region = region;
        if (region.getOwner() == null) {
            FLogger.WARN.log("Region owner is null for " + region.getName());
            return;
        }
        finished = false;
        state = BuildSiteState.PLACED;
        corner = loc1;
        otherCorner = loc2;
        interactive = center.add(0, 1.5, 0);
        chunkKey = center.getChunk().getChunkKey();
        FLogger.BUILDING.log("Created new building site in " + this.region.getName() + ". Building type: " + building.getId());
        region.getBuildSites().add(this);
        region.getOwner().getFactionBuildings().add(this);
        uuid = UUID.randomUUID();
        updateHolo();
        BuildSiteCache cache = plugin.getBuildSiteCache();
        if (!cache.isInCache(uuid)) {
            cache.addBuildSite(this);
        }
        try {
            save();
        } catch (IOException e) {
            FLogger.WARN.log("Failed to save new build site " + uuid + ": " + e.getMessage());
        }
        if (region.getOwner() != null) {
            region.getOwner().saveData(); // Sites nobody has on record are removed with the next start
        }
    }

    public BuildSite(File file) {
        this.file = file;
    }

    public BuildSite(@NotNull UUID uuid, @NotNull String databaseState) {
        this.uuid = uuid;
        this.databaseState = databaseState;
    }

    public void updateHolo() {
        // Until the entities of the chunk are loaded, the displays would look missing and be spawned twice.
        if (removed || interactive == null || !isLoaded(interactive) || !interactive.getChunk().isEntitiesLoaded()) {
            return;
        }
        // Two displays: the tiles of the panel, and in front of them the text (see BuildSitePanel).
        Location location = getHologramLocation();
        TextDisplay panel = findDisplay(progressHoloUUID);
        if (panel == null) {
            panel = location.getWorld().spawn(location, TextDisplay.class);
            progressHoloUUID = panel.getUniqueId();
        }
        TextDisplay text = findDisplay(panelTextUUID);
        if (text == null) {
            text = location.getWorld().spawn(location, TextDisplay.class);
            panelTextUUID = text.getUniqueId();
        }
        for (TextDisplay display : new TextDisplay[]{panel, text}) {
            if (display.getLocation().distanceSquared(location) > 0.01) {
                display.teleport(location);
            }
        }
        progressHolo = panel;
        panelText = text;
        removeStrayPanels();
        BuildSitePanel.Rendered rendered = BuildSitePanel.render(getPanelContent());
        stylePanel(panel, 0);
        panel.text(rendered.panel());
        stylePanel(text, BuildSitePanel.TEXT_LIFT);
        text.text(rendered.text());
        ensureHologramInteraction(rendered);
    }

    private @NotNull Location getHologramLocation() {
        return interactive.clone().add(0, hologramLift(requiresInputChest || requiresOutputChest), 0);
    }

    /** The chests stand next to the panel. Above eye level, neither the panel nor its click area is in front of them. */
    static double hologramLift(boolean hasChests) {
        return hasChests ? 1.25 : 0;
    }

    /** Removes the hologram entities of this site, as far as their chunk is loaded. */
    public void removeHolograms() {
        for (UUID id : new UUID[]{progressHoloUUID, panelTextUUID, hologramInteractionUUID}) {
            Entity entity = id == null ? null : Bukkit.getEntity(id);
            if (entity != null) {
                entity.remove();
            }
        }
        if (interactive != null && isLoaded(interactive)) {
            removeStrayPanels();
        }
        progressHolo = null;
        panelText = null;
        hologramInteraction = null;
    }

    /** Panels nobody owns anymore would keep showing an old state of this site, such as the building before an upgrade. */
    private void removeStrayPanels() {
        for (Entity entity : interactive.getChunk().getEntities()) {
            if (entity instanceof TextDisplay display && display.getLineWidth() == PANEL_LINE_WIDTH
                    && !display.getUniqueId().equals(progressHoloUUID) && !display.getUniqueId().equals(panelTextUUID)
                    && isPanelPosition(interactive, display.getLocation())) {
                display.remove();
            }
        }
    }

    /** Panels are exactly above the interactive position, up to the lift of buildings with chests. */
    static boolean isPanelPosition(@NotNull Location interactive, @NotNull Location location) {
        double lift = location.getY() - interactive.getY();
        return Math.abs(location.getX() - interactive.getX()) < 0.01 && Math.abs(location.getZ() - interactive.getZ()) < 0.01
                && lift > -0.01 && lift < hologramLift(true) + 0.01;
    }

    private @Nullable TextDisplay findDisplay(@Nullable UUID id) {
        return id != null && Bukkit.getEntity(id) instanceof TextDisplay display && !display.isDead() ? display : null;
    }

    /** @param lift distance towards the viewer, in blocks */
    private void stylePanel(@NotNull TextDisplay display, float lift) {
        display.setBillboard(Display.Billboard.CENTER);
        display.setAlignment(TextDisplay.TextAlignment.LEFT);
        display.setDefaultBackground(false);
        display.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
        display.setShadowed(false);
        display.setSeeThrough(false);
        display.setLineWidth(PANEL_LINE_WIDTH);
        display.setBrightness(new Display.Brightness(15, 15));
        // A billboard display turns its own z axis towards the camera, so +z is in front.
        display.setTransformation(new Transformation(new Vector3f(0, 0, lift), new AxisAngle4f(),
                new Vector3f(BuildSitePanel.SCALE), new AxisAngle4f()));
    }

    /** What the hologram panel shows. */
    public @NotNull BuildSitePanel.Content getPanelContent() {
        List<BuildSitePanel.Row> rows = new ArrayList<>();
        Component detail = null;
        if (upgradeReady) {
            rows.add(new BuildSitePanel.Note(BuildSitePanel.Icon.CHECK, BuildSitePanel.SAGE, Component.translatable("factions.building.panel.upgrade_ready")));
        }
        if (upgradeInProgress) {
            int upgrade = getUpgradeProgressPercent();
            rows.add(new BuildSitePanel.Note(BuildSitePanel.Icon.BULLET, BuildSitePanel.COPPER, Component.translatable("factions.building.panel.upgrade")
                    .append(Component.space()).append(getUpgradeTargetName())
                    .append(Component.text("  " + upgrade + " %", BuildSitePanel.TEXT))));
            if (finished) {
                rows.add(new BuildSitePanel.Meter(upgrade / 100.0, BuildSitePanel.COPPER));
            }
        }
        if (!finished) {
            int progress = getProgressPercent();
            detail = Component.text(progress + " %");
            rows.addFirst(new BuildSitePanel.Meter(progress / 100.0, progress >= 100 ? BuildSitePanel.SAGE : BuildSitePanel.COPPER));
            for (BlockRequirement req : building.getBlockRequirements()) {
                if (req.isTagRequirement() || (req.isMaterialRequirement() && req.getMaterial() != null)) {
                    rows.add(requirementRow(req, false));
                }
            }
            addNotes(rows, getConfiguredEffectStatusLines());
        } else if (problemMessage != null && hasTicket) {
            rows.add(new BuildSitePanel.Note(BuildSitePanel.Icon.CROSS, BuildSitePanel.CORAL, Component.translatable("factions.building.panel.problem")));
            // Ticket messages are free text; keep them inside the widest panel.
            String message = problemMessage.length() > 44 ? problemMessage.substring(0, 43).stripTrailing() + "…" : problemMessage;
            rows.add(new BuildSitePanel.Note(BuildSitePanel.Icon.BULLET, BuildSitePanel.TEXT, Component.text(message)));
        } else {
            if (requiresInputChest) {
                rows.add(bufferRow("factions.building.panel.input", countItems(inputBuffer), inputBufferSlots * 64));
            }
            if (requiresOutputChest) {
                rows.add(bufferRow("factions.building.panel.output", countItems(outputBuffer), outputBufferSlots * 64));
            }
            if (upgradeInProgress) {
                for (BlockRequirement req : getUpgradeRequirements()) {
                    rows.add(requirementRow(req, true));
                }
            }
            List<Component> runtime = new ArrayList<>();
            for (BuildingEffect effect : buildingEffects) {
                runtime.addAll(effect.getStatusLines());
            }
            addNotes(rows, runtime.isEmpty() ? getConfiguredEffectStatusLines() : runtime);
        }
        return new BuildSitePanel.Content(
                Component.translatable("factions.building.buildings." + building.getId() + ".name", BuildSitePanel.label(building.getId())),
                Component.translatable("factions.building.panel.state." + state.name().toLowerCase(Locale.ROOT)),
                getPanelStateColor(), detail, rows, Component.translatable("factions.building.panel.hint"));
    }

    private @NotNull BuildSitePanel.Requirement requirementRow(@NotNull BlockRequirement req, boolean upgrade) {
        Component name = req.isMaterialRequirement() && req.getMaterial() != null
                ? Component.translatable(req.getMaterial().translationKey())
                : Component.translatable("factions.building.tag." + req.getDisplayName().toLowerCase(Locale.ROOT), BuildSitePanel.label(req.getDisplayName()));
        return new BuildSitePanel.Requirement(name, getPlacedAmount(req, upgrade), req.getAmount());
    }

    private @NotNull BuildSitePanel.Note bufferRow(@NotNull String key, int amount, int capacity) {
        return new BuildSitePanel.Note(BuildSitePanel.Icon.BULLET, BuildSitePanel.MUTED, Component.translatable(key)
                .append(Component.text("  " + amount, amount >= capacity ? BuildSitePanel.CORAL : BuildSitePanel.TEXT))
                .append(Component.text(" / " + capacity)));
    }

    private void addNotes(@NotNull List<BuildSitePanel.Row> rows, @NotNull List<Component> lines) {
        for (Component line : lines) {
            rows.add(new BuildSitePanel.Note(BuildSitePanel.Icon.BULLET, BuildSitePanel.MUTED, line));
        }
    }

    private @NotNull TextColor getPanelStateColor() {
        return switch (state) {
            case ACTIVE -> BuildSitePanel.SAGE;
            case READY_FOR_REVIEW -> BuildSitePanel.SEA;
            case DENIED, DAMAGED -> BuildSitePanel.CORAL;
            case PLACED -> BuildSitePanel.COPPER;
        };
    }

    private void ensureHologramInteraction(@NotNull BuildSitePanel.Rendered panel) {
        Location location = progressHolo.getLocation();
        Entity entity = hologramInteractionUUID == null ? null : Bukkit.getEntity(hologramInteractionUUID);
        if (entity instanceof Interaction interaction && !interaction.isDead()) {
            hologramInteraction = interaction;
            if (interaction.getLocation().distanceSquared(location) > 0.05) {
                interaction.teleport(location);
            }
        } else {
            hologramInteraction = location.getWorld().spawn(location, Interaction.class);
            hologramInteractionUUID = hologramInteraction.getUniqueId();
        }
        // Covers the painted panel, which a text display draws upwards from its position.
        float pixel = 0.025f * BuildSitePanel.SCALE;
        hologramInteraction.setInteractionWidth(Math.max(1f, panel.width() * pixel));
        hologramInteraction.setInteractionHeight(Math.max(1f, panel.height() * pixel));
        hologramInteraction.setResponsive(true);
        hologramInteraction.setPersistent(true);
    }

    public boolean isHologramInteraction(@NotNull Entity entity) {
        return hologramInteractionUUID != null && entity.getUniqueId().equals(hologramInteractionUUID);
    }

    public boolean isHologramInteractionId(@NotNull UUID entityId) {
        return hologramInteractionUUID != null && entityId.equals(hologramInteractionUUID);
    }

    public void handleHologramRightClick(@NotNull Player player) {
        de.erethon.factions.economy.gui.FactionEconomyUi.get().buildings().showSite(player, this);
    }

    public void handleHologramLeftClick(@NotNull Player player) {
        showOutline(player, 10);
    }

    public @NotNull List<Component> getConfiguredEffectStatusLines() {
        List<Component> lines = new ArrayList<>();
        for (BuildingEffectData effectData : getConfiguredEffects()) {
            if (!effectData.getId().equals("BlockDependentResourceProduction")) {
                continue;
            }
            lines.add(Component.translatable("factions.building.hologram.efficiency",
                    Component.text(getBlockDependentEfficiency(effectData))));
        }
        return lines;
    }

    public @NotNull List<Component> getConfiguredEffectDetailLines() {
        List<Component> lines = new ArrayList<>();
        for (BuildingEffectData effectData : getConfiguredEffects()) {
            if (!effectData.getId().equals("BlockDependentResourceProduction")) {
                continue;
            }
            lines.add(Component.text("- ", NamedTextColor.GRAY).append(effectData.getDisplayName()));
            lines.add(Component.text("  ").append(Component.translatable("factions.building.effect.block_efficiency",
                    Component.text(getBlockDependentEfficiency(effectData)))));
        }
        return lines;
    }

    private int getBlockDependentEfficiency(@NotNull BuildingEffectData effectData) {
        int maximumCountedBlocks = effectData.getInt("maximumCountedBlocks", 200);
        if (maximumCountedBlocks <= 0) {
            return 100;
        }
        ConfigurationSection section = effectData.getConfigurationSection("blockModifiers");
        if (section == null) {
            return 0;
        }
        int blockCount = 0;
        for (String key : section.getKeys(false)) {
            Material material = Material.matchMaterial(key);
            if (material == null) {
                continue;
            }
            blockCount += getBlockCount(material);
            if (blockCount >= maximumCountedBlocks) {
                return 100;
            }
        }
        return Math.min(100, (int) Math.round((blockCount * 100.0) / maximumCountedBlocks));
    }

    public void showOutline(@NotNull Player player, int seconds) {
        new BukkitRunnable() {
            private int ticks = 0;
            private final int maxTicks = Math.max(1, seconds) * 20;

            @Override
            public void run() {
                if (!player.isOnline() || ticks >= maxTicks) {
                    cancel();
                    return;
                }
                spawnOutlineParticles(player);
                ticks += 5;
            }
        }.runTaskTimer(plugin, 0L, 5L);
    }

    private void spawnOutlineParticles(@NotNull Player player) {
        World world = corner.getWorld();
        double minX = Math.min(corner.getX(), otherCorner.getX());
        double minY = Math.min(corner.getY(), otherCorner.getY());
        double minZ = Math.min(corner.getZ(), otherCorner.getZ());
        double maxX = Math.max(corner.getX(), otherCorner.getX());
        double maxY = Math.max(corner.getY(), otherCorner.getY());
        double maxZ = Math.max(corner.getZ(), otherCorner.getZ());
        if (!Visuals.wantsParticles(player)) {
            if (player.getWorld() == world) {
                Visuals.box(player, "site:" + uuid, new Vector(minX, minY, minZ), new Vector(maxX, maxY, maxZ), Material.LIGHT_BLUE_CONCRETE, 0.1f, 15);
            }
            return;
        }
        Particle.DustOptions dust = new Particle.DustOptions(Color.AQUA, 1.2f);
        for (double x = minX; x <= maxX; x += 1) {
            for (double y = minY; y <= maxY; y += 1) {
                for (double z = minZ; z <= maxZ; z += 1) {
                    int edges = 0;
                    if (x == minX || x == maxX) {
                        edges++;
                    }
                    if (y == minY || y == maxY) {
                        edges++;
                    }
                    if (z == minZ || z == maxZ) {
                        edges++;
                    }
                    if (edges >= 2) {
                        player.spawnParticle(Particle.DUST, new Location(world, x, y, z), 1, dust);
                    }
                }
            }
        }
    }


    public void finishBuilding() {
        if (removed) {
            return;
        }
        this.buildingEffects.clear();
        FLogger.BUILDING.detail("Finishing building " + building.getId() + " for faction " + (getFaction() != null ? getFaction().getName() : "N/A") + " in region " + region.getName() + ". Instantiating effects.");

        if (getFaction() == null) {
            FLogger.WARN.log("Cannot finish building " + building.getId() + ": Faction owner is null for region " + region.getName());
            this.problemMessage = "Cannot activate: No owning faction. Disbanded?";
            this.hasTicket = true;
            this.state = BuildSiteState.DENIED;
            updateHolo();
            return;
        }

        if (building != null && building.getEffects() != null) {
            for (BuildingEffectData effectData : getConfiguredEffects()) {
                BuildingEffect newEffectInstance = effectData.newEffect(this);
                if (newEffectInstance != null) {
                    this.buildingEffects.add(newEffectInstance);
                    for (BuildingContainerType type : newEffectInstance.getRequiredContainers()) {
                        requireContainer(type);
                    }
                    FLogger.BUILDING.detail("Instantiated and added effect " + newEffectInstance.getClass().getSimpleName() + " for finished building " + building.getId());
                } else {
                    FLogger.WARN.log("Failed to instantiate effect from data: " + effectData.getId() + " for finished building " + building.getId());
                }
            }
        }  else {
            FLogger.WARN.log("Building or building effects list is null while finishing build site " + uuid + ". No effects instantiated.");
        }

        finished = true;
        state = BuildSiteState.ACTIVE;
        problemMessage = null;
        hasTicket = false;

        setActive(true); // Activate the newly added effects

        getRegion().getOwner().sendTranslatable("factions.building.status.accepted", Component.text(getBuilding().getId()), Component.text(getRegion().getName()));
        updateHolo();
    }

    public void removeEffects() {
        Faction owner = getRegion().getOwner();
        if (owner == null) {
            return;
        }
        Set<BuildingEffect> toRemove = new HashSet<>();
        for (BuildingEffect effect : owner.getBuildingEffects()) {
            if (effect.getSite() == this) {
                effect.remove();
                toRemove.add(effect);
            }
        }
        owner.getBuildingEffects().removeAll(toRemove);
        owner.getTickingBuildingEffects().removeAll(toRemove);
    }

    /**
     * Ends the site for good: its effects, tickets, holograms and its state in the database. The blocks stay.
     *
     * @param owner gets what is left in the buffers, null if there is nobody anymore
     */
    public void remove(@Nullable Faction owner) {
        if (removed) {
            return;
        }
        removed = true;
        Set<AddHousing> homes = new HashSet<>();
        for (BuildingEffect effect : buildingEffects) {
            if (effect instanceof AddHousing housing && (finished || state == BuildSiteState.DAMAGED)) {
                homes.add(housing);
            }
        }
        dropEffects();
        buildingManager.getBuildingTickets().remove(this);
        region.getBuildSites().remove(this);
        if (owner != null) {
            owner.getFactionBuildings().remove(this);
            if (plugin.getFactionCache().getById(owner.getId()) == owner) {
                homes.forEach(housing -> owner.getEconomy().homesLost(housing.getLevel(), housing.getAmount()));
                storeBuffers(owner);
                owner.saveData();
            }
        }
        inputBuffer.clear();
        outputBuffer.clear();
        plugin.getBuildSiteCache().remove(this);
        plugin.getDatabaseManager().deleteBuildSite(uuid);
        FLogger.BUILDING.log("Removed building site " + uuid + " (" + building.getId() + ") in region " + region.getId()
                + (owner == null ? "" : " of faction " + owner.getId()));
    }

    /** Puts everything the town takes as a delivery into its storage, as far as there is room. */
    private void storeBuffers(Faction owner) {
        List<ItemStack> items = new ArrayList<>(inputBuffer);
        items.addAll(outputBuffer);
        plugin.getEconomyRules().deliveries().forEach((resource, delivery) -> {
            int amount = items.stream().filter(delivery::accepts).mapToInt(ItemStack::getAmount).sum();
            if (amount >= delivery.itemsPerUnit()) {
                owner.getStorage().addResource(resource, amount / delivery.itemsPerUnit());
            }
        });
    }

    public void blockPlaced(Player player, Cancellable event) { // Only schedule a new update after x number of blocks have been changed.
        blockChangeCounter++;
        if (blockChangeCounter >= 5) {
            blockChangeCounter = 0;
            scheduleProgressUpdate();
        }
        if (!active) {
            return;
        }
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        for (BuildingEffect effect : buildingEffects) {
            effect.onPlaceBlock(fPlayer, player.getLocation().getBlock(), getSectionsForLocation(player.getLocation()), event);
        }
    }

    public void blockBroken(Player player, Cancellable event) {
        blockChangeCounter++;
        if (blockChangeCounter >= 5) {
            blockChangeCounter = 0;
            scheduleProgressUpdate();
        }
        if (!active) {
            return;
        }
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        for (BuildingEffect effect : buildingEffects) {
            effect.onBreakBlock(fPlayer, player.getLocation().getBlock(), getSectionsForLocation(player.getLocation()), event);
        }
    }

    /** Counts the blocks of the site again. Changes that come in while that happens are counted right after it. */
    public void scheduleProgressUpdate() {
        if (removed) {
            return;
        }
        if (isBusy) {
            changedWhileBusy = true;
            return;
        }
        isBusy = true;
        // Not at once, as most changes come together.
        Bukkit.getScheduler().runTaskLater(plugin, this::checkProgress, 10);
    }

    public boolean isDestroyed() {
        boolean damaged = false;
        for (BlockRequirement req : building.getBlockRequirements()) {
            if (req.isTagRequirement()) {
                if (placedBlocksByTag.getOrDefault(req.getTag(), 0) < req.getAmount()) {
                    damaged = true;
                }
            }
            if (req.isMaterialRequirement()) {
                if (placedBlocks.getOrDefault(req.getMaterial(), 0) < req.getAmount()) {
                    damaged = true;
                }
            }
        }

        return damaged;
    }

    /**
     * Counts the blocks of the site. The chunks are copied on the main thread as soon as they are loaded, the counting happens on another one,
     * as a large site has several hundred thousand blocks.
     */
    public void checkProgress() {
        if (removed) {
            return;
        }
        isBusy = true;
        changedWhileBusy = false;
        World world = corner.getWorld();
        BlockScan.Box box = getBox(world);
        List<CompletableFuture<ChunkSnapshot>> chunks = new ArrayList<>();
        for (int x = box.minX() >> 4; x <= box.maxX() >> 4; x++) {
            for (int z = box.minZ() >> 4; z <= box.maxZ() >> 4; z++) {
                chunks.add(world.getChunkAtAsync(x, z).thenApply(chunk -> chunk.getChunkSnapshot(false, false, false)));
            }
        }
        BlockScan<Material> scan = new BlockScan<>(box, Set.copyOf(building.getBlocksOfInterest()));
        Executor background = task -> Bukkit.getScheduler().runTaskAsynchronously(plugin, task);
        Executor mainThread = task -> Bukkit.getScheduler().runTask(plugin, task);
        CompletableFuture.allOf(chunks.toArray(CompletableFuture[]::new)).thenRunAsync(() -> {
            for (CompletableFuture<ChunkSnapshot> chunk : chunks) {
                ChunkSnapshot blocks = chunk.join();
                scan.add(blocks.getX(), blocks.getZ(), blocks::getBlockType);
            }
        }, background).whenCompleteAsync((done, error) -> {
            isBusy = false;
            if (removed) {
                return;
            }
            try {
                if (error != null) {
                    throw new IllegalStateException("The blocks could not be counted", error);
                }
                takeOver(scan);
                updateProgress();
            } catch (RuntimeException e) { // Nobody else would hear about it
                plugin.getLogger().log(Level.SEVERE, "Could not update building site " + uuid, e);
            } finally {
                if (changedWhileBusy) {
                    scheduleProgressUpdate();
                }
            }
        }, mainThread);
    }

    private BlockScan.Box getBox(World world) {
        int minX = NumberConversions.floor(Math.min(corner.getX(), otherCorner.getX())), minZ = NumberConversions.floor(Math.min(corner.getZ(), otherCorner.getZ()));
        int maxX = NumberConversions.floor(Math.max(corner.getX(), otherCorner.getX())), maxZ = NumberConversions.floor(Math.max(corner.getZ(), otherCorner.getZ()));
        int minY = NumberConversions.floor(Math.min(corner.getY(), otherCorner.getY())), maxY = NumberConversions.floor(Math.max(corner.getY(), otherCorner.getY()));
        return new BlockScan.Box(minX, Math.max(minY, world.getMinHeight()), minZ, maxX, Math.min(maxY, world.getMaxHeight() - 1), maxZ);
    }

    private void takeOver(BlockScan<Material> scan) {
        placedBlocks = new HashMap<>();
        placedBlocksByTag = new HashMap<>();
        upgradePlacedBlocks = new HashMap<>();
        upgradePlacedBlocksByTag = new HashMap<>();
        scan.getCounts().forEach((type, amount) -> {
            count(building.getBlockRequirements(), type, amount, placedBlocks, placedBlocksByTag);
            count(getUpgradeRequirements(), type, amount, upgradePlacedBlocks, upgradePlacedBlocksByTag);
        });
        blocksOfInterest.clear();
        blocksOfInterest.putAll(scan.getFound());
    }

    private static void count(Collection<BlockRequirement> requirements, Material type, int amount, Map<Material, Integer> byType, Map<FSetTag, Integer> byTag) {
        for (BlockRequirement req : requirements) {
            if (!req.matches(type)) {
                continue;
            }
            if (req.isTagRequirement()) {
                byTag.merge(req.getTag(), amount, Integer::sum);
            } else if (req.isMaterialRequirement()) {
                byType.merge(type, amount, Integer::sum);
            }
        }
    }

    /** Finishes, damages or upgrades the building, depending on the blocks counted last. */
    private void updateProgress() {
        boolean fini = true;
        updateHolo();
        for (BlockRequirement req : building.getBlockRequirements()) {
            if (req.isTagRequirement()) {
                if (placedBlocksByTag.getOrDefault(req.getTag(), 0) < req.getAmount()) {
                    fini = false;
                }
            }
            if (req.isMaterialRequirement()) {
                if (placedBlocks.getOrDefault(req.getMaterial(), 0) < req.getAmount()) {
                    fini = false;
                }
            }
        }

        if (finished && !fini) {
            finished = false;
            active = false;
            state = BuildSiteState.DAMAGED;
            upgradeReady = false;
            upgradeInProgress = false;
            tellOwner("factions.building.status.destroyed", Component.text(getBuilding().getId()), Component.text(getRegion().getName()));
            removeEffects();
            return;
        }
        if (finished && upgradeInProgress && isUpgradeComplete()) {
            completeUpgrade();
            return;
        }
        if (fini && !isFinished() && !hasTicket) {
            buildingManager.getBuildingTickets().add(getSite());
            hasTicket = true;
            state = BuildSiteState.READY_FOR_REVIEW;
            tellOwner("factions.building.status.completed.info", Component.text(getBuilding().getId()), Component.text(getRegion().getName()));
            tellOwner("factions.building.status.completed.ticketHint");
            FLogger.BUILDING.log("A new BuildSite ticket for " + getBuilding().getId() + " in " + getRegion().getName() + " was created.");
            for (Player player : interactive.getNearbyPlayers(16)) {
                Hints.show(player, Hint.BUILDING_FINISHED);
            }
        }
    }

    /** Nobody owns the region anymore once the faction is disbanded. */
    private void tellOwner(String key, Component... args) {
        Faction owner = getRegion().getOwner();
        if (owner != null) {
            owner.sendTranslatable(key, args);
        }
    }

    public @NotNull Component getProgressComponentForTag(@NotNull FSetTag tag, int requiredAmount) {
        int placed = placedBlocksByTag.getOrDefault(tag, 0);
        if (placed >= requiredAmount) {
            return Component.text(placed, NamedTextColor.GREEN)
                    .append(Component.text("/" + requiredAmount, NamedTextColor.DARK_GRAY)
                    .append(Component.text(" ✔", NamedTextColor.GREEN)));
        }
        return Component.text(placed, NamedTextColor.RED)
                .append(Component.text("/" + requiredAmount, NamedTextColor.DARK_GRAY)
                .append(Component.text(" ✘", NamedTextColor.RED)));
    }

    public @NotNull Component getRequirementProgressLine(@NotNull BlockRequirement req, boolean upgrade) {
        int placed = getPlacedAmount(req, upgrade);
        return Component.text(req.getDisplayName(), NamedTextColor.GOLD)
                .append(Component.text(": ", NamedTextColor.DARK_GRAY))
                .append(Component.text(placed, placed >= req.getAmount() ? NamedTextColor.GREEN : NamedTextColor.RED))
                .append(Component.text("/" + req.getAmount(), NamedTextColor.DARK_GRAY))
                .append(placed >= req.getAmount() ? Component.text(" ✔", NamedTextColor.GREEN) : Component.text(" ✘", NamedTextColor.RED));
    }

    public int getPlacedAmount(@NotNull BlockRequirement req, boolean upgrade) {
        if (req.isTagRequirement()) {
            return (upgrade ? upgradePlacedBlocksByTag : placedBlocksByTag).getOrDefault(req.getTag(), 0);
        }
        if (req.isMaterialRequirement()) {
            return (upgrade ? upgradePlacedBlocks : placedBlocks).getOrDefault(req.getMaterial(), 0);
        }
        return 0;
    }

    public boolean isInBuildSite(@NotNull Location location) {
        double xp = location.getX();
        double yp = location.getY();
        double zp = location.getZ();

        double x1 = corner.getX();
        double y1 = corner.getY();
        double z1 = corner.getZ();
        double x2 = otherCorner.getX();
        double y2 = otherCorner.getY();
        double z2 = otherCorner.getZ();
        return new IntRange(x1, x2).containsDouble(xp) && new IntRange(y1, y2).containsDouble(yp) && new IntRange(z1, z2).containsDouble(zp);
    }

    /**
     * @param location The location to check for sections.
     * @return A set of sections that contain the given location. Can be empty.
     */
    public Set<BuildSiteSection> getSectionsForLocation(Location location) {
        Set<BuildSiteSection> result = new HashSet<>();
        for (BuildSiteSection section : sections) {
            if (section.contains(location)) {
                result.add(section);
            }
        }
        return result;
    }

    public boolean isInBuildSite(@NotNull Player player) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        Region rg = fPlayer.getCurrentRegion();
        if (rg == null) {
            return false;
        }
        Location location = player.getLocation();
        return isInBuildSite(location);
    }

    public Set<BuildSiteCoordinate> getCoordinatesFor(Material material) {
        return blocksOfInterest.getOrDefault(material, new HashSet<>());
    }

    public Set<String> getMissingSections() {
        Set<String> result = new HashSet<>();
        for (String section : building.getRequiredSections()) {
            if (sections.stream().noneMatch(buildSiteSection -> buildSiteSection.name().equalsIgnoreCase(section))) {
                result.add(section);
            }
        }
        return result;
    }

    public boolean addItemToStorage(@NotNull ItemStack item) {
        return addOutputItem(item);
    }

    public boolean addOutputItem(@NotNull ItemStack item) {
        pushOutputBufferToChest();
        boolean added = addItemToBuffer(outputBuffer, item, outputBufferSlots);
        if (added) {
            pushOutputBufferToChest();
            updateHolo();
        }
        return added;
    }

    public boolean addInputItem(@NotNull ItemStack item) {
        boolean added = addItemToBuffer(inputBuffer, item, inputBufferSlots);
        if (added) {
            updateHolo();
        }
        return added;
    }

    public @Nullable ItemStack takeFirstInputMatching(@NotNull Predicate<ItemStack> matcher, int amount) {
        if (amount <= 0) {
            return null;
        }
        for (int i = 0; i < inputBuffer.size(); i++) {
            ItemStack stack = inputBuffer.get(i);
            if (!matcher.test(stack) || stack.getAmount() < amount) {
                continue;
            }
            ItemStack result = stack.clone();
            result.setAmount(amount);
            stack.setAmount(stack.getAmount() - amount);
            if (stack.getAmount() <= 0) {
                inputBuffer.remove(i);
            }
            updateHolo();
            return result;
        }
        return null;
    }

    public @Nullable ItemStack findFirstInputMatching(@NotNull Predicate<ItemStack> matcher) {
        for (ItemStack stack : inputBuffer) {
            if (matcher.test(stack)) {
                return stack;
            }
        }
        return null;
    }

    public boolean isOutputBufferFull() {
        return outputBuffer.size() >= outputBufferSlots && outputBuffer.stream().allMatch(stack -> stack.getAmount() >= stack.getMaxStackSize());
    }

    public boolean isInputBufferFull() {
        return inputBuffer.size() >= inputBufferSlots && inputBuffer.stream().allMatch(stack -> stack.getAmount() >= stack.getMaxStackSize());
    }

    public void requireContainer(@NotNull BuildingContainerType type) {
        if (type == BuildingContainerType.INPUT) {
            requiresInputChest = true;
        } else if (type == BuildingContainerType.OUTPUT) {
            requiresOutputChest = true;
        }
    }

    public boolean isContainerBlock(@NotNull Block block) {
        Location location = block.getLocation();
        return isSameBlock(location, inputChestLocation) || isSameBlock(location, outputChestLocation)
                || isNamedContainerLocation(location);
    }

    public void syncLoadedContainers() {
        syncInputChestToBuffer();
        pushOutputBufferToChest();
    }

    private boolean addItemToBuffer(@NotNull List<ItemStack> buffer, @NotNull ItemStack source, int maxSlots) {
        if (source.getType() == Material.AIR || source.getAmount() <= 0) {
            return false;
        }
        // The caller retains the source on failure, so insertion must be all-or-nothing.
        long capacity = (long) Math.max(0, maxSlots - buffer.size()) * source.getMaxStackSize();
        for (ItemStack stack : buffer) {
            if (stack.isSimilar(source)) {
                capacity += Math.max(0, stack.getMaxStackSize() - stack.getAmount());
            }
        }
        if (capacity < source.getAmount()) {
            return false;
        }
        ItemStack remaining = source.clone();
        for (ItemStack stack : buffer) {
            if (!stack.isSimilar(remaining) || stack.getAmount() >= stack.getMaxStackSize()) {
                continue;
            }
            int moved = Math.min(remaining.getAmount(), stack.getMaxStackSize() - stack.getAmount());
            stack.setAmount(stack.getAmount() + moved);
            remaining.setAmount(remaining.getAmount() - moved);
            if (remaining.getAmount() <= 0) {
                return true;
            }
        }
        while (remaining.getAmount() > 0 && buffer.size() < maxSlots) {
            ItemStack next = remaining.clone();
            int moved = Math.min(remaining.getAmount(), remaining.getMaxStackSize());
            next.setAmount(moved);
            buffer.add(next);
            remaining.setAmount(remaining.getAmount() - moved);
        }
        return remaining.getAmount() <= 0;
    }

    private int countItems(@NotNull List<ItemStack> buffer) {
        int count = 0;
        for (ItemStack stack : buffer) {
            count += stack.getAmount();
        }
        return count;
    }

    private boolean isSameBlock(@Nullable Location first, @Nullable Location second) {
        if (first == null || second == null || first.getWorld() == null || second.getWorld() == null) {
            return false;
        }
        return first.getWorld().equals(second.getWorld())
                && first.getBlockX() == second.getBlockX()
                && first.getBlockY() == second.getBlockY()
                && first.getBlockZ() == second.getBlockZ();
    }

    private boolean isNamedContainerLocation(@NotNull Location location) {
        for (BuildingContainerType type : BuildingContainerType.values()) {
            Position position = namedPositions.get(type.positionKey());
            if (position != null && isSameBlock(location, position.toLocation(getWorld()))) {
                return true;
            }
        }
        return false;
    }

    private boolean isLoaded(@Nullable Location location) {
        if (location == null || location.getWorld() == null) {
            return false;
        }
        return location.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4);
    }

    private @Nullable Chest getLoadedChest(@Nullable Location location) {
        if (!isLoaded(location)) {
            return null;
        }
        Material type = location.getBlock().getType();
        if (type != Material.CHEST && type != Material.TRAPPED_CHEST) {
            return null;
        }
        BlockState state = location.getBlock().getState();
        return state instanceof Chest chest ? chest : null;
    }

    private void ensureLoadedContainer(@Nullable Location location, @NotNull Material material, @NotNull Component name) {
        if (!isLoaded(location)) {
            return;
        }
        Material current = location.getBlock().getType();
        if (current != Material.CHEST && current != Material.TRAPPED_CHEST) {
            location.getBlock().setType(material);
        }
        Chest chest = getLoadedChest(location);
        if (chest != null) {
            chest.customName(name);
            chest.update();
        }
    }

    private void syncInputChestToBuffer() {
        Chest inputChest = getLoadedChest(inputChestLocation);
        if (inputChest == null) {
            return;
        }
        Inventory inv = inputChest.getInventory();
        boolean changed = false;
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (item == null || item.getType() == Material.AIR) {
                continue;
            }
            if (!addItemToBuffer(inputBuffer, item, inputBufferSlots)) {
                continue;
            }
            inv.setItem(i, null);
            changed = true;
        }
        if (changed) {
            updateHolo();
        }
    }

    private void pushOutputBufferToChest() {
        Chest outputChest = getLoadedChest(outputChestLocation);
        if (outputChest == null || outputBuffer.isEmpty()) {
            return;
        }
        Inventory inv = outputChest.getInventory();
        boolean changed = false;
        for (int i = 0; i < outputBuffer.size(); i++) {
            ItemStack stack = outputBuffer.get(i);
            Map<Integer, ItemStack> leftover = inv.addItem(stack.clone());
            if (leftover.isEmpty()) {
                outputBuffer.remove(i--);
                changed = true;
                continue;
            }
            ItemStack remaining = leftover.values().iterator().next();
            if (remaining.getAmount() != stack.getAmount()) {
                stack.setAmount(remaining.getAmount());
                changed = true;
            }
            // A later item may still fit an existing stack in the chest.
        }
        if (changed) {
            updateHolo();
        }
    }

    public int getProgressPercent() {
        int required = 0;
        int placed = 0;
        for (BlockRequirement req : building.getBlockRequirements()) {
            required += req.getAmount();
            if (req.isTagRequirement()) {
                placed += Math.min(req.getAmount(), placedBlocksByTag.getOrDefault(req.getTag(), 0));
            } else if (req.isMaterialRequirement()) {
                placed += Math.min(req.getAmount(), placedBlocks.getOrDefault(req.getMaterial(), 0));
            }
        }
        return required == 0 ? 100 : Math.min(100, (int) Math.round((placed * 100.0) / required));
    }

    public int getUpgradeProgressPercent() {
        int required = 0;
        int placed = 0;
        for (BlockRequirement req : getUpgradeRequirements()) {
            required += req.getAmount();
            placed += Math.min(req.getAmount(), getPlacedAmount(req, true));
        }
        return required == 0 ? 100 : Math.min(100, (int) Math.round((placed * 100.0) / required));
    }

    public boolean isUpgradeComplete() {
        for (BlockRequirement req : getUpgradeRequirements()) {
            if (getPlacedAmount(req, true) < req.getAmount()) {
                return false;
            }
        }
        return getUpgradeConfig() != null;
    }

    public @NotNull List<BlockRequirement> getUpgradeRequirements() {
        BuildingUpgradeConfig config = getUpgradeConfig();
        return config == null ? List.of() : config.requiredBlocks();
    }

    public @Nullable BuildingUpgradeConfig getUpgradeConfig() {
        return building.getUpgradeConfig();
    }

    public @Nullable AddHousing getHousingEffect() {
        for (BuildingEffect effect : buildingEffects) {
            if (effect instanceof AddHousing housing) {
                return housing;
            }
        }
        for (BuildingEffectData data : getConfiguredEffects()) {
            if (data.getId().equals("AddHousing")) {
                try {
                    return new AddHousing(data, this);
                } catch (Exception ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    public @Nullable AddHousing getConfiguredHousingEffect(@NotNull Building source) {
        for (BuildingEffectData data : source.getUserConfig().effects(this, source.getEffects())) {
            if (data.getId().equals("AddHousing")) {
                try {
                    return new AddHousing(data, this);
                } catch (Exception ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    public @NotNull Component getUpgradeTargetName() {
        String targetId = upgradeTargetBuilding;
        BuildingUpgradeConfig config = getUpgradeConfig();
        if ((targetId == null || targetId.isBlank()) && config != null) {
            targetId = config.targetBuildingId();
        }
        if (targetId == null || targetId.isBlank()) {
            return Component.text("-");
        }
        return Component.translatable("factions.building.buildings." + targetId + ".name", BuildSitePanel.label(targetId));
    }

    public boolean canBeginUpgrade() {
        return active && finished && upgradeReady && !upgradeInProgress && getUpgradeConfig() != null;
    }

    public @NotNull List<Component> getUpgradeReadinessBlockerLines() {
        List<Component> blockers = new ArrayList<>();
        Faction owner = getFaction();
        BuildingUpgradeConfig config = getUpgradeConfig();
        if (owner == null || config == null) {
            return blockers;
        }
        Building target = buildingManager.getById(config.targetBuildingId());
        AddHousing targetHousing = target == null ? null : getConfiguredHousingEffect(target);
        if (target == null || targetHousing == null) {
            blockers.add(Component.translatable("factions.building.dialog.site.upgrade_blocker_target",
                    "factions.building.dialog.site.upgrade_blocker_target"));
            return blockers;
        }
        AddHousing sourceHousing = getHousingEffect();
        if (sourceHousing != null) {
            blockers.addAll(PopulationRequirementLines.missingTargetLevelRequirements(owner, sourceHousing.getLevel()));
        }
        return blockers;
    }

    public boolean beginUpgrade(@NotNull Player player) {
        if (!canBeginUpgrade()) {
            return false;
        }
        BuildingUpgradeConfig config = getUpgradeConfig();
        upgradeReady = false;
        upgradeInProgress = true;
        upgradeTargetBuilding = config.targetBuildingId();
        upgradePlacedBlocks.clear();
        upgradePlacedBlocksByTag.clear();
        scheduleProgressUpdate();
        updateHolo();
        player.sendMessage(Component.translatable("factions.building.upgrade.started", getUpgradeTargetName()));
        saveQuietly();
        return true;
    }

    public void markUpgradeSatisfiedPayday() {
        if (upgradeReady || upgradeInProgress || getUpgradeConfig() == null) {
            return;
        }
        upgradeSatisfiedPaydays++;
        updateHolo();
        saveQuietly();
    }

    public void resetUpgradeSatisfiedPaydays() {
        if (upgradeSatisfiedPaydays == 0 || upgradeReady || upgradeInProgress) {
            return;
        }
        upgradeSatisfiedPaydays = 0;
        updateHolo();
        saveQuietly();
    }

    public void markUpgradeReady() {
        if (upgradeInProgress || getUpgradeConfig() == null) {
            return;
        }
        upgradeReady = true;
        upgradeTargetBuilding = getUpgradeConfig().targetBuildingId();
        updateHolo();
        saveQuietly();
    }

    private void completeUpgrade() {
        BuildingUpgradeConfig upgradeConfig = getUpgradeConfig();
        if (upgradeConfig == null) {
            return;
        }
        Building oldBuilding = building;
        Building target = buildingManager.getById(upgradeConfig.targetBuildingId());
        if (target == null) {
            FLogger.ERROR.log("Cannot complete housing upgrade for " + uuid + ": target building " + upgradeConfig.targetBuildingId() + " not found.");
            return;
        }
        AddHousing oldHousing = getConfiguredHousingEffect(oldBuilding);
        AddHousing targetHousing = getConfiguredHousingEffect(target);
        removeEffects();
        buildingEffects.clear();
        building = target;
        upgradeReady = false;
        upgradeInProgress = false;
        upgradeTargetBuilding = null;
        upgradeSatisfiedPaydays = 0;
        upgradePlacedBlocks.clear();
        upgradePlacedBlocksByTag.clear();
        instantiateEffects();
        setActive(true);
        transferHousingPopulation(oldHousing, targetHousing);
        Faction owner = getFaction();
        if (owner != null) {
            owner.sendTranslatable("factions.building.upgrade.completed",
                    Component.translatable("factions.building.buildings." + oldBuilding.getId() + ".name"),
                    Component.translatable("factions.building.buildings." + target.getId() + ".name"));
            owner.saveData();
        }
        updateHolo();
        saveQuietly();
    }

    private void transferHousingPopulation(@Nullable AddHousing oldHousing, @Nullable AddHousing targetHousing) {
        Faction owner = getFaction();
        if (owner == null || oldHousing == null || targetHousing == null) {
            return;
        }
        PopulationLevel sourceLevel = oldHousing.getLevel();
        PopulationLevel targetLevel = targetHousing.getLevel();
        int amount = Math.min(Math.min(oldHousing.getAmount(), targetHousing.getAmount()), owner.getPopulation(sourceLevel));
        if (amount <= 0 || sourceLevel == targetLevel) {
            return;
        }
        owner.getPopulation().put(sourceLevel, Math.max(0, owner.getPopulation(sourceLevel) - amount));
        owner.addPopulation(targetLevel, amount);
    }

    public List<BuildingEffectData> getConfiguredEffects() {
        return building.getUserConfig().effects(this, building.getEffects());
    }

    public boolean canConfigure(Player player) {
        Faction owner = getFaction();
        return owner != null && owner.isPrivileged(player) && finished && active
                && !isDestroyed() && !upgradeInProgress && region.getBuildSites().contains(this);
    }

    public boolean configure(Player player, String settingId, String optionId) {
        return BuildingSiteConfiguration.change(player, this, settingId, optionId);
    }

    private void instantiateEffects() {
        if (building == null || building.getEffects() == null) {
            return;
        }
        for (BuildingEffectData effectData : getConfiguredEffects()) {
            BuildingEffect newEffectInstance = effectData.newEffect(this);
            if (newEffectInstance == null) {
                continue;
            }
            buildingEffects.add(newEffectInstance);
            for (BuildingContainerType type : newEffectInstance.getRequiredContainers()) {
                requireContainer(type);
            }
        }
    }

    private void saveQuietly() {
        try {
            save();
        } catch (IOException e) {
            FLogger.ERROR.log("Failed to save build site " + uuid + ": " + e.getMessage());
        }
    }

    public int getInputBufferItemCount() {
        return countItems(inputBuffer);
    }

    public int getOutputBufferItemCount() {
        return countItems(outputBuffer);
    }

    public int getInputBufferCapacityItems() {
        return inputBufferSlots * 64;
    }

    public int getOutputBufferCapacityItems() {
        return outputBufferSlots * 64;
    }

    public boolean requiresInputChest() {
        return requiresInputChest;
    }

    public boolean requiresOutputChest() {
        return requiresOutputChest;
    }

    public @Nullable String getProblemMessage() {
        return problemMessage;
    }

    private BuildSiteState parseState(@Nullable String value, boolean finished, boolean hasTicket, @Nullable String problemMessage) {
        if (value != null) {
            try {
                return BuildSiteState.valueOf(value);
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (finished) {
            return BuildSiteState.ACTIVE;
        }
        if (problemMessage != null && hasTicket) {
            return BuildSiteState.DENIED;
        }
        if (hasTicket) {
            return BuildSiteState.READY_FOR_REVIEW;
        }
        return BuildSiteState.PLACED;
    }

    //
    // Event handlers
    //

    /** Called when a player clicks one of the chests, before it opens. */
    void onContainerClick(@NotNull Block chest) {
        if (isSameBlock(chest.getLocation(), inputChestLocation)) {
            syncInputChestToBuffer();
        } else if (isSameBlock(chest.getLocation(), outputChestLocation)) {
            pushOutputBufferToChest();
        }
        saveBuffers();
    }

    /** Called when a player closes one of the chests. */
    void onContainerClose(@NotNull Block chest) {
        if (isSameBlock(chest.getLocation(), inputChestLocation)) {
            syncInputChestToBuffer();
        }
        saveBuffers();
    }

    /** What a player has taken or put in must not be there twice or gone after a crash. */
    private void saveBuffers() {
        plugin.getPendingSaves().soon(this, this::saveQuietly);
    }

    //
    // Getters and setters
    //
    public @NotNull BuildSite getSite(){
        return this;
    }

    public @NotNull Building getBuilding() {
        return building;
    }

    public @NotNull ClaimableRegion getRegion() {
        return region;
    }

    public @Nullable Faction getFaction() {
        return region.getFaction();
    }

    public @NotNull Location getCorner() {
        return corner;
    }

    public @NotNull Location getOtherCorner() {
        return otherCorner;
    }

    public Location getCenter() {
        return new Location(corner.getWorld(),
                (corner.getX() + otherCorner.getX()) / 2,
                (corner.getY() + otherCorner.getY()) / 2,
                (corner.getZ() + otherCorner.getZ()) / 2);
    }

    public @NotNull Set<BuildSiteSection> getSections() {
        return sections;
    }

    public @NotNull Map<String, Position> getNamedPositions() {
        return namedPositions;
    }

    public int getBlockCount(Material material) {
        Set<BuildSiteCoordinate> coordinates = blocksOfInterest.get(material);
        return coordinates != null ? coordinates.size() : placedBlocks.getOrDefault(material, 0);
    }

    public @NotNull long getChunkKey() {
        return chunkKey;
    }

    public @NotNull Location getInteractive() {
        return interactive;
    }

    public World getWorld() {
        return interactive.getWorld();
    }

    public @NotNull Map<Material, Integer> getPlacedBlocks() {
        return placedBlocks;
    }

    public boolean isFinished() {
        return state == BuildSiteState.ACTIVE || (finished && state != BuildSiteState.DAMAGED);
    }

    public void setProblemMessage(@NotNull String msg) {
        problemMessage = msg;
        state = BuildSiteState.DENIED;
        hasTicket = true;
        updateHolo();
    }

    public void setRequiresInputChest(boolean requiresInputChest) {
        this.requiresInputChest = requiresInputChest;
        if (requiresInputChest) {
            requireContainer(BuildingContainerType.INPUT);
        }
    }

    public void setRequiresOutputChest(boolean requiresOutputChest) {
        this.requiresOutputChest = requiresOutputChest;
        if (requiresOutputChest) {
            requireContainer(BuildingContainerType.OUTPUT);
        }
    }

    /**
     * @return true if there is already an async operation running on this buildsite.
     */
    public boolean isBusy() {
        return isBusy;
    }

    public UUID getUuid() {
        return uuid;
    }

    public String getUUIDString() {
        return uuid.toString();
    }

    public Set<ItemStack> getBuildingStorage() {
        return new HashSet<>(outputBuffer);
    }

    public Set<ItemStack> getInputItems() {
        inputItems.clear();
        inputItems.addAll(inputBuffer);
        return inputItems;
    }

    public Set<ItemStack> getOutputItems() {
        outputItems.clear();
        outputItems.addAll(outputBuffer);
        return outputItems;
    }

    public Set<BuildingEffect> getEffects() {
        return buildingEffects;
    }

    public Set<Position> getChestLocations() {
        chestPositions.clear();
        if (inputChestLocation != null) {
            chestPositions.add(inputChestLocation);
        }
        if (outputChestLocation != null) {
            chestPositions.add(outputChestLocation);
        }
        return chestPositions;
    }

    public @NotNull BuildSiteState getState() {
        return state;
    }

    public boolean isActive() {
        return active;
    }

    public boolean isUpgradeReady() {
        return upgradeReady;
    }

    public boolean isUpgradeInProgress() {
        return upgradeInProgress;
    }

    public int getUpgradeSatisfiedPaydays() {
        return upgradeSatisfiedPaydays;
    }

    public int getUpgradeRequiredSatisfiedPaydays() {
        BuildingUpgradeConfig config = getUpgradeConfig();
        return config == null ? 0 : config.requiredSatisfiedPaydays();
    }

    public @Nullable String getUpgradeTargetBuilding() {
        return upgradeTargetBuilding != null ? upgradeTargetBuilding : getUpgradeConfig() == null ? null : getUpgradeConfig().targetBuildingId();
    }

    public void setActive(boolean active) {
        this.active = active;
        if (!active) {
            if (state == BuildSiteState.ACTIVE) {
                state = BuildSiteState.DAMAGED;
            }
            for (BuildingEffect effect : buildingEffects) {
                effect.remove();
            }
        } else {
            state = BuildSiteState.ACTIVE;
            for (BuildingEffect effect : buildingEffects) {
                effect.apply();
            }
            onChunkLoad(); // Create chests etc if they don't exist yet
        }
    }

    //
    // Effect triggers
    //
    public void onEnter(FPlayer player) {
        if (!active) {
            return;
        }
        for (BuildingEffect effect : buildingEffects) {
            effect.onEnter(player);
        }
    }

    public void onLeave(FPlayer player) {
        if (!active) {
            return;
        }
        for (BuildingEffect effect : buildingEffects) {
            effect.onLeave(player);
        }
    }

    public void onFactionJoin(FPlayer player) {
        if (!active) {
            return;
        }
        for (BuildingEffect effect : buildingEffects) {
            effect.onFactionJoin(player);
        }
    }

    public void onFactionLeave(FPlayer player) {
        if (!active) {
            return;
        }
        for (BuildingEffect effect : buildingEffects) {
            effect.onFactionLeave(player);
        }
    }

    public void onPrePayday() {
        if (!active) {
            return;
        }
        inputShare = 1;
        for (BuildingEffect effect : buildingEffects) {
            effect.onPrePayday();
        }
    }

    /** @return the payments its effects wait for */
    public @NotNull List<CompletableFuture<?>> payUpkeep() {
        List<CompletableFuture<?>> payments = new ArrayList<>();
        if (active) {
            for (BuildingEffect effect : buildingEffects) {
                CompletableFuture<?> payment = effect.payUpkeep();
                if (payment != null) {
                    payments.add(payment);
                }
            }
        }
        return payments;
    }

    public void onPayday() {
        if (!active) {
            return;
        }
        for (BuildingEffect effect : buildingEffects) {
            effect.onPayday();
        }
    }

    /** Production is scaled by the scarcest input. */
    public void limitInputShare(double share) {
        inputShare = Math.min(inputShare, share);
    }

    public double getInputShare() {
        return inputShare;
    }

    public boolean hasResourceInputsAvailable() {
        return inputShare > 0;
    }

    public void onBlockBreakInRegion(FPlayer player, Block block, Cancellable event) {
        if (!active) {
            return;
        }
        for (BuildingEffect effect : buildingEffects) {
            effect.onBreakBlockRegion(player, block, event);
        }
    }

    public void onBlockPlaceInRegion(FPlayer player, Block block, Cancellable event) {
        if (!active) {
            return;
        }
        for (BuildingEffect effect : buildingEffects) {
            effect.onPlaceBlockRegion(player, block, event);
        }
    }

    public void onEntityDeath(FPlayer player, EntityDeathEvent event) {
        if (!active) {
            return;
        }
        for (BuildingEffect effect : buildingEffects) {
            effect.onEntityKill(player, event);
        }
    }

    public void onChunkLoad() {
        if (!active) {
            return;
        }
        for (BuildingEffect effect : buildingEffects) {
            effect.onChunkLoad();
        }
        if (inputChestLocation == null || outputChestLocation == null) {
            Location interactiveLocation = getInteractive();
            if (getNamedPositions().containsKey("input_chest")) {
                inputChestLocation = getNamedPositions().get("input_chest").toLocation(getWorld());
            } else if (requiresInputChest) {
                inputChestLocation = interactiveLocation.clone().add(0, 0, 1);
                getNamedPositions().put("input_chest", inputChestLocation);
            }
            if (getNamedPositions().containsKey("output_chest")) {
                outputChestLocation = getNamedPositions().get("output_chest").toLocation(getWorld());
            } else if (requiresOutputChest) {
                outputChestLocation = interactiveLocation.clone().add(0, 0, -1);
                getNamedPositions().put("output_chest", outputChestLocation);
            }
        }
        plugin.getBuildSiteCache().setContainers(this, inputChestLocation, outputChestLocation);
        ensureLoadedContainer(inputChestLocation, Material.TRAPPED_CHEST, Component.translatable("factions.building.common.input_chest"));
        ensureLoadedContainer(outputChestLocation, Material.CHEST, Component.translatable("factions.building.common.output_chest"));
        syncLoadedContainers();
    }

    public void onChunkUnload() {
        if (!active) {
            return;
        }
        for (BuildingEffect effect : buildingEffects) {
            effect.onChunkUnload();
        }
    }

    //
    // Serialization
    //
    public void load() throws IOException, InvalidConfigurationException {
        if (databaseState != null) {
            loadFromString(databaseState);
        } else {
            super.load(file);
        }
        if (databaseState == null && !file.exists()) {
            FLogger.WARN.log("File " + file.getName() + " does not exist. Cannot load build site.");
            return;
        }
        if (uuid == null) {
            uuid = UUID.fromString(file.getName().replace(".yml", ""));
        }
        progressHoloUUID = UUID.fromString(getString("progressHoloUUID", "00000000-0000-0000-0000-000000000000"));
        panelTextUUID = UUID.fromString(getString("panelTextUUID", "00000000-0000-0000-0000-000000000000"));
        hologramInteractionUUID = UUID.fromString(getString("hologramInteractionUUID", "00000000-0000-0000-0000-000000000000"));
        building = buildingManager.getById(getString("building"));
        // Both checks come before the site is put on record anywhere: without its building or region it would break at every use
        if (building == null) {
            throw new InvalidConfigurationException("its building '" + getString("building") + "' no longer exists");
        }
        finished = getBoolean("finished");
        hasTicket = getBoolean("hasTicket");
        problemMessage = getString("problemMessage");
        state = parseState(getString("state", null), finished, hasTicket, problemMessage);
        upgradeReady = getBoolean("upgradeReady", false);
        upgradeInProgress = getBoolean("upgradeInProgress", false);
        upgradeTargetBuilding = getString("upgradeTargetBuilding", null);
        upgradeSatisfiedPaydays = getInt("upgradeSatisfiedPaydays", 0);
        if (!(plugin.getRegionManager().getRegionById(getInt("region")) instanceof ClaimableRegion siteRegion)) {
            throw new InvalidConfigurationException("its region " + getInt("region") + " no longer exists or cannot hold towns");
        }
        region = siteRegion;
        corner = Location.deserialize(getConfigurationSection("location.corner").getValues(false));
        otherCorner = Location.deserialize(getConfigurationSection("location.otherCorner").getValues(false));
        interactive = Location.deserialize(getConfigurationSection("location.interactable").getValues(false));
        plugin.getBuildSiteCache().addToChunkCache(this);
        if (contains("sections")) {
            for (String id : getConfigurationSection("sections").getKeys(false)) {
                ConfigurationSection section = getConfigurationSection("sections." + id);
                Position corner1 = FUtil.parsePosition(section.getString("corner1"));
                Position corner2 = FUtil.parsePosition(section.getString("corner2"));
                boolean protectedSection = section.getBoolean("protectedSection", false);
                BuildSiteSection buildSiteSection = new BuildSiteSection(id, corner1, corner2, protectedSection);
                sections.add(buildSiteSection);
            }
        }
        if (contains("namedPositions")) {
            for (String id : getConfigurationSection("namedPositions").getKeys(false)) {
                namedPositions.put(id, FUtil.parsePosition(getString("namedPositions." + id)));
            }
        }
        if (contains("chestPositions")) {
            for (String id : getStringList("chestPositions")) {
                chestPositions.add(FUtil.parsePosition(id));
            }
        }
        if (contains("buildingStorage")) {
            for (String id : getStringList("buildingStorage")) {
                outputBuffer.add(ItemStack.deserializeBytes(Base64.getDecoder().decode(id)));
            }
        }
        if (contains("inputBuffer")) {
            inputBuffer.clear();
            for (String id : getStringList("inputBuffer")) {
                inputBuffer.add(ItemStack.deserializeBytes(Base64.getDecoder().decode(id)));
            }
        }
        if (contains("outputBuffer")) {
            outputBuffer.clear();
            for (String id : getStringList("outputBuffer")) {
                outputBuffer.add(ItemStack.deserializeBytes(Base64.getDecoder().decode(id)));
            }
        }
        if (contains("outputItems")) {
            for (String id : getStringList("outputItems")) {
                outputBuffer.add(ItemStack.deserializeBytes(Base64.getDecoder().decode(id)));
            }
        }
        if (contains("placedBlocks")) {
            for (String id : getConfigurationSection("placedBlocks").getKeys(false)) {
                placedBlocks.put(Material.valueOf(id), getInt("placedBlocks." + id));
            }
        }
        if (contains("placedBlocksByTag")) {
            for (String id : getConfigurationSection("placedBlocksByTag").getKeys(false)) {
                FSetTag tag = buildingManager.getTagManager().getTag(id.toUpperCase());
                if (tag != null) {
                    placedBlocksByTag.put(tag, getInt("placedBlocksByTag." + id));
                }
            }
        }
        if (contains("upgradePlacedBlocks")) {
            for (String id : getConfigurationSection("upgradePlacedBlocks").getKeys(false)) {
                upgradePlacedBlocks.put(Material.valueOf(id), getInt("upgradePlacedBlocks." + id));
            }
        }
        if (contains("upgradePlacedBlocksByTag")) {
            for (String id : getConfigurationSection("upgradePlacedBlocksByTag").getKeys(false)) {
                FSetTag tag = buildingManager.getTagManager().getTag(id.toUpperCase());
                if (tag != null) {
                    upgradePlacedBlocksByTag.put(tag, getInt("upgradePlacedBlocksByTag." + id));
                }
            }
        }
        if (contains("blocksOfInterest")) {
            ConfigurationSection section = getConfigurationSection("blocksOfInterest");
            for (String id : section.getKeys(false)) {
                List<String> coords = section.getStringList(id);
                Set<BuildSiteCoordinate> set = new HashSet<>();
                for (String coord : coords) {
                    set.add(BuildSiteCoordinate.fromString(coord));
                }
                blocksOfInterest.put(Material.valueOf(id), set);
            }
        }
        if (contains("additionalData")) {
            for (String id : getConfigurationSection("additionalData").getKeys(false)) {
                additionalData.put(id, getString("additionalData." + id));
            }
        }
        region.getBuildSites().add(this);
        if ((state == BuildSiteState.READY_FOR_REVIEW || state == BuildSiteState.DENIED) && !buildingManager.getBuildingTickets().contains(this)) {
            buildingManager.getBuildingTickets().add(this);
        }
        dropEffects(); // Sites are loaded twice at startup, so whatever the first load applied has to go before it is applied again
        if (building != null && building.getEffects() != null) {
            for (BuildingEffectData data : getConfiguredEffects()) {
                try {
                    BuildingEffect effect = data.newEffect(this);
                    if (effect != null) {
                        this.buildingEffects.add(effect);
                        for (BuildingContainerType type : effect.getRequiredContainers()) {
                            requireContainer(type);
                        }
                    } else {
                        FLogger.WARN.log("Failed to create effect instance from data: " + data.getId() + " for " + uuid);
                    }
                } catch (Exception e) {
                    FLogger.WARN.log("Failed to load building effect " + data.getId() + " for " + building.getId() + " in " + region.getName() + " (BuildSite UUID: " + uuid + "): " + e);
                }
            }
        } else {
            FLogger.WARN.log("Building or building effects list is null for build site " + uuid + ". No effects loaded.");
        }

        if (finished && !isDestroyed()) {
            setActive(true);
            updateHolo();
            if (hasBlockDependentEffects()) {
                scheduleProgressUpdate();
            }
        } else {
            scheduleProgressUpdate();
        }
        FLogger.BUILDING.detail("Loaded build site " + uuid + " for " + building.getId() + " in " + region.getName() + " (finished=" + finished
                + ", destroyed=" + isDestroyed() + ") with " + buildingEffects.size() + " effects");
    }

    /** Damaged sites still know their effects, but those do nothing anymore. */
    private void dropEffects() {
        for (BuildingEffect effect : buildingEffects) {
            if (active) {
                effect.remove();
            }
            effect.getFaction().getBuildingEffects().remove(effect);
            effect.getFaction().getTickingBuildingEffects().remove(effect);
        }
        buildingEffects.clear();
        active = false;
    }

    private boolean hasBlockDependentEffects() {
        return getConfiguredEffects().stream().anyMatch(effect -> effect.getId().equals("BlockDependentResourceProduction"));
    }

    public void save() throws IOException {
        if (removed) {
            return;
        }
        set("progressHoloUUID", progressHoloUUID == null ? null : progressHoloUUID.toString());
        set("panelTextUUID", panelTextUUID == null ? null : panelTextUUID.toString());
        set("hologramInteractionUUID", hologramInteractionUUID == null ? null : hologramInteractionUUID.toString());
        set("building", building.getId());
        set("region", region.getId());
        set("location.corner", corner.serialize());
        set("location.otherCorner", otherCorner.serialize());
        set("location.interactable", interactive.serialize());
        set("finished", finished);
        set("state", state.name());
        set("hasTicket", hasTicket);
        set("problemMessage", problemMessage);
        set("upgradeReady", upgradeReady);
        set("upgradeInProgress", upgradeInProgress);
        set("upgradeTargetBuilding", upgradeTargetBuilding);
        set("upgradeSatisfiedPaydays", upgradeSatisfiedPaydays);
        for (BuildSiteSection section : sections) {
            set("sections." + section.name() + ".corner1", FUtil.positionToString(section.corner1()));
            set("sections." + section.name() + ".corner2", FUtil.positionToString(section.corner2()));
            set("sections." + section.name() + ".protectedSection", section.protectedSection());
        }
        for (Map.Entry<String, Position> entry : namedPositions.entrySet()) {
            set("namedPositions." + entry.getKey(), FUtil.positionToString(entry.getValue()));
        }
        List<String> positions = new ArrayList<>();
        for (Position position : chestPositions) {
            positions.add(FUtil.positionToString(position));
        }
        set("chestPositions", positions);
        List<String> items = new ArrayList<>();
        for (ItemStack stack : outputBuffer) {
            items.add(java.util.Base64.getEncoder().encodeToString(stack.serializeAsBytes()));
        }
        set("buildingStorage", null);
        set("outputBuffer", items);
        List<String> input = new ArrayList<>();
        for (ItemStack stack : inputBuffer) {
            input.add(java.util.Base64.getEncoder().encodeToString(stack.serializeAsBytes()));
        }
        set("inputBuffer", input);
        for (Map.Entry<Material, Integer> entry : placedBlocks.entrySet()) {
            set("placedBlocks." + entry.getKey().name(), entry.getValue());
        }

        for (Map.Entry<FSetTag, Integer> entry : placedBlocksByTag.entrySet()) {
            set("placedBlocksByTag." + entry.getKey().getName(), entry.getValue());
        }
        set("upgradePlacedBlocks", null);
        for (Map.Entry<Material, Integer> entry : upgradePlacedBlocks.entrySet()) {
            set("upgradePlacedBlocks." + entry.getKey().name(), entry.getValue());
        }
        set("upgradePlacedBlocksByTag", null);
        for (Map.Entry<FSetTag, Integer> entry : upgradePlacedBlocksByTag.entrySet()) {
            set("upgradePlacedBlocksByTag." + entry.getKey().getName(), entry.getValue());
        }

        for (Material type : blocksOfInterest.keySet()) {
            List<String> coords = new ArrayList<>();
            for (BuildSiteCoordinate coordinate : blocksOfInterest.get(type)) {
                coords.add(coordinate.toString());
            }
            set("blocksOfInterest." + type.name(), coords);
        }
        for (Map.Entry<String, String> entry : additionalData.entrySet()) {
            set("additionalData." + entry.getKey(), entry.getValue());
        }
        set("outputItems", null);
        plugin.getDatabaseManager().saveBuildSite(this);
    }
}



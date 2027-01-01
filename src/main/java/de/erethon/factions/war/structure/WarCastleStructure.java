package de.erethon.factions.war.structure;

import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.util.Visuals;
import de.erethon.factions.war.RegionalWarTracker;
import de.erethon.factions.war.WarObjectiveUpgrade;
import de.erethon.factions.war.campaign.WarCouncil;
import io.papermc.paper.math.BlockPosition;
import io.papermc.paper.math.Position;
import net.kyori.adventure.util.TriState;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Where the faction in command builds its castle between the war nights. Walls only go above the obsidian marking on
 * the ground, so that nobody can close off the whole castle. Every block an explosion breaks is written down and comes
 * back with a repair.
 *
 * @author Fyreum
 */
@SuppressWarnings("UnstableApiUsage")
public class WarCastleStructure extends WarStructure {

    private static final int PREVIEW_RADIUS = 4;
    /** Attackers put explosives next to the walls, and carriers should not stand right in front of them. */
    private static final int SURROUNDINGS = 6;
    /** How far below the area a marking may be. */
    private static final int MARKING_DEPTH = 4;
    private static final Particle.DustOptions PREVIEW_DUST = new Particle.DustOptions(Color.LIME, 0.6f);
    /** Things with a shape that do not keep anybody out. */
    private static final Set<Material> FURNITURE = Set.of(Material.CHEST, Material.BARREL, Material.LADDER, Material.LANTERN, Material.SOUL_LANTERN,
            Material.CRAFTING_TABLE, Material.ENDER_CHEST, Material.LECTERN, Material.BELL, Material.CAMPFIRE, Material.FLOWER_POT);

    /** What stood where before it was blown up. */
    private Map<BlockPosition, BlockData> damage;
    private boolean repairing;
    private int repairTotal;

    public WarCastleStructure(@NotNull WarRegion region, @NotNull ConfigurationSection config) {
        super(region, config);
        damage = new LinkedHashMap<>();
        loadState();
    }

    public WarCastleStructure(@NotNull WarRegion region, @NotNull ConfigurationSection config, @NotNull Position a, @NotNull Position b) {
        super(region, config, a, b);
        damage = new LinkedHashMap<>();
        loadState();
    }

    /* Building */

    public boolean mayBuild(@NotNull FPlayer fPlayer) {
        return !plugin.getCurrentWarPhase().isAllowCapture() && fPlayer.hasFaction() && region.getRegionalWarTracker().getOperatingFaction() == fPlayer.getFaction();
    }

    @Override
    public @NotNull TriState canBuild(@NotNull FPlayer fPlayer, @Nullable Block block) {
        // Walls without a marking belong to the map
        return TriState.byBoolean(block != null && block.getType() != Material.OBSIDIAN && mayBuild(fPlayer) && (!blocksTheWay(block) || isAboveMarking(block)));
    }

    @Override
    public @NotNull TriState canPlace(@NotNull FPlayer fPlayer, @Nullable Block block) {
        if (block == null || !mayBuild(fPlayer)) {
            return TriState.FALSE;
        }
        if (block.getType() == Material.OBSIDIAN || blocksTheWay(block) && !isAboveMarking(block)) {
            fPlayer.sendActionBarMessage(net.kyori.adventure.text.Component.translatable("factions.war.castle.marking"));
            return TriState.FALSE;
        }
        return TriState.TRUE;
    }

    private static boolean blocksTheWay(Block block) {
        Material type = block.getType();
        return !block.isPassable() && !FURNITURE.contains(type) && !Tag.WOOL_CARPETS.isTagged(type) && !Tag.BEDS.isTagged(type) && !Tag.CANDLES.isTagged(type);
    }

    private boolean isAboveMarking(Block block) {
        for (int y = block.getY() - 1; y >= yRange.getMinimumInteger() - MARKING_DEPTH; y--) {
            if (block.getWorld().getType(block.getX(), y, block.getZ()) == Material.OBSIDIAN) {
                return true;
            }
        }
        return false;
    }

    /** Shows builders where walls can go. */
    private void showMarking(Player player) {
        if (!player.getInventory().getItemInMainHand().getType().isBlock()) {
            return;
        }
        boolean plain = Visuals.wantsParticles(player);
        List<Vector[]> strips = new ArrayList<>();
        Block center = player.getLocation().getBlock();
        for (int x = -PREVIEW_RADIUS; x <= PREVIEW_RADIUS; x++) {
            for (int y = -1; y <= 3; y++) {
                Vector[] strip = null;
                for (int z = -PREVIEW_RADIUS; z <= PREVIEW_RADIUS; z++) {
                    Block block = center.getRelative(x, y, z);
                    Block below = block.getRelative(0, -1, 0);
                    if (!block.isPassable() || below.isPassable() || !containsPosition(block.getX(), block.getY(), block.getZ()) || !isAboveMarking(block)) {
                        strip = null;
                        continue;
                    }
                    if (plain) {
                        player.spawnParticle(Particle.DUST, block.getX() + 0.5, block.getY() + 0.1, block.getZ() + 0.5, 2, 0.25, 0, 0.25, 0, PREVIEW_DUST);
                        continue;
                    }
                    // Blocks in a row share a line, so that there are only a few of them
                    if (strip == null) {
                        strip = new Vector[]{new Vector(block.getX() + 0.5, block.getY() + 0.05, block.getZ() + 0.2), null};
                        strips.add(strip);
                    }
                    strip[1] = new Vector(block.getX() + 0.5, block.getY() + 0.05, block.getZ() + 0.8);
                }
            }
        }
        if (!plain) {
            Visuals.lines(player, "castle", strips, Material.LIME_CONCRETE, 0.08f, 25);
        }
    }

    /** The block is part of the new castle now, whatever stood there before. */
    public void onBuild(@NotNull Block block) {
        if (damage.remove(position(block)) != null) {
            markChanged();
        }
    }

    /* Damage */

    /** @return whether an explosion may break the block. It is written down if so */
    public boolean breakBlock(@NotNull Block block) {
        if (!plugin.getCurrentWarPhase().isAllowCapture() || block.getType() == Material.OBSIDIAN || block.getState(false) instanceof Container) {
            return false;
        }
        if (block.getType().isAir()) {
            return true;
        }
        damage.putIfAbsent(position(block), block.getBlockData());
        markChanged();
        return true;
    }

    /** @return whether an attacker may put explosives here */
    public boolean isInReach(@NotNull Block block) {
        return containsColumn(block.getX(), block.getZ()) && block.getY() >= yRange.getMinimumInteger() - SURROUNDINGS && block.getY() <= yRange.getMaximumInteger() + SURROUNDINGS;
    }

    /** @return whether these coordinates are in the castle or right in front of it */
    public boolean containsColumn(int x, int z) {
        return x >= xRange.getMinimumInteger() - SURROUNDINGS && x <= xRange.getMaximumInteger() + SURROUNDINGS
                && z >= zRange.getMinimumInteger() - SURROUNDINGS && z <= zRange.getMaximumInteger() + SURROUNDINGS;
    }

    private static BlockPosition position(Block block) {
        return Position.block(block.getX(), block.getY(), block.getZ());
    }

    /* Repairs */

    @Override
    public void tick(@NotNull List<FPlayer> fighters, boolean open) {
        List<FPlayer> defenders = fighters.stream().filter(fighter -> fighter.getWarAlliance() == region.getAlliance()
                && containsPosition(fighter.getPlayer().getLocation())).toList();
        for (FPlayer defender : defenders) {
            if (mayBuild(defender)) {
                showMarking(defender.getPlayer());
            }
        }
        if (repairing && !defenders.isEmpty()) {
            repair();
        }
    }

    /** @return false if nothing is broken, or a repair is running already */
    public boolean startRepair() {
        if (repairing || damage.isEmpty()) {
            return false;
        }
        repairing = true;
        repairTotal = damage.size();
        return true;
    }

    private void repair() {
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        int amount = (int) Math.max(1, config().wallRepairPerSecond() * (1 + 0.5 * tracker.getUpgradeLevel(WarObjectiveUpgrade.REPAIR_RATE)));
        // From the ground up, so that nothing hangs in the air
        List<BlockPosition> next = damage.keySet().stream().filter(this::isLoaded).sorted(Comparator.comparingInt(BlockPosition::blockY)).limit(amount).toList();
        int used = 0;
        for (BlockPosition position : next) {
            if (tracker.getRepairSupplies() <= used) {
                repairing = false;
                break;
            }
            Block block = region.getWorld().getBlockAt(position.blockX(), position.blockY(), position.blockZ());
            boolean taken = region.getWorld().getNearbyEntities(org.bukkit.util.BoundingBox.of(block), entity -> entity instanceof Player).iterator().hasNext();
            if (taken) {
                continue;
            }
            BlockData data = damage.remove(position);
            if (block.isEmpty() || block.isReplaceable()) {
                block.setBlockData(data, false);
                if (!isFree()) {
                    used++;
                }
            }
        }
        tracker.consumeRepairSupplies(used);
        markChanged();
        if (damage.isEmpty()) {
            repairing = false;
        }
    }

    private boolean isFree() {
        Alliance alliance = region.getAlliance();
        return alliance != null && plugin.getWarCampaign() != null
                && alliance.getWarCouncil().isActive(WarCouncil.Buff.REPAIRS, plugin.getCurrentWarPhase().isAllowCapture())
                && ThreadLocalRandom.current().nextDouble() < plugin.getWarCampaign().getConfig().getCouncilRepairSaving();
    }

    /** Castles stay as they are. Whoever holds them next season repairs them. */
    @Override
    public void restore() {
        repairing = false;
    }

    @Override
    public void onTemporaryOccupy(@NotNull Alliance alliance) {
        repairing = false;
    }

    @Override
    protected void loadState(@NotNull ConfigurationSection state) {
        for (String line : state.getStringList("damage")) {
            String[] parts = line.split(" ", 4);
            damage.put(Position.block(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2])), Bukkit.createBlockData(parts[3]));
        }
        repairing = state.getBoolean("repairing");
        repairTotal = state.getInt("repairTotal");
    }

    @Override
    protected void saveState(@NotNull ConfigurationSection state) {
        List<String> lines = new ArrayList<>();
        damage.forEach((position, data) -> lines.add(position.blockX() + " " + position.blockY() + " " + position.blockZ() + " " + data.getAsString()));
        state.set("damage", lines);
        state.set("repairing", repairing);
        state.set("repairTotal", repairTotal);
    }

    /* Getters */

    public int getDamagedBlocks() {
        return damage.size();
    }

    public boolean isRepairing() {
        return repairing;
    }

    public float getRepairProgress() {
        return repairTotal <= 0 ? 0 : Math.clamp(1 - (float) damage.size() / repairTotal, 0, 1);
    }
}

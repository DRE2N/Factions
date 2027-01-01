package de.erethon.factions.building.effects;

import de.erethon.aether.Aether;
import de.erethon.aether.creature.AetherBaseMob;
import de.erethon.aether.creature.NPCData;
import de.erethon.factions.Factions;
import de.erethon.factions.building.BuildSite;
import de.erethon.factions.building.BuildingEffect;
import de.erethon.factions.building.BuildingEffectData;
import de.erethon.factions.util.FLogger;
import io.papermc.paper.math.Position;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * An NPC of Aether that lives at the building, for example to sell something. What it does is up to its own file.
 * It is never saved with the world: it comes with the chunk and leaves with it.
 */
public class SpawnNPC extends BuildingEffect {

    /** Where the building has a place for it. Otherwise it stands next to the middle. */
    private static final String POSITION = "npcSpawn";
    private static final int SEARCH_RADIUS = 3;

    private final @Nullable String id;
    private @Nullable BukkitTask task;
    private @Nullable Entity npc;

    public SpawnNPC(@NotNull BuildingEffectData data, BuildSite site) {
        super(data, site);
        id = data.getString("id");
    }

    @Override
    public void apply() {
        spawnSoon();
    }

    @Override
    public void onChunkLoad() {
        spawnSoon();
    }

    @Override
    public void onChunkUnload() {
        remove();
    }

    @Override
    public void remove() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        if (npc != null) {
            npc.remove();
            npc = null;
        }
    }

    /** Sites load before Aether knows its creatures, and a chunk can't take entities while it is still loading. */
    private void spawnSoon() {
        if (id == null || id.isBlank() || task != null || npc != null && npc.isValid() || !Factions.get().isEnabled()) {
            return;
        }
        task = Bukkit.getScheduler().runTaskLater(Factions.get(), () -> {
            task = null;
            spawn();
        }, 20);
    }

    private void spawn() {
        Location location = location();
        if (npc != null && npc.isValid() || !location.isChunkLoaded() || !Bukkit.getPluginManager().isPluginEnabled("Aether")) {
            return;
        }
        NPCData creature = Aether.getInstance().getCreatureManager().getByID(id);
        if (creature == null) {
            FLogger.WARN.log("The NPC " + id + " of the building " + site.getBuilding().getId() + " does not exist.");
            return;
        }
        try {
            AetherBaseMob mob = creature.getEntityClass().getConstructor(NPCData.class, World.class).newInstance(creature, location.getWorld());
            mob.setPos(location.getX(), location.getY(), location.getZ());
            mob.setYRot(location.getYaw());
            mob.setYHeadRot(location.getYaw());
            mob.setEncounterMob(true); // Stays as long as its chunk, but is not saved with it
            mob.addToWorld();
            npc = mob.getBukkitEntity();
        } catch (ReflectiveOperationException e) {
            FLogger.ERROR.log("The NPC " + id + " of the building " + site.getBuilding().getId() + " could not be made: " + e);
        }
    }

    private Location location() {
        Position position = site.getNamedPositions().get(POSITION);
        if (position != null) {
            return position.toLocation(site.getWorld());
        }
        Location middle = site.getInteractive();
        for (int radius = 1; radius <= SEARCH_RADIUS; radius++) {
            for (BlockFace face : new BlockFace[]{BlockFace.EAST, BlockFace.WEST, BlockFace.NORTH_EAST, BlockFace.SOUTH_EAST,
                    BlockFace.NORTH_WEST, BlockFace.SOUTH_WEST, BlockFace.NORTH, BlockFace.SOUTH}) {
                for (int y : new int[]{0, -1, 1, -2, 2}) {
                    int x = middle.getBlockX() + face.getModX() * radius, z = middle.getBlockZ() + face.getModZ() * radius;
                    if (!middle.getWorld().isChunkLoaded(x >> 4, z >> 4)) {
                        continue;
                    }
                    Block block = middle.getWorld().getBlockAt(x, middle.getBlockY() + y, z);
                    if (isFree(block)) {
                        Location location = block.getLocation().add(0.5, 0, 0.5);
                        return location.setDirection(middle.toVector().subtract(location.toVector()).setY(0));
                    }
                }
            }
        }
        return middle.toCenterLocation();
    }

    private static boolean isFree(Block block) {
        return block.isPassable() && !block.isLiquid() && block.getRelative(BlockFace.UP).isPassable() && block.getRelative(BlockFace.DOWN).isSolid();
    }
}

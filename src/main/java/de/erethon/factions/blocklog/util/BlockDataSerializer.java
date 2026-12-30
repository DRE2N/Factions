package de.erethon.factions.blocklog.util;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.block.CraftBlock;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.craftbukkit.CraftWorld;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Utility for serializing and deserializing block data using NMS and NBT.
 * Data is compressed using GZIP for efficient storage.
 * Stores block states as NBT compounds for compatibility with existing palette entries.
 *
 * @author Malfrador
 */
public class BlockDataSerializer {

    private static final Logger LOGGER = LoggerFactory.getLogger(BlockDataSerializer.class);
    private static final Map<BlockState, byte[]> STATES = new ConcurrentHashMap<>();

    /**
     * Serializes a block to compressed NBT data.
     *
     * @param block The block to serialize
     * @return Gzipped NBT data as byte array
     */
    public static byte[] serializeBlock(Block block) {
        BlockState state = ((CraftBlock) block).getBlockState();
        return state.hasBlockEntity() ? serializeBlockState(block.getState()) : serializeState(state);
    }

    /** The data of a state without a block entity. It is always the same, so it is only compressed once. Not to be changed. */
    private static byte[] serializeState(BlockState state) {
        return STATES.computeIfAbsent(state, key -> {
            try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
                 GZIPOutputStream gzos = new GZIPOutputStream(baos);
                 DataOutputStream dos = new DataOutputStream(gzos)) {
                NbtIo.write(NbtUtils.writeBlockState(key), dos);
                dos.writeBoolean(false);
                gzos.finish();
                return baos.toByteArray();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    /**
     * Serializes a Bukkit BlockState snapshot to compressed NBT data.
     * This is safe to use with event snapshots like {@code BlockPlaceEvent.getBlockReplacedState()}.
     *
     * @param blockState The Bukkit BlockState snapshot to serialize
     * @return Gzipped NBT data as byte array
     */
    public static byte[] serializeBlockState(org.bukkit.block.BlockState blockState) {
        // CraftBlockEntityState holds a snapshot of the tile entity
        if (!(blockState instanceof org.bukkit.craftbukkit.block.CraftBlockEntityState<?> craftBEState)) {
            return serializeState(((org.bukkit.craftbukkit.block.CraftBlockState) blockState).getHandle());
        }
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             GZIPOutputStream gzos = new GZIPOutputStream(baos);
             DataOutputStream dos = new DataOutputStream(gzos)) {

            // Get the NMS block state from the Bukkit BlockState snapshot
            BlockState nmsState = ((org.bukkit.craftbukkit.block.CraftBlockState) blockState).getHandle();

            NbtIo.write(NbtUtils.writeBlockState(nmsState), dos);

            dos.writeBoolean(true);
            NbtIo.write(craftBEState.getSnapshotNBT(), dos);

            gzos.finish();
            return baos.toByteArray();

        } catch (Exception e) {
            e.printStackTrace();
            return new byte[0];
        }
    }

    /**
     * Serializes a block state string (e.g. "minecraft:oak_stairs[facing=east]")
     * into the same compressed format used by the palette.
     */
    public static byte[] serializeBlockDataString(String blockDataString) {
        if (blockDataString == null || blockDataString.isBlank() || "minecraft:air".equals(blockDataString)) {
            return new byte[0];
        }
        try {
            // WorldEdit hook does not track block-entity NBT in this path.
            return serializeState(((CraftBlockData) Bukkit.createBlockData(blockDataString)).getState());
        } catch (Exception e) {
            return new byte[0];
        }
    }

    /**
     * Deserializes compressed NBT data to a CompoundTag.
     *
     * @param data Gzipped NBT data
     * @return The decompressed CompoundTag
     */
    public static CompoundTag deserializeToNBT(byte[] data) {
        try {
            if (data == null || data.length == 0) {
                return new CompoundTag();
            }

            try (ByteArrayInputStream bais = new ByteArrayInputStream(data);
                 GZIPInputStream gzis = new GZIPInputStream(bais);
                 DataInputStream dis = new DataInputStream(gzis)) {

                return NbtIo.read(dis);
            }
        } catch (Exception e) {
            e.printStackTrace();
            return new CompoundTag();
        }
    }

    /**
     * Applies serialized block data to a location.
     *
     * @param location The location to apply the block to
     * @param data The compressed NBT data
     */
    public static void applyBlockData(Location location, byte[] data) {
        try {
            if (data == null || data.length == 0) {
                return;
            }

            CraftWorld craftWorld = (CraftWorld) location.getWorld();
            ServerLevel level = craftWorld.getHandle();
            BlockPos pos = new BlockPos(location.getBlockX(), location.getBlockY(), location.getBlockZ());

            try (ByteArrayInputStream bais = new ByteArrayInputStream(data);
                 GZIPInputStream gzis = new GZIPInputStream(bais);
                 DataInputStream dis = new DataInputStream(gzis)) {

                BlockState state = readBlockState(NbtIo.read(dis));

                // Set block state
                level.setBlock(pos, state, 3);

                // Read block entity if present
                boolean hasBlockEntity = dis.readBoolean();
                if (hasBlockEntity) {
                    CompoundTag blockEntityTag = NbtIo.read(dis);
                    BlockEntity blockEntity = level.getBlockEntity(pos);
                    if (blockEntity != null) {
                        try (ProblemReporter.ScopedCollector scopedCollector = new ProblemReporter.ScopedCollector(LOGGER)) {
                            HolderLookup.Provider provider = level.registryAccess();
                            TagValueInput tagValueInput = (TagValueInput) TagValueInput.create(scopedCollector, provider, blockEntityTag);
                            blockEntity.loadWithComponents(tagValueInput);
                            blockEntity.setChanged();
                        }
                    }
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * Gets a human-readable string representation of block data.
     */
    public static String getBlockDescription(byte[] data) {
        try {
            if (data == null || data.length == 0) {
                return "AIR";
            }

            try (ByteArrayInputStream bais = new ByteArrayInputStream(data);
                 GZIPInputStream gzis = new GZIPInputStream(bais);
                 DataInputStream dis = new DataInputStream(gzis)) {

                BlockState state = readBlockState(NbtIo.read(dis));

                return state.toString();
            }
        } catch (Exception e) {
            return "UNKNOWN";
        }
    }

    /**
     * Extracts the material name (e.g. "minecraft:stone") from compressed block data.
     * This reads only the Name field from the NBT without full deserialization.
     */
    public static String getMaterialName(byte[] data) {
        try {
            if (data == null || data.length == 0) {
                return "minecraft:air";
            }

            try (ByteArrayInputStream bais = new ByteArrayInputStream(data);
                 GZIPInputStream gzis = new GZIPInputStream(bais);
                 DataInputStream dis = new DataInputStream(gzis)) {

                CompoundTag stateTag = NbtIo.read(dis);

                // Older palette entries use Name instead of id.
                return stateTag.getString("id").or(() -> stateTag.getString("Name")).orElse("minecraft:air");
            }
        } catch (Exception e) {
            return "minecraft:air";
        }
    }

    private static BlockState readBlockState(CompoundTag tag) {
        // Palette entries written before the block-state format change used these legacy keys.
        if (!tag.contains("id") && tag.contains("Name")) {
            CompoundTag legacy = tag;
            tag = new CompoundTag();
            tag.put("id", legacy.get("Name"));
            CompoundTag normalized = tag;
            legacy.getCompound("Properties").ifPresent(properties -> normalized.put("properties", properties));
        }
        return NbtUtils.readBlockState(BuiltInRegistries.BLOCK, tag);
    }

}

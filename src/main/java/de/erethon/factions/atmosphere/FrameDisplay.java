package de.erethon.factions.atmosphere;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;
import org.jetbrains.annotations.NotNull;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.List;

/**
 * Carries values to the post effects of one player. The client has no channel for custom shader data, so they travel as
 * the colours of glyphs in an invisible text display. The text shader of the resource pack writes them into the top rows
 * of the frame, where the effects read and then hide them.
 */
public final class FrameDisplay {

    /** Asks the text shader for the view matrix instead of a value. */
    public static final int MATRIX_SLOT = 511;

    private static final Style FONT = Style.EMPTY.withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath("factions", "dead_lands")));
    /** Above the build height, where a display is drawn no matter which chunk sections the client can see. */
    private static final double DISPLAY_Y = 2000;

    private final Player player;
    private final World world;
    private final TextDisplay display;
    private int chunkX, chunkZ;
    /** Where the client keeps the text, known after everything was sent once. */
    private int textId = -1;

    public FrameDisplay(@NotNull Player player) {
        this.player = player;
        world = player.getWorld();
        chunkX = player.getLocation().getBlockX() >> 4;
        chunkZ = player.getLocation().getBlockZ() >> 4;
        Location location = new Location(world, (chunkX << 4) + 8, DISPLAY_Y, (chunkZ << 4) + 8);
        display = world.createEntity(location, TextDisplay.class);
        display.setSeeThrough(true);
        display.setShadowed(false);
        display.setBackgroundColor(Color.fromARGB(0));
        display.setTextOpacity((byte) -1);
        display.setLineWidth(1_000_000);
        display.setViewRange(1000);
        display.setDisplayWidth(0);
        display.setDisplayHeight(0);
        display.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(0.001f), new AxisAngle4f()));
        Entity entity = handle();
        send(new ClientboundAddEntityPacket(entity.getId(), entity.getUUID(), location.getX(), location.getY(), location.getZ(),
                0, 0, entity.getType(), 0, Vec3.ZERO, 0));
    }

    public @NotNull World getWorld() {
        return world;
    }

    /** Sends the values. Only the first time with everything else about the display, as nothing but the text ever changes. */
    public void show(@NotNull Component glyphs) {
        if (textId >= 0) {
            send(new ClientboundSetEntityDataPacket(handle().getId(), List.of(
                    new SynchedEntityData.DataValue<>(textId, EntityDataSerializers.COMPONENT, glyphs))));
            return;
        }
        ((net.minecraft.world.entity.Display.TextDisplay) handle()).setText(glyphs);
        List<SynchedEntityData.DataValue<?>> values = handle().getEntityData().packAll();
        send(new ClientboundSetEntityDataPacket(handle().getId(), values));
        for (SynchedEntityData.DataValue<?> value : values) {
            if (value.serializer() == EntityDataSerializers.COMPONENT) {
                textId = value.id(); // The name is an optional component, the text the only plain one.
            }
        }
    }

    /** A client stops drawing entities in chunks it unloads, so the display follows the player. */
    public void follow() {
        int x = player.getLocation().getBlockX() >> 4, z = player.getLocation().getBlockZ() >> 4;
        if (x == chunkX && z == chunkZ) {
            return;
        }
        chunkX = x;
        chunkZ = z;
        handle().setPos((x << 4) + 8, DISPLAY_Y, (z << 4) + 8);
        send(ClientboundEntityPositionSyncPacket.of(handle()));
    }

    public void remove() {
        send(new ClientboundRemoveEntitiesPacket(display.getEntityId()));
    }

    private Entity handle() {
        return ((CraftEntity) display).getHandle();
    }

    private void send(Packet<?> packet) {
        ((CraftPlayer) player).getHandle().connection.send(packet);
    }

    /* Payload: pairs of slot and value */

    public static void put(int[] payload, int index, int slot, int value) {
        payload[index * 2] = slot;
        payload[index * 2 + 1] = value;
    }

    /**
     * Neighbours with the same value share one component, which shrinks empty areas a lot.
     * Made of the server's own text, as Adventure's is converted twice on its way to the client.
     */
    public static @NotNull Component glyphs(int[] payload) {
        MutableComponent text = Component.empty().withStyle(FONT);
        StringBuilder run = new StringBuilder();
        for (int i = 0; i < payload.length; i += 2) {
            run.append((char) (0xE000 + payload[i]));
            if (i + 2 >= payload.length || payload[i + 3] != payload[i + 1]) {
                text.append(Component.literal(run.toString()).withColor(payload[i + 1]));
                run.setLength(0);
            }
        }
        return text;
    }
}

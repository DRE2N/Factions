package de.erethon.factions.war.entities;

import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Interaction;
import org.bukkit.Location;
import org.bukkit.craftbukkit.CraftWorld;
import org.jetbrains.annotations.NotNull;

/** What arrows and clicks meet where the model of a crystal stands. Nobody sees it. */
public class CrystalBody extends Interaction {

    public CrystalBody(@NotNull Location location, float width, float height) {
        super(EntityTypes.INTERACTION, ((CraftWorld) location.getWorld()).getHandle());
        setPos(location.getX(), location.getY(), location.getZ());
        setWidth(width);
        setHeight(height);
    }

    public void spawn() {
        level().addFreshEntity(this);
    }

    /** Arrows fly through other entities of this kind. */
    @Override
    public boolean canBeHitByProjectile() {
        return isAlive();
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }
}

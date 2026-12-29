package de.erethon.factions.war.entities;

import de.erethon.factions.war.hud.WarIcon;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.policy.FPolicy;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.util.FBroadcastUtil;
import de.erethon.factions.war.structure.CrystalModel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.MoveTowardsRestrictionGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.RandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** A golem outside the walls that holds a charge for the crystal of its alliance. Whoever fells it decides what becomes of the charge. */
public class CrystalChargeCarrier extends IronGolem {

    private static final NamespacedKey KEY = new NamespacedKey(Factions.get(), "crystal-charge-carrier");
    private static final AttributeModifier DEBUFF = new AttributeModifier(KEY, -1000, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.ANY);
    private static final AttributeModifier BUFF = new AttributeModifier(KEY, Factions.get().getFConfig().getCrystalCarrierSpeedBuff(), AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.ANY);
    private static final int HOME_RADIUS = 16;

    private final Factions plugin = Factions.get();
    private WarRegion region;
    private Alliance alliance;
    private int homeChunkX, homeChunkZ;

    // Required constructor for entity loading
    public CrystalChargeCarrier(EntityType<? extends IronGolem> type, Level world) {
        super(type, world);
    }

    public CrystalChargeCarrier(World world, Location location, WarRegion region, Alliance alliance) {
        this(net.minecraft.world.entity.EntityTypes.IRON_GOLEM, ((CraftWorld) world).getHandle());
        this.region = region;
        this.alliance = alliance;
        this.homeChunkX = location.getBlockX() >> 4;
        this.homeChunkZ = location.getBlockZ() >> 4;
        setPos(location.getX(), location.getY(), location.getZ());
        double health = plugin.getFConfig().getDefaultCrystalCarrierHealth() * (alliance.hasPolicy(FPolicy.CRYSTAL_CARRIER_HEALTH_BUFF) ? 1.2 : 1);
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(health);
        setHealth(getMaxHealth());
        setHomeTo(new BlockPos(location.getBlockX(), location.getBlockY(), location.getBlockZ()), HOME_RADIUS);
        setGlowingTag(true);
        persistenceRequired = true;
        level().addFreshEntity(this);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new MeleeAttackGoal(this, 1.0D, true));
        goalSelector.addGoal(2, new MoveTowardsRestrictionGoal(this, 0.9D));
        goalSelector.addGoal(3, new LookAtPlayerGoal(this, Player.class, 6.0F));
        goalSelector.addGoal(4, new RandomLookAroundGoal(this));
        goalSelector.addGoal(5, new RandomStrollGoal(this, 0.6D));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
    }

    @Override
    public void tick() {
        super.tick();
        if (region == null && !isRemoved()) {
            // Left behind by an older version
            discard();
        }
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource damageSource, float amount) {
        return getAttacker(damageSource) != null && super.hurtServer(level, damageSource, amount);
    }

    @Override
    public void die(DamageSource damageSource) {
        super.die(damageSource);
        FPlayer killer = getAttacker(damageSource);
        if (killer == null) {
            return;
        }
        if (killer.getWarAlliance() != alliance) {
            FBroadcastUtil.broadcastWar(WarIcon.CRYSTAL, net.kyori.adventure.text.Component.translatable("factions.war.carrier.destroyed", net.kyori.adventure.text.Component.text(region.getName())));
            return;
        }
        region.getRegionalWarTracker().addCrystalCarrier(killer.getPlayer());
    }

    private @Nullable FPlayer getAttacker(DamageSource source) {
        if (region == null || !(source.getEntity() instanceof Player player)) {
            return null;
        }
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer((org.bukkit.entity.Player) player.getBukkitEntity());
        return fPlayer == null || fPlayer.getWarAlliance() == null ? null : fPlayer;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    public int getHomeChunkX() {
        return homeChunkX;
    }

    public int getHomeChunkZ() {
        return homeChunkZ;
    }

    /* Players with a charge */

    /** Whoever carries a charge is fast and easy to see, but cannot fight. */
    public static void giveCharge(@NotNull org.bukkit.entity.Player player, @Nullable Alliance alliance) {
        player.setGlowing(true);
        player.getAttribute(Attribute.MOVEMENT_SPEED).addTransientModifier(BUFF);
        for (Attribute attribute : List.of(Attribute.ATTACK_DAMAGE, Attribute.ADVANTAGE_PHYSICAL, Attribute.ADVANTAGE_MAGICAL)) {
            player.getAttribute(attribute).addTransientModifier(DEBUFF);
        }
        Color color = alliance == null ? Color.WHITE : Color.fromRGB(alliance.getColor().value());
        if (CrystalModel.isAvailable() && CrystalModel.giveCharge(player, color)) {
            return;
        }
        ItemStack crystal = new ItemStack(Material.END_CRYSTAL);
        crystal.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
        player.addPassenger(player.getWorld().spawn(player.getLocation().add(0, 1, 0), ItemDisplay.class, display -> {
            display.setPersistent(false);
            display.setItemStack(crystal);
        }));
    }

    public static void takeCharge(@NotNull org.bukkit.entity.Player player) {
        player.setGlowing(false);
        player.getAttribute(Attribute.MOVEMENT_SPEED).removeModifier(BUFF);
        for (Attribute attribute : List.of(Attribute.ATTACK_DAMAGE, Attribute.ADVANTAGE_PHYSICAL, Attribute.ADVANTAGE_MAGICAL)) {
            player.getAttribute(attribute).removeModifier(DEBUFF);
        }
        if (CrystalModel.isAvailable()) {
            CrystalModel.takeCharge(player);
        }
        for (org.bukkit.entity.Entity passenger : player.getPassengers()) {
            if (passenger instanceof ItemDisplay display && display.getItemStack().getType() == Material.END_CRYSTAL) {
                passenger.remove();
            }
        }
    }
}

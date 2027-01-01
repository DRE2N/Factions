package de.erethon.factions.loggedout;

import de.erethon.factions.Factions;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.Region;
import de.erethon.factions.war.War;
import de.erethon.hecate.Hecate;
import de.erethon.hecate.data.HCharacter;
import de.erethon.hecate.data.HPlayer;
import de.erethon.hecate.events.PlayerSelectedCharacterEvent;
import de.erethon.spellbook.api.SpellEffect;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemAttributeModifiers;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Who leaves the game where the war is fought stays there as a body for a while, and can be killed like the player.
 * <p>
 * The body only wears copies and drops nothing: a death in the war costs no items, so they stay with the saved
 * character all the time. A death waits in the database until the character is played again.
 */
public class LoggedOutPlayers implements Listener {

    private static final String STATE = "logged-out-deaths";
    private static final int CHECK_TICKS = 20;
    private static final EquipmentSlot[] VISIBLE_SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.FEET, EquipmentSlot.HAND, EquipmentSlot.OFF_HAND};

    private record Body(@NotNull Mannequin entity, @NotNull FPlayer fPlayer, @NotNull UUID character, long until) {
    }

    /** @param killer empty if it was not a player */
    private record Death(@NotNull String killer, long time) {
    }

    private final Factions plugin;
    /** By entity. */
    private final Map<UUID, Body> bodies = new HashMap<>();
    /** By character. */
    private final Map<UUID, Death> deaths = new HashMap<>();
    private @Nullable Player dying;
    private @Nullable BukkitTask task;

    public LoggedOutPlayers(@NotNull Factions plugin) {
        this.plugin = plugin;
        YamlConfiguration saved = plugin.getDatabaseManager().loadNamedState(STATE, new File(plugin.getDataFolder(), STATE + ".yml"));
        for (String key : saved.getKeys(false)) {
            ConfigurationSection death = saved.getConfigurationSection(key);
            if (death != null) {
                deaths.put(UUID.fromString(key), new Death(death.getString("killer", ""), death.getLong("time")));
            }
        }
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::removeOld, CHECK_TICKS, CHECK_TICKS);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
        }
        List.copyOf(bodies.values()).forEach(this::remove);
    }

    /** The player whose body this is, or null. */
    public @Nullable FPlayer getPlayerOf(@NotNull Entity entity) {
        if (bodies.isEmpty()) {
            return null;
        }
        Body body = bodies.get(entity.getUniqueId());
        return body == null ? null : body.fPlayer();
    }

    /** Whether a player dies right now because their body was killed. Whoever did it already got the credit. */
    public boolean isDyingLate(@NotNull Player player) {
        return dying == player;
    }

    /* Leaving */

    // Before Hecate ends the combat mode, clears all effects and gives up arena matches
    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        int seconds = plugin.getFConfig().getLoggedOutBodySeconds();
        boolean left = event.getReason() == PlayerQuitEvent.QuitReason.DISCONNECTED || event.getReason() == PlayerQuitEvent.QuitReason.TIMED_OUT;
        if (seconds <= 0 || !left || Bukkit.isStopping()) {
            return;
        }
        Player player = event.getPlayer();
        if (player.isDead() || player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR
                || plugin.getFConfig().isExcludedWorld(player.getWorld())) {
            return;
        }
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayerIfCached(player);
        Region region = fPlayer == null ? null : fPlayer.getCurrentRegion();
        if (!War.isFoughtOver(region) || region.getMode().isSafe()) {
            return;
        }
        Hecate hecate = Hecate.getInstance();
        HPlayer hPlayer = hecate.getDatabaseManager().getHPlayer(player);
        HCharacter character = hPlayer == null || hPlayer.isInCharacterLobby() ? null : hPlayer.getSelectedCharacter();
        if (character == null || !character.shouldSaveInventory() || hecate.getArenaManager().isInMatch(player.getUniqueId())) {
            return;
        }
        leaveBody(player, fPlayer, character.getCharacterID(), System.currentTimeMillis() + seconds * 1000L);
    }

    private void leaveBody(Player player, FPlayer fPlayer, UUID character, long until) {
        // What hurts the player goes on hurting the body. Hecate would clear it from the player in a moment anyway.
        List<SpellEffect> harmful = new ArrayList<>();
        for (SpellEffect effect : new ArrayList<>(player.getEffects())) {
            if (!effect.data.isPositive() && !effect.data.isControl()) {
                harmful.add(effect);
                player.getEffects().remove(effect);
                effect.onRemove();
            }
        }
        Mannequin entity = player.getWorld().spawn(player.getLocation(), Mannequin.class, mannequin -> {
            mannequin.setPersistent(false);
            mannequin.setSilent(true);
            mannequin.setCollidable(false);
            mannequin.setDescription(null);
            mannequin.setProfile(ResolvableProfile.resolvableProfile(player.getPlayerProfile()));
            mannequin.customName(player.teamDisplayName());
            for (EquipmentSlot slot : VISIBLE_SLOTS) {
                mannequin.getEquipment().setItem(slot, withoutAttributes(player.getInventory().getItem(slot)));
            }
            for (Attribute attribute : Registry.ATTRIBUTE) {
                AttributeInstance own = player.getAttribute(attribute);
                AttributeInstance copy = mannequin.getAttribute(attribute);
                if (own != null && copy != null) {
                    copy.setBaseValue(own.getValue());
                }
            }
            AttributeInstance maxHealth = mannequin.getAttribute(Attribute.MAX_HEALTH);
            mannequin.setHealth(Math.min(player.getHealth(), maxHealth == null ? player.getHealth() : maxHealth.getValue()));
        });
        if (!entity.isValid()) {
            return;
        }
        bodies.put(entity.getUniqueId(), new Body(entity, fPlayer, character, until));
        if (fPlayer.getAlliance() != null) {
            plugin.setTeamOfMob(entity, fPlayer.getAlliance());
        }
        for (SpellEffect effect : harmful) {
            if (effect.getCaster() != null && effect.getTicksLeft() > 0) {
                entity.addEffect(effect.getCaster(), effect.data, effect.getTicksLeft(), Math.max(1, effect.getStacks()));
            }
        }
    }

    /** The values of the items are already part of what the player had. */
    private static ItemStack withoutAttributes(ItemStack item) {
        ItemStack copy = item.clone();
        if (!copy.isEmpty()) {
            copy.setData(DataComponentTypes.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.itemAttributes().build());
        }
        return copy;
    }

    private void removeOld() {
        long now = System.currentTimeMillis();
        for (Body body : List.copyOf(bodies.values())) {
            // No longer valid: the chunk was unloaded, so nobody is around
            if (now >= body.until() || !body.entity().isValid()
                    || !War.isFoughtOver(plugin.getRegionManager().getRegionByLocation(body.entity().getLocation()))) {
                remove(body);
            }
        }
    }

    private void remove(Body body) {
        bodies.remove(body.entity().getUniqueId());
        plugin.setTeamOfMob(body.entity(), null);
        body.entity().remove();
    }

    /* Fighting. Which players may do it is up to PlayerCombatRule. */

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (getPlayerOf(event.getEntity()) != null && !(event.getDamageSource().getCausingEntity() instanceof Player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBodyDeath(EntityDeathEvent event) {
        Body body = bodies.remove(event.getEntity().getUniqueId());
        if (body == null) {
            return;
        }
        event.getDrops().clear();
        event.setDroppedExp(0);
        plugin.setTeamOfMob(body.entity(), null);
        // First the death itself, so that it counts whatever happens with the score
        Player killer = event.getEntity().getKiller();
        deaths.put(body.character(), new Death(killer == null ? "" : killer.getName(), System.currentTimeMillis()));
        saveDeaths();
        Region region = plugin.getRegionManager().getRegionByLocation(body.entity().getLocation());
        plugin.getWarListener().creditKill(body.entity(), body.fPlayer(), region);
        body.fPlayer().saveUser();
    }

    /* Coming back */

    @EventHandler
    public void onSelectCharacter(PlayerSelectedCharacterEvent event) {
        Player player = event.getPlayer();
        UUID character = event.getCharacter().getCharacterID();
        for (Body body : List.copyOf(bodies.values())) {
            if (body.character().equals(character)) {
                resume(player, body);
            }
        }
        if (deaths.containsKey(character)) {
            // The character is complete only after everyone has heard of it
            Bukkit.getScheduler().runTask(plugin, () -> dieLate(player, character));
        }
    }

    private void resume(Player player, Body body) {
        Mannequin entity = body.entity();
        AttributeInstance bodyMaximum = entity.getAttribute(Attribute.MAX_HEALTH);
        AttributeInstance maximum = player.getAttribute(Attribute.MAX_HEALTH);
        double share = bodyMaximum == null ? 1 : entity.getHealth() / bodyMaximum.getValue();
        remove(body);
        if (maximum != null && !player.isDead()) {
            player.setHealth(Math.clamp(share * maximum.getValue(), Math.min(1, maximum.getValue()), maximum.getValue()));
        }
    }

    private void dieLate(Player player, UUID character) {
        HCharacter current = player.isOnline() ? Hecate.getInstance().getDatabaseManager().getCurrentCharacter(player) : null;
        if (current == null || !current.getCharacterID().equals(character) || player.isDead() || !deaths.containsKey(character)) {
            return;
        }
        dying = player;
        try {
            player.setHealth(0);
        } finally {
            dying = null;
        }
        if (player.isDead()) {
            deaths.remove(character);
            saveDeaths();
        }
    }

    // Before Hecate shows the message to the player
    @EventHandler(priority = EventPriority.LOWEST)
    public void onLateDeath(PlayerDeathEvent event) {
        if (!isDyingLate(event.getPlayer())) {
            return;
        }
        HCharacter character = Hecate.getInstance().getDatabaseManager().getCurrentCharacter(event.getPlayer());
        Death death = character == null ? null : deaths.get(character.getCharacterID());
        if (death != null && !death.killer().isEmpty()) {
            event.deathMessage(FMessage.WAR_LOGGED_OUT_KILLED.message(death.killer()));
        }
    }

    private void saveDeaths() {
        YamlConfiguration saved = new YamlConfiguration();
        deaths.forEach((character, death) -> {
            saved.set(character + ".killer", death.killer());
            saved.set(character + ".time", death.time());
        });
        plugin.getDatabaseManager().saveNamedState(STATE, saved);
    }
}

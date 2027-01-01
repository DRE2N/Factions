package de.erethon.factions.player;

import de.erethon.aergia.ui.UIComponent;
import de.erethon.bedrock.command.ECommand;
import de.erethon.factions.Factions;
import de.erethon.factions.command.logic.FCommandCache;
import de.erethon.factions.event.FPlayerCrossRegionEvent;
import de.erethon.factions.integration.UIFactionsListener;
import de.erethon.factions.region.PvERegion;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionType;
import de.erethon.hecate.Hecate;
import de.erethon.hecate.data.HCharacter;
import net.kyori.adventure.text.Component;
import net.minecraft.world.damagesource.CombatEntry;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.command.Command;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * @author Fyreum
 */
public class FPlayerListener implements Listener {

    private static final int SCALED_PVP_LEVEL = 20;

    final Factions plugin = Factions.get();
    final Hecate hecate = Hecate.getInstance();

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!event.hasChangedBlock()) {
            return;
        }
        Player player = event.getPlayer();
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayerIfCached(player);
        if (fPlayer == null) {
            return;
        }
        fPlayer.getAutomatedChunkManager().handle(event.getTo().getChunk());
        if (!updateLastRegion(fPlayer, event.getTo())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onLogout(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        questScaledLevels.remove(player.getUniqueId());
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayerIfCached(player);
        if (fPlayer == null) {
            return;
        }
        Region region = fPlayer.getLastRegion();
        // If the player is in a warzone, spawn a LoggedOutPlayer entity so that the player can be killed
        /*if (region != null && (region.getMode() == RegionMode.PVP || region.getMode() == RegionMode.PVPVE)) {
            CraftWorld world = (CraftWorld) region.getWorld();
            ServerLevel level = world.getHandle();
            LoggedOutPlayer loggedOutPlayer = new LoggedOutPlayer(level, player);
            level.addFreshEntity(loggedOutPlayer);
        }*/
    }

    @EventHandler
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayerIfCached(event.getPlayer());
        if (fPlayer == null) {
            return;
        }
        Region region = fPlayer.getCurrentRegion();
        if (region != null && (region.getType() == RegionType.WAR_ZONE || region.getType() == RegionType.CAPITAL)) {
            if (isDisabledInWarZone(event.getMessage())) {
                fPlayer.sendMessage(Component.translatable("factions.war.commandDisabled"));
                event.setCancelled(true);
            }
        }
    }

    /** A disabled command stays disabled under each of its names, with or without arguments behind it. */
    private boolean isDisabledInWarZone(String message) {
        String[] typed = commandWords(message);
        for (String disabled : plugin.getFConfig().getCommandsDisabledInWarZone()) {
            String[] words = commandWords(disabled);
            if (words.length == 0 || words.length > typed.length || !isSameCommand(typed[0], words[0])) {
                continue;
            }
            boolean same = true;
            for (int i = 1; i < words.length && same; i++) {
                same = typed[i].equalsIgnoreCase(words[i]) || i == 1 && isSameSubCommand(words[0], typed[1], words[1]);
            }
            if (same) {
                return true;
            }
        }
        return false;
    }

    private static String[] commandWords(String command) {
        String words = command.trim();
        if (words.startsWith("/")) {
            words = words.substring(1).trim();
        }
        return words.isEmpty() ? new String[0] : words.split("\\s+");
    }

    private static boolean isSameCommand(String typed, String disabled) {
        if (typed.equalsIgnoreCase(disabled)) {
            return true;
        }
        Command command = Bukkit.getCommandMap().getCommand(disabled.toLowerCase(java.util.Locale.ROOT));
        return command != null && command == Bukkit.getCommandMap().getCommand(typed.toLowerCase(java.util.Locale.ROOT));
    }

    /** Only this plugin's own subcommands have aliases that can be looked up here. */
    private boolean isSameSubCommand(String root, String typed, String disabled) {
        if (plugin.getCommandCache() == null || !isSameCommand(root, FCommandCache.LABEL)) {
            return false;
        }
        ECommand subCommand = plugin.getCommandCache().getCommand(disabled);
        return subCommand != null && subCommand.matches(typed);
    }

    @EventHandler
    private void onPlayerJoin(PlayerJoinEvent event) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayerIfCached(event.getPlayer());
        if (fPlayer == null) {
            return;
        }
        updateLastRegion(fPlayer, event.getPlayer().getLocation());
        plugin.ensureTeamForPlayer(event.getPlayer());
    }

    private boolean updateLastRegion(FPlayer fPlayer, Location to) {
        Region region = plugin.getRegionManager().getRegionByLocation(to);
        if (region == fPlayer.getLastRegion()) {
            updateRegionGameMode(fPlayer, region, region);
            return true;
        }
        Region oldRegion = fPlayer.getLastRegion();
        if (pushBackIfInPvP(fPlayer, region, oldRegion, to)) {
            return false;
        }
        fPlayer.setLastRegion(region);
        updateRegionGameMode(fPlayer, oldRegion, region);
        UIComponent component = fPlayer.getUIBossBar().getCenter().getById(UIFactionsListener.REGION_DISPLAY_ID);
        if (component != null) {
            component.resetDuration();
        }
        PlayerListDisplay.update(fPlayer.getPlayer());
        setScaledLevel(fPlayer.getPlayer(), region);
        if (oldRegion != null && oldRegion.getMode().isSafe()) {
            if (region != null && !region.getMode().isSafe()) {
                RegionTitle.enteredPvP(fPlayer.getPlayer());
            }
        } else if (region != null && region.getMode().isSafe()) {
            RegionTitle.enteredSafe(fPlayer.getPlayer());
        }
        new FPlayerCrossRegionEvent(fPlayer, oldRegion, region).callEvent();
        return true;
    }

    boolean pushBackIfInPvP(FPlayer fPlayer,Region newRegion, Region oldRegion, Location to) {
        if (newRegion == oldRegion) {
            return false;
        }
        if (newRegion == null || oldRegion == null) {
            return false;
        }
        if (newRegion.getMode().isSafe() && !oldRegion.getMode().isSafe()) {
            Player player = fPlayer.getPlayer();
            CraftPlayer craftPlayer = (CraftPlayer) player;
            net.minecraft.world.entity.player.Player nmsPlayer = craftPlayer.getHandle();
            if (nmsPlayer.combatTracker.getCombatDuration() > 0) {
                if (nmsPlayer.combatTracker.entries.isEmpty()) {
                    return false;
                }
                CombatEntry combatEntry = nmsPlayer.combatTracker.entries.getFirst();
                if (combatEntry != null && combatEntry.source().getEntity() instanceof Player) {
                    RegionTitle.cannotLeave(player);
                    player.playSound(player.getLocation(), Sound.ENTITY_WIND_CHARGE_THROW, SoundCategory.RECORDS, 0.8f, 0.7f);
                    return true;
                }
            }
        }
        return false;
    }

    private void updateRegionGameMode(FPlayer fPlayer, Region oldRegion, Region newRegion) {
        Player player = fPlayer.getPlayer();
        if (fPlayer.isBypassRaw() || player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        boolean shouldAdventure = shouldForceAdventure(fPlayer, newRegion);
        if (shouldAdventure && player.getGameMode() != GameMode.ADVENTURE) {
            player.setGameMode(GameMode.ADVENTURE);
            return;
        }
        if (!shouldAdventure && player.getGameMode() == GameMode.ADVENTURE) {
            player.setGameMode(GameMode.SURVIVAL);
        }
    }

    private boolean shouldForceAdventure(FPlayer fPlayer, Region region) {
        if (region == null) {
            return false;
        }
        if (region instanceof de.erethon.factions.region.WarRegion) {
            return !isBuildingCastle(fPlayer, region);
        }
        return !region.isClaimable();
    }

    private boolean isBuildingCastle(FPlayer fPlayer, Region region) {
        return region instanceof de.erethon.factions.region.WarRegion warRegion
                && warRegion.getStructuresAt(fPlayer.getPlayer().getLocation(), de.erethon.factions.war.structure.WarCastleStructure.class).stream()
                .anyMatch(castle -> castle.mayBuild(fPlayer));
    }

    private final java.util.Map<java.util.UUID, Integer> questScaledLevels = new java.util.HashMap<>();

    /**
     * Scales a player to a fixed level outside PvP regions, for scripted fights such as the prologue.
     * A level of 0 or less removes it again. It ends on logout.
     */
    public void setQuestScaledLevel(Player player, int level) {
        if (level > 0) {
            questScaledLevels.put(player.getUniqueId(), level);
        } else if (questScaledLevels.remove(player.getUniqueId()) == null) {
            return;
        }
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayerIfCached(player);
        setScaledLevel(player, fPlayer == null ? null : fPlayer.getLastRegion());
    }

    private int getScaledLevel(Region region, HCharacter character) {
        if (region != null && region.getMode().isPvPScaling()) {
            return SCALED_PVP_LEVEL;
        }
        Integer questLevel = questScaledLevels.get(character.getPlayer().getUniqueId());
        if (questLevel != null) {
            return questLevel;
        }
        if (region == null) {
            return -1;
        }
        int level = region instanceof PvERegion pve ? pve.fightingLevel(character.getLevel()) : character.getLevel();
        return level == character.getLevel() ? -1 : level;
    }

    private void setScaledLevel(Player player, Region region) {
        HCharacter character = hecate.getDatabaseManager().getCurrentCharacter(player);
        if (character == null) {
            return;
        }
        int scaledLevel = getScaledLevel(region, character);
        boolean pvp = region != null && region.getMode().isPvPScaling();
        if (pvp) {
            character.setScaledPvP(true, scaledLevel); // also opens every trait, so fights are equal
        } else {
            character.setScaledLevel(scaledLevel != -1, Math.max(1, scaledLevel));
        }
        de.erethon.factions.war.gear.GearNormalizer normalizer = plugin.getGearNormalizer();
        if (normalizer != null) {
            if (pvp != normalizer.isActive(player)) {
                normalizer.setActive(player, pvp);
            }
            boolean quest = questScaledLevels.containsKey(player.getUniqueId());
            normalizer.setRegionItemLevel(player, pvp || quest ? 0 : scaledLevel);
        }
    }


}

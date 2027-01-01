package de.erethon.factions.player;

import de.erethon.aergia.command.logic.ESender;
import de.erethon.aergia.ui.UIActionBar;
import de.erethon.aergia.ui.UIBossBar;
import de.erethon.aergia.ui.UIComponent;
import de.erethon.aergia.ui.UIUpdater;
import de.erethon.aergia.util.AergiaUtil;
import de.erethon.aergia.util.DynamicComponent;
import de.erethon.bedrock.chat.MessageUtil;
import de.erethon.bedrock.player.PlayerWrapper;
import de.erethon.bedrock.user.LoadableUser;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.entity.FEntity;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.poll.Poll;
import de.erethon.factions.region.AutomatedChunkManager;
import de.erethon.factions.region.LazyChunk;
import de.erethon.factions.region.Region;
import de.erethon.factions.integration.UIFactionsListener;
import de.erethon.factions.util.FLogger;
import de.erethon.factions.util.FPermissionUtil;
import de.erethon.factions.util.FUtil;
import de.erethon.factions.war.WarStats;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.permissions.PermissionAttachment;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Locale;
import java.util.UUID;

/**
 * @author Fyreum
 */
public class FPlayer implements FEntity, LoadableUser, PlayerWrapper, ESender {

    final Factions plugin = Factions.get();

    private final UUID uuid;
    private Player player;
    /* Data */
    private final YamlConfiguration config = new YamlConfiguration();
    private @Nullable String savedState;
    private Alliance alliance;
    private Faction faction;
    private String lastName = "";
    private String title = "";
    private boolean bypass = false;
    private long lastAllianceJoinDate;
    private long firstAllianceJoinDate;
    private long recruitUntil;
    private boolean recruitGranted;
    private long lastFactionJoinDate;
    private WarStats warStats;
    private long warSupplyDay = -1;
    private int warSupplyGiven;
    private volatile long restedUntil;
    private volatile @Nullable String restingWith;
    private long restedExperience;
    private @Nullable String chosenResident;
    private final List<String> joinAnswers = new java.util.ArrayList<>();
    private final Set<String> rescuedResidents = new java.util.LinkedHashSet<>();
    private int trackSeason;
    private final java.util.Map<de.erethon.factions.war.campaign.WarTrack, Integer> trackPoints = new java.util.EnumMap<>(de.erethon.factions.war.campaign.WarTrack.class);
    /* Functionality */
    private final AutomatedChunkManager automatedChunkManager = new AutomatedChunkManager(this);
    private Region lastRegion;
    private PermissionAttachment permissionAttachment;

    public FPlayer(@NotNull UUID uuid) {
        this.uuid = uuid;
        this.player = Bukkit.getPlayer(uuid);
        if (player != null && plugin.getRegionManager().getRegionByPlayer(player) != null) {
            this.lastRegion = plugin.getRegionManager().getRegionByPlayer(player);
        }
        load();
    }

    public FPlayer(@NotNull Player player) {
        this.player = player;
        this.uuid = player.getUniqueId();
        this.lastName = player.getName();
        if (plugin.getRegionManager().getRegionByPlayer(player) != null) {
            this.lastRegion = plugin.getRegionManager().getRegionByPlayer(player);
        }
        load();
    }

    private void load() {
        savedState = plugin.getFPlayerCache() == null ? null : plugin.getFPlayerCache().takePreloaded(uuid);
        if (savedState == null) {
            savedState = plugin.getDatabaseManager().loadPlayerState(uuid).orElse(null);
        }
        File oldFile = Factions.getPlayerFile(uuid);
        try {
            if (savedState != null) {
                config.loadFromString(savedState);
            } else if (oldFile.isFile()) {
                config.load(oldFile); // From before the database
            }
        } catch (Exception e) {
            FLogger.ERROR.log("Failed to load the state of player '" + uuid + "': " + e.getMessage());
        }
        alliance = plugin.getAllianceCache().getById(config.getInt("alliance", -1));
        faction = plugin.getFactionCache().getById(config.getInt("faction", -1));
        lastName = config.getString("lastName", lastName);
        title = config.getString("title", title);
        bypass = config.getBoolean("bypass", bypass);
        lastAllianceJoinDate = config.getLong("lastAllianceJoinDate", lastAllianceJoinDate);
        firstAllianceJoinDate = config.getLong("firstAllianceJoinDate", firstAllianceJoinDate);
        recruitUntil = config.getLong("recruit.until", recruitUntil);
        recruitGranted = config.getBoolean("recruit.granted", recruitGranted);
        lastFactionJoinDate = config.getLong("lastFactionJoinDate", lastFactionJoinDate);
        warStats = new WarStats(config.getConfigurationSection("warStats"));
        warSupplyDay = config.getLong("warSupplyDay", -1);
        warSupplyGiven = config.getInt("warSupplyGiven", 0);
        restedUntil = config.getLong("home.restedUntil", 0);
        restingWith = config.getString("home.restingWith");
        setRestedExperience(config.getLong("home.restedExperience", 0));
        chosenResident = config.getString("home.chosenResident");
        joinAnswers.clear();
        joinAnswers.addAll(config.getStringList("joinAnswers"));
        rescuedResidents.clear();
        rescuedResidents.addAll(config.getStringList("home.rescued"));
        trackSeason = config.getInt("warTracks.season", 0);
        trackPoints.clear();
        for (de.erethon.factions.war.campaign.WarTrack track : de.erethon.factions.war.campaign.WarTrack.values()) {
            int points = config.getInt("warTracks." + track.key(), 0);
            if (points > 0) {
                trackPoints.put(track, points);
            }
        }
        if (savedState == null) {
            saveUser();
        }
    }

    /* LoadableUser methods */

    @Override
    public void onJoin(PlayerJoinEvent event) {
        lastName = event.getPlayer().getName();
        updateDisplayNames();
        if (hasFaction()) {
            PermissionAttachment attachment = player.addAttachment(plugin);
            for (String perm : faction.getAdditionalMemberPermissions()) {
                attachment.setPermission(perm, true);
            }
        }
    }

    @Override
    public void onQuit(PlayerQuitEvent event) {
        bypass = isBypassRaw();
        if (hasFaction()) {
            if (permissionAttachment != null) {
                player.removeAttachment(permissionAttachment);
            }
        }
    }

    @Override
    public void updatePlayer(Player player) {
        this.player = player;
    }

    /** Takes over the current state on the calling thread. It is written in the background. */
    @Override
    public synchronized void saveUser() {
        FLogger.PLAYER.detail("Saving player '" + uuid + "' (" + lastName + ")");
        write(serialize());
    }

    /** Like {@link #saveUser()}, but leaves the row alone if nothing changed for a player who was only looked up while they were offline. */
    synchronized void saveIfUsed() {
        String state = serialize();
        // The row also tells when a player was last here, see AlliancePopulation.
        if (player != null || !state.equals(savedState)) {
            write(state);
        }
    }

    private void write(String state) {
        savedState = state;
        plugin.getDatabaseManager().savePlayer(this, state);
    }

    private String serialize() {
        config.set("alliance", alliance == null ? null : alliance.getId());
        if (faction != null || !plugin.getFactionCache().isUnreadable(config.getInt("faction", -1))) {
            config.set("faction", faction == null ? null : faction.getId());
        }
        config.set("lastName", lastName);
        config.set("title", title);
        config.set("bypass", bypass);
        config.set("lastAllianceJoinDate", lastAllianceJoinDate);
        config.set("firstAllianceJoinDate", firstAllianceJoinDate);
        config.set("recruit.until", recruitUntil);
        config.set("recruit.granted", recruitGranted);
        config.set("lastFactionJoinDate", lastFactionJoinDate);
        config.set("warStats", warStats.serialize());
        config.set("warSupplyDay", warSupplyDay);
        config.set("warSupplyGiven", warSupplyGiven);
        config.set("home.restedUntil", restedUntil == 0 ? null : restedUntil);
        config.set("home.restingWith", restingWith);
        config.set("home.restedExperience", getRestedExperience() == 0 ? null : getRestedExperience());
        config.set("home.chosenResident", chosenResident);
        config.set("joinAnswers", joinAnswers.isEmpty() ? null : List.copyOf(joinAnswers));
        config.set("home.rescued", rescuedResidents.isEmpty() ? null : List.copyOf(rescuedResidents));
        config.set("warTracks.season", trackSeason);
        for (de.erethon.factions.war.campaign.WarTrack track : de.erethon.factions.war.campaign.WarTrack.values()) {
            config.set("warTracks." + track.key(), trackPoints.getOrDefault(track, 0));
        }
        return config.saveToString();
    }

    /* Message */

    public void sendMessage(@NotNull String msg) {
        if (isOnline()) {
            player.sendMessage(MessageUtil.parse(msg));
        }
    }

    public void sendMessage(@NotNull Component msg) {
        if (isOnline()) {
            player.sendMessage(msg);
        }
    }

    @Override
    public @NotNull Component asComponent(@NotNull FEntity viewer) {
        Component component = Component.text(getDisplayName());
        Component hoverMessage = getAllianceTag();
        Locale locale = viewer instanceof FPlayer other && other.getPlayer() != null ? other.getPlayer().locale() : Locale.US;
        String membership = getDisplayMembership(locale);
        if (hasFaction()) {
            membership = plugin.getFactionTitles().rank(faction, uuid, locale) + ", " + membership;
        }
        hoverMessage = hoverMessage.appendNewline().append(Component.text(membership, getRelation(viewer).getColor()));
        // TODO: Aergia RP char name
        hoverMessage = hoverMessage.appendNewline().append(Component.translatable("factions.general.clickHints.player"));
        component = component.hoverEvent(HoverEvent.showText(hoverMessage));
        return component;
    }

    @Override
    public @NotNull Iterable<? extends Audience> audiences() {
        return Collections.singleton(player);
    }

    /* Aergia */

    public void sendActionBarMessage(@NotNull Component msg) {
        if (isOnline() && getUIUpdater() != null) { // Aergia forgets players before their last damage ticks
            UIComponent infoComponent = getUIActionBar().getCenter().getById(UIFactionsListener.FACTIONS_INFO_ID);
            if (infoComponent == null) {
                return;
            }
            infoComponent.setComponent(p -> msg);
            infoComponent.resetDuration();
        }
    }

    public void updateOrSendActionBarCenter(@NotNull String id, @NotNull DynamicComponent component, long ticks) {
        UIComponent sent = getUIActionBar().getCenter().getById(id);
        if (sent != null) {
            sent.setComponent(component);
        } else {
            sent = UIComponent.reactivatable(component, ticks, id);
            getUIActionBar().getCenter().add(sent);
        }
        sent.setRemainingDuration(ticks);
    }

    public UIUpdater getUIUpdater() {
        return AergiaUtil.getUIUpdater(player);
    }

    public UIActionBar getUIActionBar() {
        return getUIUpdater().getActionBar();
    }

    public UIBossBar getUIBossBar() {
        return getUIUpdater().getBossBar();
    }

    @Override
    public CommandSender getCommandSender() {
        return player;
    }

    @Override
    public boolean isPlayer() {
        return true;
    }

    /* Permission stuff */

    public boolean isAdmin() {
        return hasFaction() && isAdminRaw();
    }

    public boolean isAdminRaw() {
        return faction.isAdmin(this);
    }

    public boolean isMod() {
        return hasFaction() && isModRaw();
    }

    public boolean isModRaw() {
        return faction.isMod(this);
    }

    public boolean isBypass() {
        return isOnline() ? isBypassRaw() : bypass;
    }

    public boolean isBypassRaw() {
        return FPermissionUtil.isBypass(player);
    }

    /* Getters */

    public @NotNull UUID getUniqueId() {
        return uuid;
    }

    public @Nullable Player getPlayer() {
        return player;
    }

    public @NotNull OfflinePlayer getOfflinePlayer() {
        return Bukkit.getOfflinePlayer(uuid);
    }

    public boolean isOnline() {
        return player != null;
    }

    /**
     * Books war supply this player brings to the war chest today against the daily cap.
     *
     * @return how much of the amount is still allowed today
     */
    public int takeWarSupplyAllowance(int amount, int dailyCap) {
        long today = LocalDate.now(FUtil.ZONE_ID).toEpochDay();
        if (warSupplyDay != today) {
            warSupplyDay = today;
            warSupplyGiven = 0;
        }
        int allowed = Math.max(0, Math.min(amount, dailyCap - warSupplyGiven));
        warSupplyGiven += allowed;
        return allowed;
    }

    /** Gives back an allowance that could not be used, for example because the chest was full. */
    public void refundWarSupplyAllowance(int amount) {
        warSupplyGiven = Math.max(0, warSupplyGiven - amount);
    }

    /** @return contribution track points in the given war season, 0 for points from an older season */
    public int getTrackPoints(@NotNull de.erethon.factions.war.campaign.WarTrack track, int season) {
        return trackSeason == season ? trackPoints.getOrDefault(track, 0) : 0;
    }

    public void addTrackPoints(@NotNull de.erethon.factions.war.campaign.WarTrack track, int points, int season) {
        if (trackSeason != season) {
            trackSeason = season;
            trackPoints.clear();
        }
        trackPoints.merge(track, points, Integer::sum);
    }

    @Override
    public @Nullable Alliance getAlliance() {
        return alliance;
    }

    /** The alliance this player fights for in war regions: the hiring alliance while under a mercenary contract. */
    public @Nullable Alliance getWarAlliance() {
        de.erethon.factions.war.landsturm.Mercenaries mercenaries = plugin.getMercenaries();
        return mercenaries != null ? mercenaries.getWarAlliance(this) : alliance;
    }

    public boolean setAlliance(@Nullable Alliance alliance) {
        if (alliance != this.alliance && faction != null) {
            return false;
        }
        this.alliance = alliance;
        updateDisplayNames();
        saveUser();
        return true;
    }

    public @NotNull Component getAllianceTag() {
        return alliance == null ?
                FMessage.GENERAL_NONE.message().color(NamedTextColor.GRAY) :
                alliance.getColoredName();
    }

    public @NotNull TextColor getAllianceColor() {
        return alliance == null ? NamedTextColor.GRAY : alliance.getColor();
    }

    @Override
    public @Nullable Faction getFaction() {
        return faction;
    }

    public void setFaction(@Nullable Faction faction) {
        this.faction = faction;
        updateDisplayNames();
        saveUser();
        if (faction != null && plugin.getRecruitmentService() != null) {
            plugin.getRecruitmentService().withdrawAll(uuid);
        }
    }

    /** Remembers an answer to a join request until the player is back online. */
    public void addJoinAnswer(@NotNull String answer) {
        joinAnswers.add(answer);
        saveUser();
    }

    /** The answers the player has not seen yet. Asking for them marks them as seen. */
    public @NotNull List<String> takeJoinAnswers() {
        if (joinAnswers.isEmpty()) return List.of();
        List<String> answers = List.copyOf(joinAnswers);
        joinAnswers.clear();
        saveUser();
        return answers;
    }

    public @NotNull Component getFactionTag() {
        return (faction == null ? FMessage.GENERAL_LONER.message() : Component.text(faction.getName()))
                .color(alliance == null ? NamedTextColor.GRAY : alliance.getColor());
    }

    @Override
    public String getName() {
        return lastName;
    }

    public @NotNull String getLastName() {
        return lastName;
    }

    public @NotNull String getDisplayName() {
        return hasFaction() ? (isAdminRaw() ? "**" : isModRaw() ? "*" : "") + lastName : lastName;
    }

    public void updateDisplayNames() {
        if (!isOnline()) {
            return;
        }
        Component displayName = Component.text()
                .content("[" + getDisplayMembership() + "] ")
                .color(hasAlliance() ? alliance.getColor() : NamedTextColor.GRAY)
                .append(Component.text(lastName).color(NamedTextColor.GRAY))
                .build();
        player.displayName(displayName);
        player.playerListName(displayName);
    }

    public void setLastName(@NotNull String lastName) {
        this.lastName = lastName;
        saveUser();
    }

    public @NotNull String getTitle() {
        return title;
    }

    public void setTitle(@Nullable String title) {
        this.title = title == null ? "" : title;
        saveUser();
    }

    public long getLastAllianceJoinDate() {
        return lastAllianceJoinDate;
    }

    public void setLastAllianceJoinDate(long lastAllianceJoinDate) {
        this.lastAllianceJoinDate = lastAllianceJoinDate;
        saveUser();
    }

    /** When the player joined an alliance for the first time; 0 for players from before join balancing. */
    public long getFirstAllianceJoinDate() {
        return firstAllianceJoinDate;
    }

    public void setFirstAllianceJoinDate(long firstAllianceJoinDate) {
        this.firstAllianceJoinDate = firstAllianceJoinDate;
    }

    /** Whether the recruit bonus for joining the smallest alliance is still running. */
    public boolean isRecruit() {
        return recruitUntil > System.currentTimeMillis();
    }

    public long getRecruitUntil() {
        return recruitUntil;
    }

    public void setRecruitUntil(long recruitUntil) {
        this.recruitUntil = recruitUntil;
    }

    /* Resting and residents */

    public boolean isRested() {
        return restedUntil > System.currentTimeMillis();
    }

    public long getRestedUntil() {
        return restedUntil;
    }

    /** The resident who helped with the last rest, if any. */
    public @Nullable String getRestingWith() {
        return restingWith;
    }

    public void rest(long until, @Nullable String resident) {
        restingWith = resident;
        restedUntil = until;
    }

    /** How much of the experience the player earns next is boosted. Unlike the other effects of a rest it does not run out with time. */
    public synchronized long getRestedExperience() {
        return restedExperience;
    }

    public synchronized void setRestedExperience(long experience) {
        restedExperience = Math.max(0, experience);
    }

    /** Uses up boosted experience, from any thread. @return how much of the earned experience is boosted */
    public synchronized long useRestedExperience(long earned) {
        long used = Math.clamp(earned, 0, restedExperience);
        restedExperience -= used;
        return used;
    }

    /** The resident the player wants to help with their rests. */
    public @Nullable String getChosenResident() {
        return chosenResident;
    }

    public void setChosenResident(@Nullable String resident) {
        chosenResident = resident;
    }

    public @NotNull Set<String> getRescuedResidents() {
        return java.util.Collections.unmodifiableSet(rescuedResidents);
    }

    public boolean addRescuedResident(@NotNull String resident) {
        boolean added = rescuedResidents.add(resident);
        if (added) saveUser();
        return added;
    }

    public boolean removeRescuedResident(@NotNull String resident) {
        boolean removed = rescuedResidents.remove(resident);
        if (removed) saveUser();
        return removed;
    }

    /** Whether the one-time recruit reward was already handed out. */
    public boolean isRecruitGranted() {
        return recruitGranted;
    }

    public void setRecruitGranted(boolean recruitGranted) {
        this.recruitGranted = recruitGranted;
    }

    /** Whether the player has ever joined or founded a faction. Until then they may switch alliances as they like. */
    public boolean hasSwornOath() {
        return faction != null || lastFactionJoinDate > 0;
    }

    public long getLastFactionJoinDate() {
        return lastFactionJoinDate;
    }

    public void setLastFactionJoinDate(long lastFactionJoinDate) {
        this.lastFactionJoinDate = lastFactionJoinDate;
        saveUser();
    }

    public @NotNull WarStats getWarStats() {
        return warStats;
    }

    public @NotNull AutomatedChunkManager getAutomatedChunkManager() {
        return automatedChunkManager;
    }

    public @Nullable Region getLastRegion() {
        return lastRegion;
    }

    public void setLastRegion(@Nullable Region lastRegion) {
        this.lastRegion = lastRegion;
    }

    /**
     * Returns the region the player is currently located in, or null.
     *
     * @return the region the player is currently located in, or null
     * @throws NullPointerException if the player is not online
     */
    public @Nullable Region getCurrentRegion() {
        return plugin.getRegionManager().getRegionByPlayer(player);
    }

    public @NotNull String getDisplayRegion() {
        return lastRegion == null ? FMessage.GENERAL_WILDERNESS.getMessage() : lastRegion.getName(true);
    }

    public @NotNull String getDisplayRegionWithOwner() {
        return getDisplayRegionWithOwner(null);
    }

    /** @param locale the language of the reader, null for that of the server */
    public @NotNull String getDisplayRegionWithOwner(@Nullable Locale locale) {
        return lastRegion == null ? (locale == null ? FMessage.GENERAL_WILDERNESS.getMessage() : FMessage.GENERAL_WILDERNESS.plain(locale)) :
                lastRegion.hasFaction() ? lastRegion.getName(true) + " (" + lastRegion.getFaction().getName(true) + ")" : lastRegion.getName(true);
    }

    public @NotNull LazyChunk getCurrentChunk() {
        return new LazyChunk(player.getLocation().getChunk());
    }

    public @NotNull Map<String, Poll<?>> getParticipativePolls() {
        Map<String, Poll<?>> polls = new HashMap<>();
        if (alliance != null) {
            polls.putAll(alliance.getPollsFor(this));
        }
        if (faction != null) {
            polls.putAll(faction.getPollsFor(this));
        }
        return polls;
    }

    public @NotNull PermissionAttachment getPermissionAttachment() {
        if (permissionAttachment == null) {
            permissionAttachment = player.addAttachment(plugin);
        }
        return permissionAttachment;
    }

    public void removePermissionAttachment() {
        if (permissionAttachment != null) {
            player.removeAttachment(permissionAttachment);
            permissionAttachment = null;
        }
    }

    /* Object methods */

    @Override
    public int hashCode() {
        return uuid.hashCode();
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof FPlayer other)) return false;
        return uuid.equals(other.getUniqueId());
    }
}

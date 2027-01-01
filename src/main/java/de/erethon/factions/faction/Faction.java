package de.erethon.factions.faction;

import de.erethon.factions.war.hud.WarIcon;
import de.erethon.hecate.hint.Hint;
import de.erethon.hecate.hint.Hints;
import de.erethon.aergia.util.BroadcastUtil;
import de.erethon.bedrock.player.PlayerCollection;
import de.erethon.bedrock.chat.MessageUtil;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.building.BuildSite;
import de.erethon.factions.building.Building;
import de.erethon.factions.building.BuildingEffect;
import de.erethon.factions.building.attributes.FactionAttribute;
import de.erethon.factions.building.attributes.FactionStatAttribute;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.data.db.FDatabaseManager;
import de.erethon.factions.data.db.dao.FStateDao;
import de.erethon.factions.economy.FAccount;
import de.erethon.factions.economy.FAccountDummy;
import de.erethon.factions.economy.FAccountImpl;
import de.erethon.factions.economy.FEconomy;
import de.erethon.factions.economy.FStorage;
import de.erethon.factions.economy.FactionLevel;
import de.erethon.factions.economy.population.PopulationLevel;
import de.erethon.factions.economy.population.entities.Councillor;
import de.erethon.factions.entity.FEntity;
import de.erethon.factions.entity.FLegalEntity;
import de.erethon.factions.entity.ShortableNamed;
import de.erethon.factions.event.FPlayerFactionLeaveEvent;
import de.erethon.factions.event.FactionDisbandEvent;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.policy.FPolicy;
import de.erethon.factions.poll.Poll;
import de.erethon.factions.poll.PollContainer;
import de.erethon.factions.region.ClaimableRegion;
import de.erethon.factions.region.LazyChunk;
import de.erethon.factions.recruitment.Recruitment;
import de.erethon.factions.region.Region;
import de.erethon.factions.util.FBroadcastUtil;
import de.erethon.factions.util.FException;
import de.erethon.factions.util.FLogger;
import de.erethon.factions.util.FPermissionUtil;
import de.erethon.factions.util.FUtil;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BannerMeta;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Locale;
import java.util.UUID;

/**
 * @author Fyreum
 */
public class Faction extends FLegalEntity implements ShortableNamed, PollContainer {

    /* Persistent */
    private Alliance alliance;
    private UUID admin;
    private PlayerCollection mods;
    private PlayerCollection members;
    private final Set<Region> regions = new HashSet<>();
    private ClaimableRegion coreRegion;
    private Region occupiedRegion;
    private Location fHome;
    private double currentTaxDebt = 0;
    private ItemStack flag;
    private String shortName;
    private String longName;
    private boolean open = false;
    private final Set<Faction> authorisedBuilders = new HashSet<>();
    private final Set<Faction> adjacentFactions = new HashSet<>();
    private final Set<BuildSite> buildSites = new HashSet<>();
    private final List<String> unloadedBuildSites = new ArrayList<>(); // Kept, so that a failed load doesn't lose them
    private final Map<String, Poll<?>> polls = new HashMap<>();
    private final Map<PopulationLevel, Integer> population = new HashMap<>();
    private FStorage fStorage;
    private FactionLevel level = FactionLevel.HAMLET;
    private long discordTextChannelId = -1;
    private long discordVoiceChannelId = -1;
    private long discordRoleId = -1;
    /* Temporary */
    private final Set<BuildingEffect> buildingEffects = new HashSet<>();
    private final Set<BuildingEffect> tickingBuildingEffects = new HashSet<>();
    private final Set<String> additionalMemberPermissions = new HashSet<>();
    private FAccount fAccount;
    private FEconomy fEconomy;
    private final Set<FPlayer> invitedPlayers = new HashSet<>();
    private final Map<PopulationLevel, Double> populationHappiness = new HashMap<>();
    private double unrestLevel = 0;
    private boolean ongoingRevolt = false;
    private String charter;
    private long charterChangedAt;
    private final Recruitment recruitment = new Recruitment();
    private final de.erethon.factions.war.logistics.MusterOrder musterOrder = new de.erethon.factions.war.logistics.MusterOrder();

    protected Faction(@NotNull FPlayer admin, @NotNull ClaimableRegion coreRegion, int id, String name, String description) {
        super(new File(Factions.FACTIONS, id + ".yml"), id, name, description);
        this.alliance = admin.getAlliance();
        this.admin = admin.getUniqueId();
        this.mods = new PlayerCollection();
        this.members = new PlayerCollection();
        this.members.add(admin);
        this.regions.add(coreRegion);
        this.coreRegion = coreRegion;
        this.coreRegion.setOwner(this);
        if (plugin.getTownRuins() != null) {
            plugin.getTownRuins().claimed(coreRegion);
        }
        this.fHome = admin.getPlayer().getLocation();
        this.fAccount = plugin.hasEconomyProvider() ? new FAccountImpl(this) : FAccountDummy.INSTANCE;
        ensureEconomyAccount();
        this.fStorage = new FStorage(this);
        this.fEconomy = new FEconomy(this, fStorage);
        this.alliance.addFaction(this);
        saveData();
        spawnNPC(); // Spawn the councillor NPC
    }

    protected Faction(@NotNull File file) throws NumberFormatException {
        super(file);
    }

    protected Faction(@NotNull FStateDao.EntityState row) {
        super(new File(Factions.FACTIONS, row.id() + ".yml"), row.id(), row.uuid(), row.name(), row.description());
        try {
            config.loadFromString(row.state());
        } catch (InvalidConfigurationException e) {
            throw new IllegalArgumentException("its state is not valid YAML: " + e.getMessage(), e);
        }
        if (config.getKeys(false).isEmpty()) {
            throw new IllegalArgumentException("its state is empty");
        }
    }

    @Override
    protected void addDefaultAttributes() {
        super.addDefaultAttributes();
        FLogger.FACTION.detail("Adding default attributes to faction '" + name + "'...");
        attributes.put("max_players", new FactionStatAttribute(5));
        attributes.put("housing_peasant", new FactionStatAttribute(10));
        attributes.put("housing_citizen", new FactionStatAttribute(0));
        attributes.put("housing_patrician", new FactionStatAttribute(0));
        attributes.put("housing_noblemen", new FactionStatAttribute(0));
        attributes.put("happiness_bonus_peasant", new FactionStatAttribute(0.0));
        attributes.put("happiness_bonus_citizen", new FactionStatAttribute(0.0));
        attributes.put("happiness_bonus_patrician", new FactionStatAttribute(0.0));
        attributes.put("happiness_bonus_noblemen", new FactionStatAttribute(0.0));
        attributes.put("unrest_multiplier", new FactionStatAttribute(1.0));
    }

    /* Member handling */

    public void invitePlayer(@NotNull FPlayer fPlayer) {
        invitedPlayers.add(fPlayer);
        Component message = FMessage.FACTION_INVITE_MESSAGE.message(name);
        Component accept = FMessage.FACTION_INVITE_ACCEPT.message()
                .clickEvent(ClickEvent.runCommand("/f join " + id))
                .hoverEvent(HoverEvent.showText(FMessage.FACTION_INVITE_ACCEPT_HOVER.message()));
        Component decline = FMessage.FACTION_INVITE_DECLINE.message()
                .clickEvent(ClickEvent.runCommand("/f decline " + id))
                .hoverEvent(HoverEvent.showText(FMessage.FACTION_INVITE_DECLINE_HOVER.message()));
        fPlayer.sendMessage(message);
        fPlayer.sendMessage(accept.append(Component.space()).append(decline));
    }

    public void playerJoin(@NotNull FPlayer fPlayer) {
        FException.throwIf(isMember(fPlayer), "The player '" + fPlayer.getLastName() + "' is already a member of the faction '" + name + "'",
                FMessage.ERROR_TARGET_IS_ALREADY_IN_THIS_FACTION, fPlayer.getLastName(), name);

        if (!fPlayer.isBypass()) {
            FException.throwIf(members.size() >= getMaxMembers(), "The faction '" + name + "' is already full",
                    FMessage.ERROR_FACTION_IS_FULL, name, String.valueOf(getMaxMembers()));
        }

        FLogger.FACTION.log("Processing '" + fPlayer.getUniqueId() + "' joining faction '" + name + "'...");
        invitedPlayers.remove(fPlayer);
        members.add(fPlayer);
        fPlayer.setFaction(this);
        fPlayer.setLastFactionJoinDate(System.currentTimeMillis());
        saveData();
        fPlayer.saveUser();
        sendMessage(FMessage.FACTION_INFO_PLAYER_JOINED.message(fPlayer.getLastName()));

        for (BuildSite buildSite : buildSites) {
            buildSite.onFactionJoin(fPlayer);
        }
        for (String perm : additionalMemberPermissions) {
            if (fPlayer.isOnline()) fPlayer.getPermissionAttachment().setPermission(perm, true);
        }
        if (fPlayer.isOnline()) Hints.show(fPlayer.getPlayer(), Hint.FACTION);
    }

    public void playerLeave(@NotNull FPlayer fPlayer, @NotNull FPlayerFactionLeaveEvent.Reason reason) {
        FException.throwIf(!isMember(fPlayer), "The player '" + fPlayer.getLastName() + "' is no member of the faction '" + name + "'",
                FMessage.ERROR_TARGET_IS_NOT_IN_THIS_FACTION, fPlayer.getLastName(), name);
        FLogger.FACTION.log("Processing '" + fPlayer.getUniqueId() + "' leaving faction '" + name + "' (reason: " + reason + ")...");
        members.remove(fPlayer);
        mods.remove(fPlayer);
        fPlayer.setFaction(null);
        saveData();
        fPlayer.saveUser();
        FPlayerFactionLeaveEvent event = new FPlayerFactionLeaveEvent(this, fPlayer, reason);
        event.callEvent();
        sendMessage(event.getMessage());
        fPlayer.removePermissionAttachment();

        if (isAdmin(fPlayer)) {
            if (members.isEmpty()) {
                if (fPlayer.isBypass()) {
                    FLogger.FACTION.log("Last player '" + fPlayer.getUniqueId() + "' left the faction '" + name + "' but has bypass permission. Faction will not be disbanded.");
                    return;
                }
                disband(FactionDisbandEvent.Reason.NO_MEMBERS_LEFT);
                return;
            }
            PlayerCollection possibleSuccessors = mods.isEmpty() ? members : mods;
            FPlayer successor = null;

            for (UUID uuid : possibleSuccessors) {
                FPlayer member = plugin.getFPlayerCache().getByUniqueId(uuid);
                if (member == null) {
                    continue;
                }
                if (successor == null || member.getLastFactionJoinDate() < successor.getLastFactionJoinDate()) {
                    successor = member;
                }
            }
            admin = successor.getUniqueId();
            saveData();
            BroadcastUtil.broadcast(FMessage.FACTION_INFO_NEW_ADMIN.message(successor.getLastName(), name));
        }
    }

    public @Nullable String getCharter() {
        return charter;
    }

    /** The poster on the faction boards and the requests to join. Save the faction after changing it. */
    public @NotNull Recruitment getRecruitment() {
        return recruitment;
    }

    public long getCharterChangedAt() {
        return charterChangedAt;
    }

    public void setCharter(@Nullable String charter) {
        this.charter = charter;
        this.charterChangedAt = System.currentTimeMillis();
        plugin.getTownCharters().sync(this);
        saveData();
    }

    /** Milliseconds since any member was last online; 0 while someone is online. */
    public long getInactiveMillis() {
        long latest = 0;
        for (UUID uuid : members) {
            if (Bukkit.getPlayer(uuid) != null) return 0;
            latest = Math.max(latest, plugin.getFPlayerCache().getLastSeen(uuid));
        }
        return latest == 0 ? 0 : System.currentTimeMillis() - latest;
    }

    public void disband(@NotNull FactionDisbandEvent.Reason reason) {
        FLogger.FACTION.log("Disbanding faction " + id + " (" + name + ") reason: " + reason.name() + "...");
        new FactionDisbandEvent(this, reason).callEvent();
        if (reason == FactionDisbandEvent.Reason.INACTIVE && plugin.getTownRuins() != null) {
            plugin.getTownRuins().record(this);
        }
        plugin.getFactionCache().removeFaction(this);
        // Without a capital there is no dispatcher, and the faction is already gone from cache and database here
        if (alliance != null && plugin.getWar() != null && plugin.getWar().getSupplyDispatcher() != null) {
            plugin.getWar().getSupplyDispatcher().collectDisbandedTown(this);
        }
        if (alliance != null) {
            alliance.removeFaction(this);
        }
        for (UUID uuid : members) {
            FPlayer member = plugin.getFPlayerCache().getByUniqueId(uuid);
            if (member == null) {
                continue;
            }
            member.setFaction(null);
        }
        admin = null;
        mods.clear();
        members.clear();
        for (Region region : regions) {
            if (region instanceof ClaimableRegion claimable) {
                claimable.setOwner(null);
            }
        }
        fAccount.setBalance(0, FEconomy.TAX_CURRENCY);
        BroadcastUtil.broadcast(FMessage.FACTION_INFO_DISBANDED.message(name));
    }

    private void updateMemberDisplayNames() {
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (Player online : members.getOnlinePlayers()) {
                FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(online);
                fPlayer.updateDisplayNames();
            }
        });
    }

    /* Messages */
    @Override
    public @NotNull Iterable<? extends Audience> audiences() {
        return members.getOnlinePlayers();
    }

    /** Something about the war, at the top of the screen instead of in the chat. */
    public void notice(@NotNull WarIcon icon, @NotNull Component msg) {
        members.getOnlinePlayers().forEach(online -> plugin.getWarHud().answer(online.getPlayer(), icon, msg));
    }

    public void sendMessage(@NotNull Component msg) {
        sendMessage(msg, true);
    }

    public void sendMessage(@NotNull Component msg, boolean prefix) {
        Component message = prefix ? FMessage.FACTION_INFO_PREFIX.message(name).append(msg) : msg;
        FLogger.FACTION.detail("Message to '" + name + "': " + MessageUtil.serializePlain(message));
        for (Player online : members.getOnlinePlayers()) {
            online.sendMessage(message);
        }
    }

    public void sendTranslatable(String key) {
        sendMessage(Component.translatable(key, key));
    }

    public void sendTranslatable(String key, boolean prefix) {
        sendMessage(Component.translatable(key, key), prefix);
    }

    public void sendTranslatable(String key, Component... args) {
        sendMessage(Component.translatable(key, key, args));
    }

    public void sendTranslatable(String key, boolean prefix, Component... args) {
        sendMessage(Component.translatable(key, key, args), prefix);
    }

    @Override
    public @NotNull Component asComponent(@NotNull FEntity viewer) {
        Component component = Component.text(getName());
        Component hoverMessage = Component.translatable("factions.faction.hover.header", Component.text(getName()));
        hoverMessage = hoverMessage.append(Component.translatable("factions.faction.hover.header", Component.text(getName()))); // Workaround for weird hover issue
        if (alliance != null) {
            hoverMessage = hoverMessage.appendNewline().append(Component.translatable("factions.faction.hover.alliance", "factions.faction.hover.alliance", alliance.getColoredName()));
        }
        String adminName = "Mysterious Admin";
        OfflinePlayer admin = Bukkit.getOfflinePlayer(this.admin);
        if (admin.getName() != null) {
            adminName = admin.getName();
        }
        hoverMessage = hoverMessage.appendNewline().append(Component.translatable("factions.faction.hover.admin", "factions.faction.hover.admin", Component.text(plugin.getFactionTitles().rank(this, this.admin, viewerLocale(viewer)) + " " + adminName)));
        hoverMessage = hoverMessage.appendNewline().append(Component.translatable("factions.faction.hover.coreRegion", "factions.faction.hover.coreRegion", coreRegion.asComponent(viewer)));
        hoverMessage = hoverMessage.appendNewline().append(Component.translatable("factions.faction.hover.level", "factions.faction.hover.level", Component.text(plugin.getFactionTitles().faction(this, viewerLocale(viewer)))));
        hoverMessage = hoverMessage.appendNewline().append(Component.translatable("factions.faction.hover.members", "factions.faction.hover.members", Component.text(String.valueOf(members.size()))));
        hoverMessage = hoverMessage.appendNewline().append(Component.translatable("factions.general.clickHints.faction", "factions.clickHints.faction"));
        component = component.hoverEvent(HoverEvent.showText(hoverMessage));
        component = component.clickEvent(ClickEvent.runCommand("/f show " + id));
        return component;
    }

    private static Locale viewerLocale(@NotNull FEntity viewer) {
        return viewer instanceof FPlayer fPlayer && fPlayer.getPlayer() != null ? fPlayer.getPlayer().locale() : Locale.US;
    }

    /* Serialization */

    @Override
    public void load() {
        FLogger.FACTION.detail("Loading faction '" + id + "'...");
        this.alliance = plugin.getAllianceCache().getById(config.getInt("alliance", -1));
        String adminId = config.getString("admin", "null");
        try {
            this.admin = UUID.fromString(adminId);
        } catch (IllegalArgumentException e) {
            FLogger.ERROR.log("Illegal UUID in faction '" + id + "' found: '" + adminId + "'");
        }
        this.mods = new PlayerCollection(config.getStringList("mods"));
        this.members = new PlayerCollection(config.getStringList("members"));
        for (int regionId : config.getIntegerList("regions")) {
            Region region = plugin.getRegionManager().getRegionById(regionId);
            if (region == null) {
                FLogger.ERROR.log("Unknown region ID in faction '" + id + "' found: " + regionId);
                if (isUnreadableRegion(regionId)) {
                    keepUnreadable("regions", regionId);
                }
                continue;
            }
            this.regions.add(region);
            if (region instanceof ClaimableRegion claimable) {
                claimable.setOwnerRaw(this);
            }
        }
        int coreRegionId = config.getInt("coreRegion");
        Region coreRegionRaw = plugin.getRegionManager().getRegionById(coreRegionId);
        if (coreRegionRaw instanceof ClaimableRegion claimable) {
            this.coreRegion = claimable;
        } else {
            FLogger.ERROR.log("Core region ID in faction '" + id + "' is not a ClaimableRegion: " + coreRegionId);
        }
        this.occupiedRegion = plugin.getRegionManager().getRegionById(config.getInt("occupiedRegion"));
        this.fHome = config.getLocation("home", null);
        this.currentTaxDebt = config.getDouble("currentTaxDebt");
        this.flag = config.getItemStack("flag");
        this.shortName = config.getString("shortName");
        this.longName = config.getString("longName");
        this.open = config.getBoolean("open", open);
        for (int factionId : config.getIntegerList("authorisedBuilders")) {
            Faction faction = plugin.getFactionCache().getById(factionId);
            if (faction == null) {
                FLogger.ERROR.log("Unknown faction ID in faction '" + id + "' found: " + factionId);
                continue;
            }
            this.authorisedBuilders.add(faction);
        }
        for (String key : List.of("authorisedBuilders", "adjacentFactions")) {
            config.getIntegerList(key).stream().filter(plugin.getFactionCache()::isUnreadable).forEach(factionId -> keepUnreadable(key, factionId));
        }
        for (int factionId : config.getIntegerList("adjacentFactions")) {
            Faction faction = plugin.getFactionCache().getById(factionId);
            if (faction == null) {
                FLogger.ERROR.log("Unknown faction ID in faction '" + id + "' found: " + factionId);
                continue;
            }
            this.adjacentFactions.add(faction);
        }
        this.polls.putAll(loadPolls(config.getConfigurationSection("polls")));
        this.level = FactionLevel.getByName(config.getString("level"), FactionLevel.HAMLET);
        for (PopulationLevel level : PopulationLevel.values()) {
            this.population.put(level, config.getInt("population." + level.name(), 0));
            this.populationHappiness.put(level, config.getDouble("populationHappiness." + level.name(), populationHappiness.getOrDefault(level, 0.0)));
        }
        if (population.getOrDefault(PopulationLevel.PEASANT, 0) == 0) {
            population.put(PopulationLevel.PEASANT, 5); // Let's start with something at least
        }
        this.unrestLevel = config.getDouble("unrestLevel", unrestLevel);
        this.fAccount = plugin.hasEconomyProvider() ? new FAccountImpl(this) : FAccountDummy.INSTANCE;
        ensureEconomyAccount();
        this.fStorage = config.isConfigurationSection("storage")
                ? new FStorage(this, config.getConfigurationSection("storage"))
                : new FStorage(this);
        this.fEconomy = new FEconomy(this, fStorage);
        this.fEconomy.getHistory().load(config.getMapList("economyHistory"));
        List<String> buildSiteUUIDs = config.getStringList("buildSites");
        for (String uuid : buildSiteUUIDs) {
            BuildSite buildSite = plugin.getBuildSiteCache().loadFromUUID(uuid);
            if (buildSite == null) {
                FLogger.ERROR.log("Unknown build site UUID in faction '" + id + "' found: " + uuid);
                unloadedBuildSites.add(uuid);
                continue;
            }
            this.buildSites.add(buildSite);
        }
        this.musterOrder.load(config.getConfigurationSection("muster"));
        this.ongoingRevolt = config.getBoolean("ongoingRevolt", false);
        this.charter = config.getString("charter");
        this.charterChangedAt = config.getLong("charterChangedAt", 0);
        this.recruitment.load(config.getConfigurationSection("recruitment"));
        this.discordTextChannelId = config.getLong("discordChannelId", discordTextChannelId);
        this.discordVoiceChannelId = config.getLong("discordVoiceChannelId", discordVoiceChannelId);
        this.discordRoleId = config.getLong("discordRoleId", discordRoleId);
        if (alliance != null) {
            alliance.addFaction(this);
        }
    }

    @Override
    public void saveNow() {
        if (plugin.getFactionCache().getById(id) == this) { // Not if it was disbanded meanwhile
            super.saveNow();
        }
    }

    @Override
    protected void serializeData() {
        if (alliance == null) {
            FLogger.ERROR.log("Unable to save factions without alliance. Faction '" + id + "' will not be saved.");
            return;
        }
        config.set("alliance", alliance.getId());
        config.set("admin", admin.toString());
        config.set("mods", mods.serialize());
        config.set("members", members.serialize());
        saveEntities("regions", regions);
        if (coreRegion != null || !isUnreadableRegion(config.getInt("coreRegion", -1))) {
            config.set("coreRegion", coreRegion == null ? null : coreRegion.getId());
        }
        if (occupiedRegion != null || !isUnreadableRegion(config.getInt("occupiedRegion", -1))) {
            config.set("occupiedRegion", occupiedRegion == null ? null : occupiedRegion.getId());
        }
        config.set("home", fHome);
        config.set("currentTaxDebt", currentTaxDebt);
        config.set("flag", flag);
        config.set("shortName", shortName);
        config.set("longName", longName);
        config.set("open", open);
        saveEntities("authorisedBuilders", authorisedBuilders);
        saveEntities("adjacentFactions", adjacentFactions);
        config.set("polls", serializePolls());
        for (PopulationLevel level : PopulationLevel.values()) {
            config.set("population." + level.name(), population.get(level));
            config.set("populationHappiness." + level.name(), populationHappiness.getOrDefault(level, 0.0));
        }
        config.set("unrestLevel", unrestLevel);
        config.set("storage", fStorage.save());
        config.set("economyHistory", fEconomy.getHistory().save());
        config.set("muster", musterOrder.serialize());
        config.set("ongoingRevolt", ongoingRevolt);
        config.set("charter", charter);
        config.set("charterChangedAt", charterChangedAt);
        config.set("recruitment", recruitment.serialize());
        config.set("level", level.name());
        List<String> buildSiteUUIDs = new ArrayList<>(unloadedBuildSites);
        int i = 0;
        for (BuildSite site : buildSites) {
            buildSiteUUIDs.add(site.getUUIDString());
            i++;
        }
        FLogger.FACTION.detail("Saved " + i + " build sites for faction '" + name + "'");
        config.set("buildSites", buildSiteUUIDs);
        config.set("discordChannelId", discordTextChannelId);
        config.set("discordRoleId", discordRoleId);
    }

    private boolean isUnreadableRegion(int regionId) {
        return plugin.getRegionManager().getUnloadedRegionIds().contains(regionId);
    }

    public void spawnNPC() {
        Location fHome = getFHome();
        if (fHome == null) {
            return;
        }
        int chunkX = fHome.getBlockX() >> 4;
        int chunkZ = fHome.getBlockZ() >> 4;
        if (fHome.getWorld().isChunkLoaded(chunkX, chunkZ)) {
            new Councillor(this, fHome);
        }
    }

    /* Permission stuff */

    public boolean isPrivileged(@NotNull FPlayer fPlayer) {
        return isAdmin(fPlayer) || isMod(fPlayer) || fPlayer.isBypass();
    }

    public boolean isPrivileged(@NotNull CommandSender sender) {
        return sender instanceof Player player ? isPrivileged(plugin.getFPlayerCache().getByPlayer(player)) : FPermissionUtil.isBypass(sender);
    }

    public boolean hasPrivilegeOver(@NotNull FPlayer fPlayer, @NotNull FPlayer target) {
        if (fPlayer.isBypass()) {
            return true;
        }
        return !isAdmin(target) && (isAdmin(fPlayer) || (isMod(fPlayer) && !isMod(target)));
    }

    public boolean hasPrivilegeOver(@NotNull CommandSender sender, @NotNull FPlayer target) {
        return sender instanceof Player player ? hasPrivilegeOver(plugin.getFPlayerCache().getByPlayer(player), target) : FPermissionUtil.isBypass(sender);
    }

    /* Getters and setters */

    @Override
    public @NotNull Alliance getAlliance() {
        return alliance;
    }

    public void setAlliance(@NotNull Alliance alliance) {
        this.alliance = alliance;
        saveData();
    }

    @Override
    public @Nullable Faction getFaction() {
        return this;
    }

    public @NotNull UUID getAdmin() {
        return admin;
    }

    public boolean isAdmin(@NotNull FPlayer fPlayer) {
        return isAdmin(fPlayer.getUniqueId());
    }

    public boolean isAdmin(@NotNull UUID uuid) {
        return admin.equals(uuid);
    }

    public void setAdmin(@NotNull FPlayer fPlayer) {
        setAdmin(fPlayer.getUniqueId());
    }

    public void setAdmin(@NotNull UUID uuid) {
        this.admin = uuid;
        saveData();
    }

    public @NotNull PlayerCollection getMods() {
        return mods;
    }

    public boolean isMod(@NotNull FPlayer fPlayer) {
        return mods.contains(fPlayer);
    }

    public boolean isMod(@NotNull UUID uuid) {
        return mods.contains(uuid);
    }

    public void addMod(@NotNull FPlayer fPlayer) {
        mods.add(fPlayer);
        saveData();
    }

    public void removeMod(@NotNull FPlayer fPlayer) {
        mods.remove(fPlayer);
        saveData();
    }

    public @NotNull PlayerCollection getMembers() {
        return members;
    }

    public boolean isMember(@NotNull FPlayer fPlayer) {
        return members.contains(fPlayer);
    }

    public boolean isMember(@NotNull UUID uuid) {
        return members.contains(uuid);
    }

    public int getMaxMembers() {
        return (int) getAttributeValue("max_players");
    }

    public @NotNull ClaimableRegion getCoreRegion() {
        return coreRegion;
    }

    public boolean isCoreRegion(@NotNull Region region) {
        return coreRegion == region;
    }

    public void setCoreRegion(@NotNull ClaimableRegion coreRegion) {
        this.coreRegion = coreRegion;
        saveData();
    }

    public boolean hasOccupiedRegion() {
        return occupiedRegion != null;
    }

    public @Nullable Region getOccupiedRegion() {
        return occupiedRegion;
    }

    public void setOccupiedRegion(Region occupiedRegion) {
        this.occupiedRegion = occupiedRegion;
        saveData();
    }

    public @Nullable Location getFHome() {
        return fHome;
    }

    /** The home as long as it lies on land of the faction. Nobody is sent to a home on land that was lost. */
    public @Nullable Location getOwnedFHome() {
        if (fHome == null || !fHome.isWorldLoaded()) {
            return null;
        }
        Region region = plugin.getRegionManager().getRegionByLocation(fHome);
        return region != null && region.getOwner() == this ? fHome : null;
    }

    public @Nullable LazyChunk getFHomeChunk() {
        if (fHome == null) {
            return null;
        }
        int chunkX = fHome.getBlockX() >> 4;
        int chunkZ = fHome.getBlockZ() >> 4;
        return new LazyChunk(chunkX, chunkZ);
    }

    public void setFHome(@Nullable Location fHome) {
        this.fHome = fHome;
        saveData();
    }

    public boolean hasCurrentTaxDebt() {
        return currentTaxDebt >= 0.5;
    }

    public double getCurrentTaxDebt() {
        return currentTaxDebt;
    }

    public void setCurrentTaxDebt(double currentTaxDebt) {
        this.currentTaxDebt = currentTaxDebt < 0.5 ? 0 : currentTaxDebt;
        saveData();
    }

    public void addCurrentTaxDebt(double taxDebt) {
        setCurrentTaxDebt(this.currentTaxDebt + taxDebt);
    }

    public void removeCurrentTaxDebt(double taxDebt) {
        setCurrentTaxDebt(currentTaxDebt - taxDebt);
    }

    public double calculateRegionTaxes() {
        double amount = 0;
        for (Region region : regions) {
            if (region instanceof ClaimableRegion claimable) {
                amount += claimable.getLastClaimingPrice();
            }
        }
        return amount * plugin.getFConfig().getRegionPriceTaxRate() * getAttributeValue("tax_rate", 1.0)
                * de.erethon.factions.war.edict.EdictService.factor(de.erethon.factions.war.edict.EdictEffect.REGION_TAX, getAlliance());
    }

    public @Nullable ItemStack getFlag() {
        return flag;
    }

    public void setFlag(@Nullable ItemStack flag) {
        if (flag == null) {
            this.flag = null;
            return;
        }
        if (!(flag.getItemMeta() instanceof BannerMeta bannerMeta)) {
            throw new FException("Flag ItemStack must be a banner item", FMessage.ERROR_NO_BANNER_ITEM_IN_HAND);
        }
        ItemStack copy = new ItemStack(flag.getType());
        BannerMeta copyMeta = (BannerMeta) copy.getItemMeta();
        //copyMeta.setBaseColor(bannerMeta.getBaseColor()); TODO Update to DataComponents
        copyMeta.setPatterns(bannerMeta.getPatterns());
        copy.setItemMeta(copyMeta);
        this.flag = copy;
        saveData();
    }

    public @NotNull Set<Region> getRegions() {
        return regions;
    }

    /**
     * Adds the region and updates resulting adjacencies.
     */
    public void addRegion(@NotNull Region region) {
        regions.add(region);
        // Add adjacent factions, if not already adjacent.
        for (Region adjacent : region.getAdjacentRegions()) {
            if (adjacent.getOwner() == null) {
                continue;
            }
            addAdjacentFaction(adjacent.getOwner());
        }
        saveData();
    }

    /**
     * Removes the region and updates resulting adjacencies.
     */
    public void removeRegion(@NotNull Region region) {
        regions.remove(region);
        // Check whether another region ensures the adjacency and remove adjacent faction if not.
        for (Region adjacent : region.getAdjacentRegions()) {
            Faction other = adjacent.getOwner();
            if (other == null) {
                continue;
            }
            if (!FUtil.isAdjacent(this, other)) {
                removeAdjacentFaction(other);
            }
        }
        saveData();
    }

    @Override
    public void setName(@NotNull String name) {
        super.setName(name);
        updateMemberDisplayNames();
        saveData();
    }

    @Override
    public @Nullable String getShortName() {
        return shortName;
    }

    @Override
    public void setShortName(@Nullable String shortName) {
        this.shortName = shortName;
        updateMemberDisplayNames();
        saveData();
    }

    @Override
    public @Nullable String getLongName() {
        return longName;
    }

    @Override
    public void setLongName(@Nullable String longName) {
        this.longName = longName;
        saveData();
    }

    @Override
    public boolean matchingName(@NotNull String name) {
        return super.matchingName(name) || shortName != null && shortName.equalsIgnoreCase(name);
    }

    public boolean isOpen() {
        return open;
    }

    public void setOpen(boolean open) {
        this.open = open;
        saveData();
    }

    /** Called for everybody else when a faction disbands, so that nobody has it on record anymore. */
    void forget(@NotNull Faction disbanded) {
        if (authorisedBuilders.remove(disbanded) | adjacentFactions.remove(disbanded)) {
            saveData();
        }
    }

    public @NotNull Set<Faction> getAuthorisedBuilders() {
        return authorisedBuilders;
    }

    /** Whether the faction may build on the land of this one. */
    public boolean isAuthorisedBuilder(@NotNull Faction faction) {
        return authorisedBuilders.contains(faction);
    }

    public boolean toggleAuthorisedBuilder(@NotNull Faction faction) {
        if (isAuthorisedBuilder(faction)) {
            removeAuthorisedBuilder(faction);
            return false;
        } else {
            addAuthorisedBuilder(faction);
            return true;
        }
    }

    public void addAuthorisedBuilder(@NotNull Faction faction) {
        if (faction == this) {
            return;
        }
        if (!authorisedBuilders.add(faction)) {
            return;
        }
        sendMessage(FMessage.FACTION_INFO_ADDED_BUILDER_AUTHORITY_OTHER.message(faction.getDisplayShortName()));
        faction.sendMessage(FMessage.FACTION_INFO_ADDED_BUILDER_AUTHORITY.message(getDisplayShortName()));
        saveData();
    }

    public void removeAuthorisedBuilder(@NotNull Faction faction) {
        if (!authorisedBuilders.remove(faction)) {
            return;
        }
        sendMessage(FMessage.FACTION_INFO_REMOVED_BUILDER_AUTHORITY_OTHER.message(faction.getDisplayShortName()));
        faction.sendMessage(FMessage.FACTION_INFO_REMOVED_BUILDER_AUTHORITY.message(getDisplayShortName()));
        saveData();
    }

    public @NotNull Set<Faction> getAdjacentFactions() {
        return adjacentFactions;
    }

    public boolean addAdjacentFaction(@NotNull Faction other) {
        assert other != this : "Faction cannot be adjacent to itself";
        return adjacentFactions.add(other) | other.adjacentFactions.add(this);
    }

    public boolean removeAdjacentFaction(@NotNull Faction other) {
        return adjacentFactions.remove(other) | other.adjacentFactions.remove(this);
    }

    public @NotNull Set<BuildSite> getFactionBuildings() {
        return buildSites;
    }

    /** Ids of the sites that could not be loaded. */
    public @NotNull List<String> getUnloadedBuildSites() {
        return unloadedBuildSites;
    }

    public boolean hasBuilding(@NotNull Building building) {
        return buildSites.stream().anyMatch(buildSite -> buildSite.getBuilding() == building && buildSite.isFinished() && !buildSite.isDestroyed());
    }

    public boolean hasBuilding(@NotNull String buildingId) {
        return buildSites.stream().anyMatch(buildSite -> buildSite.getBuilding().getId().equals(buildingId) && buildSite.isFinished() && !buildSite.isDestroyed());
    }

    public @NotNull Map<PopulationLevel, Integer> getPopulation() {
        return population;
    }

    public int getPopulation(@NotNull PopulationLevel level) {
        return population.getOrDefault(level, 0);
    }

    public void addPopulation(@NotNull PopulationLevel level, int amount) {
        population.put(level, population.getOrDefault(level, 0) + amount);
        saveData();
    }

    public double getUnrestLevel() {
        return unrestLevel;
    }

    /** Nobody but staff can start buildings during unrest. */
    public boolean isBuildingBlockedByUnrest(@NotNull FPlayer fPlayer) {
        return unrestLevel > 0 && !fPlayer.isBypass();
    }

    public void setUnrestLevel(double unrestLevel) {
        this.unrestLevel = unrestLevel;
        saveData();
    }

    public @NotNull de.erethon.factions.war.logistics.MusterOrder getMusterOrder() {
        return musterOrder;
    }

    public @NotNull FStorage getStorage() {
        return fStorage;
    }

    public @NotNull FEconomy getEconomy() {
        return fEconomy;
    }

    public boolean hasOngoingRevolt() {
        return ongoingRevolt;
    }

    public void setOngoingRevolt(boolean ongoingRevolt) {
        this.ongoingRevolt = ongoingRevolt;
        saveData();
    }

    public @NotNull FactionLevel getLevel() {
        return level;
    }

    public void setLevel(@NotNull FactionLevel level) {
        this.level = level;
        saveData();
    }

    /** Tells everyone online the new titles that come with the faction's level, each in their own language. */
    public void announceLevel(boolean up) {
        FMessage message = up ? FMessage.FACTION_INFO_LEVEL_UP : FMessage.FACTION_INFO_LEVEL_DOWN;
        String adminName = Bukkit.getOfflinePlayer(admin).getName();
        for (Player online : members.getOnlinePlayers()) {
            online.sendMessage(FMessage.FACTION_INFO_PREFIX.message(name).append(message.message(name,
                    plugin.getFactionTitles().faction(this, online.locale()),
                    plugin.getFactionTitles().rank(this, admin, online.locale()) + (adminName == null ? "" : " " + adminName))));
        }
    }

    public @NotNull Set<BuildingEffect> getBuildingEffects() {
        return buildingEffects;
    }

    public @NotNull Set<BuildingEffect> getTickingBuildingEffects() {
        return tickingBuildingEffects;
    }

    public @NotNull Set<String> getAdditionalMemberPermissions() {
        return additionalMemberPermissions;
    }

    public @NotNull FAccount getFAccount() {
        return fAccount;
    }

    public void ensureEconomyAccount() {
        if (!plugin.hasEconomyProvider()) {
            return;
        }
        fAccount.ensureAccount(FEconomy.TAX_CURRENCY);
    }

    public @NotNull Set<FPlayer> getInvitedPlayers() {
        return invitedPlayers;
    }

    public boolean isInvitedPlayer(@NotNull FPlayer fPlayer) {
        return invitedPlayers.contains(fPlayer);
    }

    public void addInvitedPlayer(@NotNull FPlayer fPlayer) {
        invitedPlayers.add(fPlayer);
    }

    public void removeInvitedPlayer(@NotNull FPlayer fPlayer) {
        invitedPlayers.remove(fPlayer);
    }

    public double getHappiness(@NotNull PopulationLevel level) {
        return populationHappiness.getOrDefault(level, 0.0);
    }

    public void setHappiness(@NotNull PopulationLevel level, double happiness) {
        double clampedHappiness = Math.max(0.0, Math.min(1.0, happiness));
        populationHappiness.put(level, clampedHappiness);
        saveData();
    }

    public long getDiscordTextChannelId() {
        return discordTextChannelId;
    }

    public void setDiscordTextChannelId(long channelId) {
        this.discordTextChannelId = channelId;
        saveData();
    }

    public long getDiscordVoiceChannelId() {
        return discordVoiceChannelId;
    }

    public void setDiscordVoiceChannelId(long channelId) {
        this.discordVoiceChannelId = channelId;
        saveData();
    }

    public long getDiscordRoleId() {
        return discordRoleId;
    }

    public void setDiscordRoleId(long roleId) {
        this.discordRoleId = roleId;
        saveData();
    }

    @Override
    public @NotNull Map<String, Poll<?>> getPolls() {
        return polls;
    }

    @Override
    public void addPoll(@NotNull Poll<?> poll) {
        addPoll(poll, Poll.DEFAULT_DURATION);
    }

    @Override
    public void addPoll(@NotNull Poll<?> poll, long duration) {
        if (!poll.isOpen()) {
            poll.openPoll(duration);
        }
        polls.put(poll.getName(), poll);
        saveData();
        FBroadcastUtil.broadcastIf(FMessage.FACTION_INFO_NEW_POLL.message(poll.getName()), fPlayer -> fPlayer.getFaction() == this && poll.canParticipate(fPlayer));
    }

    @Override
    public void removePoll(@NotNull Poll<?> poll) {
        polls.remove(poll.getName());
        if (poll.isOpen()) {
            poll.closePoll();
        }
        saveData();
    }

    @Override
    public double getAttributeValue(@NotNull String name, double def) {
        double value = alliance.getAttributeValue(name, def);
        FactionAttribute attribute = getAttribute(name);
        return attribute == null ? value : FactionAttribute.combine(value, attribute.getValue(), def);
    }

    @Override
    public boolean hasPolicy(@NotNull FPolicy policy) {
        return alliance.hasPolicy(policy) || super.hasPolicy(policy);
    }

    /* Object methods */

    @Override
    public int hashCode() {
        return id; // IDs are unique
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof Faction other && id == other.id;
    }
}

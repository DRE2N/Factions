package de.erethon.factions.alliance;

import de.erethon.factions.player.RegionTitle;
import de.erethon.factions.war.hud.WarIcon;
import de.erethon.bedrock.misc.EnumUtil;
import de.erethon.factions.building.attributes.FactionStatAttribute;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.economy.FAccount;
import de.erethon.factions.economy.FAccountDummy;
import de.erethon.factions.economy.FAccountImpl;
import de.erethon.factions.entity.FEntity;
import de.erethon.factions.entity.FLegalEntity;
import de.erethon.factions.entity.ShortableNamed;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.poll.Poll;
import de.erethon.factions.poll.PollContainer;
import de.erethon.factions.region.ClaimableRegion;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionCache;
import de.erethon.factions.region.RegionStructure;
import de.erethon.factions.region.RegionType;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.util.FBroadcastUtil;
import de.erethon.factions.util.FLogger;
import de.erethon.factions.util.FUtil;
import de.erethon.factions.war.logistics.WarChest;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Base of every faction and region.
 *
 * @author Fyreum
 */
public class Alliance extends FLegalEntity implements ShortableNamed, PollContainer {

    /* Persistent */
    private final Set<Region> coreRegions = new HashSet<>();
    private final Set<Region> temporaryRegions = new HashSet<>();
    private final Set<Faction> factions = new HashSet<>();
    private final Map<String, Poll<?>> polls = new HashMap<>();
    private BossBar.Color bossBarColor;
    private TextColor color;
    private boolean currentEmperor;
    private String icon;
    private String shortName;
    private String longName;
    private double warScore;
    private final WarChest warChest = new WarChest();
    private final de.erethon.factions.war.campaign.WarEffort warEffort = new de.erethon.factions.war.campaign.WarEffort();
    private final de.erethon.factions.war.campaign.WarCouncil warCouncil = new de.erethon.factions.war.campaign.WarCouncil();
    private long discordCategoryId = -1;
    private long discordArchiveCategoryId = -1;
    private long discordRoleId = -1;
    /* Temporary */
    private FAccount fAccount;
    private boolean readable = true;

    protected Alliance(@NotNull File file, int id, @NotNull String name, @Nullable String description) {
        super(file, id, name, description);
    }

    /** @param uuid the ID it had before, which its account belongs to. Null for a new one */
    protected Alliance(@NotNull File file, @Nullable UUID uuid) throws NumberFormatException {
        super(file, uuid);
        if (name == null) {
            name = "Alliance " + id;
        }
        if (config.getKeys(false).isEmpty()) { // EConfig moves a broken file aside and leaves an empty one
            reportUnreadable("file " + file.getName(), "it is empty. If it was broken, it is beside it under another name");
        }
    }

    /** All players, regions and the war need their alliances, so it is still there, but not saved. */
    private void reportUnreadable(String what, String problem) {
        readable = false;
        FLogger.ERROR.log("The " + what + " of alliance " + id + " (" + name + ") can't be read. What is stored is kept, and nothing about the alliance is saved until it is repaired: " + problem);
    }

    public boolean isReadable() {
        return readable;
    }

    @Override
    public void saveNow() {
        if (readable) {
            super.saveNow();
        }
    }

    @Override
    protected void addDefaultAttributes() {
        attributes.put("tax_rate", new FactionStatAttribute(1.0));
    }

    public void temporaryOccupy(@NotNull WarRegion region) {
        FLogger.WAR.log("Region '" + region.getId() + "' was temporarily occupied by alliance '" + id + "'");
        Alliance oldOwner = region.getAlliance();
        if (oldOwner != null) {
            oldOwner.removeTemporaryRegion(region);
        }
        if (oldOwner != this && plugin.getWar() != null && plugin.getWar().getScore() != null && plugin.getCurrentWarPhase().isInfluencingScoring()) {
            boolean bounty = plugin.getWarCampaign() != null && plugin.getWarCampaign().isLeading(oldOwner);
            int captureScore = (int) Math.round(plugin.getScoringConfig().getCaptureScore(region.getRegionalWarTracker().getTier(), bounty)
                    * de.erethon.factions.war.edict.EdictService.factor(de.erethon.factions.war.edict.EdictEffect.CAPTURE_SCORE, this));
            if (captureScore > 0) {
                plugin.getWar().getScore().add(this, captureScore, de.erethon.factions.war.WarScoreType.CAPTURE);
            }
        }
        temporaryRegions.add(region);
        region.setAlliance(this);
        if (oldOwner != this) {
            region.getRegionalWarTracker().setOperatingFaction(null);
        }
        region.getRegionalWarTracker().reset(true);
        if (plugin.getWar() != null && plugin.getWar().getScore() != null) {
            plugin.getWar().getScore().regionCaptured(this, oldOwner, region);
        }
        for (RegionStructure structure : region.getStructures().values()) {
            structure.onTemporaryOccupy(this);
        }
        if (oldOwner != this && plugin.getLivingRegions() != null) {
            plugin.getLivingRegions().onRegionLost(region, oldOwner);
        }
        FBroadcastUtil.broadcastWar(WarIcon.FLAG, FMessage.WAR_REGION_OCCUPIED, getColoredShortName(), Component.text(region.getName()));
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (plugin.getFPlayerCache().getByPlayer(player).getCurrentRegion() == region) {
                RegionTitle.announce(player, true, color, Component.text(region.getName()), Component.translatable("factions.war.hud.taken", getColoredShortName()));
            }
        }
    }

    /* Messages */

    @Override
    public @NotNull Iterable<? extends Audience> audiences() {
        return factions;
    }

    /** Something about the war, at the top of the screen instead of in the chat. */
    public void notice(@NotNull WarIcon icon, @NotNull Component msg) {
        plugin.getWarHud().noticeAll(this, icon, msg);
    }

    public void sendMessage(@NotNull Component msg) {
        sendMessage(msg, true);
    }

    public void sendMessage(@NotNull Component msg, boolean prefix) {
        Component message = prefix ? FMessage.ALLIANCE_INFO_PREFIX.message(name).append(msg) : msg;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (plugin.getFPlayerCache().getByPlayer(player).getAlliance() != this) {
                continue;
            }
            player.sendMessage(message);
        }
    }

    @Override
    public @NotNull Component asComponent(@NotNull FEntity viewer) {
        Component component = Component.text(getName(true));
        Component hoverMessage = Component.translatable("factions.alliance.info.header", getColoredName());
        hoverMessage = hoverMessage.append(Component.translatable("factions.alliance.info.members", Component.text(factions.size())));
        hoverMessage = hoverMessage.append(Component.translatable("factions.alliance.info.regions", Component.text(coreRegions.size())));
        hoverMessage = hoverMessage.append(Component.translatable("factions.general.clickHints.alliance"));
        component = component.hoverEvent(HoverEvent.showText(hoverMessage));
        component = component.clickEvent(ClickEvent.runCommand("/f alliance show " + name));
        return component;
    }

    /* Serialization */

    @Override
    public void load() {
        coreRegions.clear();
        temporaryRegions.clear();
        factions.clear();
        polls.clear();
        warChest.load(null);
        warChest.setCapacityBonus(() -> {
            de.erethon.factions.war.campaign.WarCampaign campaign = plugin.getWarCampaign();
            return campaign == null ? 0 : campaign.getChestCapacityBonus(this);
        });
        warEffort.load(null);
        this.bossBarColor = EnumUtil.getEnumIgnoreCase(BossBar.Color.class, config.getString("bossBarColor"), BossBar.Color.WHITE);
        String colorString = config.getString("color", NamedTextColor.GRAY.toString());
        this.color = FUtil.getNotNullOr(NamedTextColor.GRAY, () -> NamedTextColor.NAMES.value(colorString), () -> TextColor.fromHexString(colorString));
        this.icon = config.getString("icon", "");
        this.shortName = config.getString("shortName");
        this.longName = config.getString("longName");
        this.fAccount = plugin.hasEconomyProvider() ? new FAccountImpl(this) : FAccountDummy.INSTANCE;
        boolean[] loadedState = {false};
        plugin.getDatabaseManager().loadAllianceState(id).ifPresent(state -> {
            loadedState[0] = true;
            YamlConfiguration db = new YamlConfiguration();
            try {
                db.loadFromString(state);
            } catch (InvalidConfigurationException e) {
                reportUnreadable("state in f_alliance_state", e.getMessage());
            }
            this.currentEmperor = db.getBoolean("currentEmperor", currentEmperor);
            this.warScore = db.getDouble("warScore", warScore);
            this.discordCategoryId = db.getLong("discordCategoryId", discordCategoryId);
            this.discordArchiveCategoryId = db.getLong("discordArchiveCategoryId", discordArchiveCategoryId);
            this.discordRoleId = db.getLong("discordRoleId", discordRoleId);
            this.polls.putAll(loadPolls(db.getConfigurationSection("polls")));
            warChest.load(db.getConfigurationSection("warChest"));
            warEffort.load(db.getConfigurationSection("warEffort"));
            warCouncil.load(db.getConfigurationSection("warCouncil"));
        });
        if (!loadedState[0]) {
            saveData();
        }
    }

    private void loadRegions(String key, Collection<Region> into) {
        for (int regionId : config.getIntegerList(key)) {
            Region region = plugin.getRegionManager().getRegionById(regionId);
            if (region == null) {
                FLogger.ERROR.log("Unknown region ID in alliance '" + id + "' found: " + regionId);
                continue;
            }
            into.add(region);
        }
    }

    @Override
    protected void serializeData() {
        saveEntities("coreRegions", coreRegions);
        saveEntities("temporaryRegions", temporaryRegions);
        saveEntities("factions", factions);
        config.set("polls", serializePolls());
        config.set("bossBarColor", bossBarColor.name());
        config.set("color", color.toString());
        config.set("currentEmperor", currentEmperor);
        config.set("icon", icon);
        config.set("shortName", shortName);
        config.set("longName", longName);
        config.set("warScore", warScore);
        config.set("warChest", warChest.serialize());
        config.set("warEffort", warEffort.serialize());
        config.set("warCouncil", warCouncil.serialize());
        config.set("discordCategoryId", discordCategoryId);
        config.set("discordArchiveCategoryId", discordArchiveCategoryId);
        config.set("discordRoleId", discordRoleId);
    }

    /* Dummy getters and setters */

    @Override
    public @Nullable Alliance getAlliance() {
        return this;
    }

    /**
     * @return always null
     * @deprecated there is no point in using this method, as it does not provide anything
     */
    @Override
    @Deprecated
    @Contract("-> null")
    public @Nullable Faction getFaction() {
        return null;
    }

    /* Getters and setters */

    /** @return the largest city of the alliance, null if it has none */
    public @Nullable Region getCapital() {
        Region capital = null;
        for (RegionCache cache : plugin.getRegionManager()) {
            for (Region region : cache) {
                if (region.getType() == RegionType.ALLIANCE_CITY && region.getAlliance() == this
                        && (capital == null || region.getChunks().size() > capital.getChunks().size())) {
                    capital = region;
                }
            }
        }
        return capital;
    }

    public @NotNull Set<Region> getCoreRegions() {
        return coreRegions;
    }

    /**
     * Returns a Set of regions that the alliance temporarily owns.
     * These regions may also be occupied by a faction.
     *
     * @return a Set of regions that the alliance temporarily owns
     */
    public @NotNull Set<Region> getTemporaryRegions() {
        return temporaryRegions;
    }

    public void removeTemporaryRegion(@NotNull Region region) {
        if (!temporaryRegions.remove(region)) {
            return;
        }
        region.setAlliance(null);

        if (region.hasFaction() && region instanceof ClaimableRegion claimable) {
            claimable.getOwner().setOccupiedRegion(null);
            claimable.setOwner(null);
        }
        sendMessage(FMessage.ALLIANCE_INFO_REGION_LOST.message(region.getName()));
        saveData();
    }

    public @NotNull Set<Faction> getFactions() {
        return factions;
    }

    public void addFaction(@NotNull Faction faction) {
        factions.add(faction);
        saveData();
    }

    public void removeFaction(@NotNull Faction faction) {
        factions.remove(faction);
        saveData();
    }

    public @NotNull BossBar.Color getBossBarColor() {
        return bossBarColor;
    }

    public void setBossBarColor(@NotNull BossBar.Color bossBarColor) {
        this.bossBarColor = bossBarColor;
    }

    public @NotNull TextColor getColor() {
        return color;
    }

    public void setColor(@NotNull TextColor color) {
        this.color = color;
    }

    public boolean isCurrentEmperor() {
        return currentEmperor;
    }

    public void setCurrentEmperor(boolean currentEmperor) {
        this.currentEmperor = currentEmperor;
        saveData();
    }

    public @NotNull String getIcon() {
        return icon;
    }

    public boolean hasIcon() {
        return !icon.isEmpty();
    }

    public void setIcon(@NotNull String icon) {
        this.icon = icon;
    }

    public @NotNull Component getColoredName() {
        return Component.text().color(color).content(name.replace("_", " ")).build();
    }

    @Override
    public @Nullable String getShortName() {
        return shortName;
    }

    @Override
    public void setShortName(@Nullable String shortName) {
        this.shortName = shortName;
    }

    public @NotNull Component getColoredShortName() {
        return Component.text().color(color).content(getDisplayShortName()).build();
    }

    @Override
    public @Nullable String getLongName() {
        return longName;
    }

    @Override
    public void setLongName(@Nullable String longName) {
        this.longName = longName;
    }

    public @NotNull Component getColoredLongName() {
        return Component.text().color(color).content(getDisplayLongName()).build();
    }

    @Override
    public boolean matchingName(@NotNull String name) {
        return super.matchingName(name) || shortName != null && shortName.equalsIgnoreCase(name);
    }

    public double getWarScore() {
        return warScore;
    }

    /** The alliance war chest (Kriegskasse). Call {@link #saveData()} after changing it. */
    public @NotNull WarChest getWarChest() {
        return warChest;
    }

    public @NotNull de.erethon.factions.war.campaign.WarCouncil getWarCouncil() {
        return warCouncil;
    }

    public @NotNull de.erethon.factions.war.campaign.WarEffort getWarEffort() {
        return warEffort;
    }

    public void setWarScore(double warScore) {
        this.warScore = warScore;
        saveData();
    }

    public void addWarScore(double amount) {
        this.warScore += amount;
        saveData();
    }

    public void removeWarScore(double amount) {
        this.warScore -= amount;
        saveData();
    }

    public long getDiscordCategoryId() {
        return discordCategoryId;
    }

    public void setDiscordCategoryId(long categoryId) {
        this.discordCategoryId = categoryId;
        saveData();
    }

    public long getDiscordArchiveCategoryId() {
        return discordArchiveCategoryId;
    }

    public void setDiscordArchiveCategoryId(long categoryId) {
        this.discordArchiveCategoryId = categoryId;
        saveData();
    }

    public long getDiscordRoleId() {
        return discordRoleId;
    }

    public void setDiscordRoleId(long roleId) {
        this.discordRoleId = roleId;
        saveData();
    }

    public @NotNull FAccount getFAccount() {
        return fAccount;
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
        FBroadcastUtil.broadcastIf(FMessage.ALLIANCE_INFO_NEW_POLL.message(poll.getName()), fPlayer -> fPlayer.getAlliance() == this && poll.canParticipate(fPlayer));
    }

    @Override
    public void removePoll(@NotNull Poll<?> poll) {
        polls.remove(poll.getName());
        if (poll.isOpen()) {
            poll.closePoll();
        }
        saveData();
    }

    /* Object methods */

    @Override
    public int hashCode() {
        return id; // IDs are unique
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof Alliance other && id == other.id;
    }
}

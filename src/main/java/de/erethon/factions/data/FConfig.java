package de.erethon.factions.data;

import de.erethon.aergia.util.TickUtil;
import de.erethon.bedrock.config.EConfig;
import de.erethon.factions.recruitment.RecruitmentSettings;
import de.erethon.factions.Factions;
import de.erethon.factions.util.DataBackups;
import de.erethon.factions.building.Building;
import de.erethon.factions.economy.FactionLevel;
import de.erethon.factions.economy.population.PopulationLevel;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.util.FLogger;
import de.erethon.factions.util.FUtil;
import org.bukkit.World;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Read-only configuration for general plugin properties.
 *
 * @author Fyreum
 */
public class FConfig extends EConfig {

    public static final int CONFIG_VERSION = 1;

    private final Factions plugin = Factions.get();

    /* General */
    private long autoSaveInterval = 15; // minutes
    private long backupInterval = 60; // minutes
    private int backupsBeforeDeletion = 12;
    private DataBackups.Retention backupRetention = new DataBackups.Retention(24, 7, 4, 3);
    private int blockLogRetentionDays = 0; // 0 keeps everything
    private boolean copyLogToAdmins = true;
    private int databaseMaximumConnections = 4;
    private int databaseMinimumIdleConnections = 1;
    private List<String> excludedWorlds = new ArrayList<>();
    private String language = "german";
    private int maximumAutomatedChunkManagerRadius = 5;
    private int maximumDescriptionChars = 256;
    private int maximumLongNameChars = 128;
    private int maximumNameChars = 64;
    private int maximumShortNameChars = 32;
    private String timeZone = "Europe/Berlin";
    private long updateStatisticsInterval = 5; // minutes

    /* Alliance */
    private long allianceJoinCooldown = TimeUnit.DAYS.toMillis(30);

    /* Faction */
    private String factionChatAdminIcon = "<dark_gray>**";
    private String factionChatModIcon = "<dark_gray>*";
    private long factionJoinCooldown = TimeUnit.HOURS.toMillis(1);
    private List<String> forbiddenNames = new ArrayList<>();
    private RecruitmentSettings recruitment = RecruitmentSettings.DEFAULT;
    private int inactiveAdminKickDays = 90;
    private int inactiveKickDays = 60;
    private long inactiveKickTimer = TickUtil.HOUR;

    /* Economy */
    private Map<FactionLevel, Double> maximumFactionDebts = new HashMap<>();
    private double regionPriceBase = 200.0;
    private double regionPricePerChunk = 0.2;
    private double regionPricePerRegion = 50.0;
    private double regionPricePerRegionFactor = 0.25;
    private double regionPriceTaxRate = 0.02;
    private double regionPriceTotalMultiplier = 1.0;
    private Map<Resource, Integer> defaultResourceLimits = new HashMap<>();
    private Map<FactionLevel, HashMap<PopulationLevel, Integer>> requiredPopulation = new HashMap<>();
    private Map<FactionLevel, Set<Building>> requiredBuildings = new HashMap<>();
    private double taxConversionRate = 0.95;
    private int ticksPerBuildingTick = 100;
    private int effectsPerTick = 5;

    /* War */
    private int loggedOutBodySeconds = 60; // 0 to turn it off
    private long warCastleRestoreInterval = TickUtil.MINUTE;
    private int warMaximumOccupiedRegions = 2;
    private double warScorePerKill = 5.0;
    private int warDailyVictoryPointPool = 10;
    private int warDailyWinnerBonus = 2;
    private int warCapitalVictoryPointPool = 60;
    private double defaultCrystalCarrierHealth = 60000;
    private double defaultObjectiveGuardHealth = 6500;
    private double defaultGuardAttack = 250;
    private double crystalCarrierSpeedBuff = 0.3;
    private List<String> commandsDisabledInWarZone = new ArrayList<>();

    /* Atmosphere */
    private double atmosphereVolume = 1.5; // times the volumes in sounds.json

    /* Web */
    private long webCacheUpdateInterval = 30; // minutes
    private boolean webEnabled = true;
    private int webPort = 8000;
    private String webAuthToken = "change_this_token";
    private String webCapitalColor = "FFD700";
    private String webDefaultColor = "FFFFFF";
    private String webWarZoneColor = "BBBBBB";

    public FConfig(File file) {
        super(file, CONFIG_VERSION);
        initialize();
        load();
    }

    @Override
    public void initialize() {
        initValue("autoSaveInterval", autoSaveInterval);
        initValue("backupInterval", backupInterval);
        initValue("backupRetention.hourly", backupRetention.hourly());
        initValue("backupRetention.daily", backupRetention.daily());
        initValue("backupRetention.weekly", backupRetention.weekly());
        initValue("backupRetention.monthly", backupRetention.monthly());
        initValue("blockLogRetentionDays", blockLogRetentionDays);
        initValue("copyLogToAdmins", copyLogToAdmins);
        initValue("database.maximumConnections", databaseMaximumConnections);
        initValue("database.minimumIdleConnections", databaseMinimumIdleConnections);
        initValue("excludedWorlds", excludedWorlds);
        initValue("language", language);
        initValue("maximumAutomatedChunkManagerRadius", maximumAutomatedChunkManagerRadius);
        initValue("maximumDescriptionChars", maximumDescriptionChars);
        initValue("maximumNameChars", maximumNameChars);
        initValue("maximumShortNameChars", maximumShortNameChars);
        initValue("timeZone", timeZone);
        initValue("allianceJoinCooldown", allianceJoinCooldown);
        initValue("factionChatAdminIcon", factionChatAdminIcon);
        initValue("factionChatModIcon", factionChatModIcon);
        initValue("factionJoinCooldown", factionJoinCooldown);
        initValue("forbiddenNames", forbiddenNames);
        initValue("recruitment.maximumPosterChars", recruitment.maximumPosterChars());
        initValue("recruitment.maximumMessageChars", recruitment.maximumMessageChars());
        initValue("recruitment.maximumOpenRequests", recruitment.maximumOpenRequests());
        initValue("recruitment.requestDays", recruitment.requestDays());
        initValue("recruitment.declinedHours", recruitment.declinedHours());
        initValue("recruitment.hideInactiveAfterDays", recruitment.hideInactiveAfterDays());
        initValue("inactiveAdminKickDays", inactiveAdminKickDays);
        initValue("inactiveKickDays", inactiveKickDays);
        initValue("inactiveKickTimer", inactiveKickTimer);
        initValue("regionPrice.base", regionPriceBase);
        initValue("regionPrice.perChunk", regionPricePerChunk);
        initValue("regionPrice.perRegion", regionPricePerRegion);
        initValue("regionPrice.perRegionFactor", regionPricePerRegionFactor);
        initValue("regionPrice.taxRate", regionPriceTaxRate);
        initValue("regionPrice.totalMultiplier", regionPriceTotalMultiplier);
        initValue("taxConversionRate", taxConversionRate);
        initValue("ticksPerBuildingTick", ticksPerBuildingTick);
        initValue("effectsPerTick", effectsPerTick);
        initValue("war.loggedOutBodySeconds", loggedOutBodySeconds);
        initValue("war.castleRestoreInterval", warCastleRestoreInterval);
        initValue("war.maximumOccupiedRegions", warMaximumOccupiedRegions);
        initValue("war.scorePerKill", warScorePerKill);
        initValue("war.dailyVictoryPointPool", warDailyVictoryPointPool);
        initValue("war.dailyWinnerBonus", warDailyWinnerBonus);
        initValue("war.capitalVictoryPointPool", warCapitalVictoryPointPool);
        initValue("war.defaultCrystalCarrierHealth", defaultCrystalCarrierHealth);
        initValue("war.defaultObjectiveGuardHealth", defaultObjectiveGuardHealth);
        initValue("war.defaultGuardAttack", defaultGuardAttack);
        initValue("war.crystalCarrierSpeedBuff", crystalCarrierSpeedBuff);
        initValue("war.disabledCommands", commandsDisabledInWarZone);
        for (Resource resource : Resource.values()) {
            initValue("defaultResourceLimits." + resource.name(), 512);
        }
        initValue("atmosphere.volume", atmosphereVolume);
        initValue("web.cacheUpdateInterval", webCacheUpdateInterval);
        initValue("web.authToken", webAuthToken);
        initValue("web.capitalColor", webCapitalColor);
        initValue("web.defaultColor", webDefaultColor);
        initValue("web.warZoneColor", webWarZoneColor);
        save();
    }

    public void lateInit() { // Config values that depend on FConfig already being initialized
        for (FactionLevel factionLevel : FactionLevel.values()) {
            for (PopulationLevel populationLevel : PopulationLevel.values()) {
                initValue("requiredPopulation." + factionLevel.name() + "." + populationLevel.name(), 1);
            }
        }
        save();
    }

    @Override
    public void load() {
        autoSaveInterval = config.getLong("autoSaveInterval", autoSaveInterval);
        backupInterval = config.getLong("backupInterval", backupInterval);
        backupsBeforeDeletion = config.getInt("backupsBeforeDeletion", backupsBeforeDeletion);
        backupRetention = new DataBackups.Retention(
                Math.max(0, config.getInt("backupRetention.hourly", 24)),
                Math.max(0, config.getInt("backupRetention.daily", 7)),
                Math.max(0, config.getInt("backupRetention.weekly", 4)),
                Math.max(0, config.getInt("backupRetention.monthly", 3)));
        blockLogRetentionDays = Math.max(0, config.getInt("blockLogRetentionDays", blockLogRetentionDays));
        copyLogToAdmins = config.getBoolean("copyLogToAdmins", copyLogToAdmins);
        FLogger.setCopiedToAdmins(copyLogToAdmins);
        databaseMaximumConnections = Math.max(2, config.getInt("database.maximumConnections", databaseMaximumConnections));
        databaseMinimumIdleConnections = Math.clamp(config.getInt("database.minimumIdleConnections", databaseMinimumIdleConnections), 0, databaseMaximumConnections);
        excludedWorlds = getStringList("excludedWorlds", excludedWorlds);
        language = config.getString("language", language);
        maximumAutomatedChunkManagerRadius = Math.max(config.getInt("maximumAutomatedChunkManagerRadius", maximumAutomatedChunkManagerRadius), 1);
        maximumDescriptionChars = config.getInt("maximumDescriptionChars", maximumDescriptionChars);
        maximumLongNameChars = config.getInt("maximumLongNameChars", maximumLongNameChars);
        maximumNameChars = config.getInt("maximumNameChars", maximumNameChars);
        maximumShortNameChars = config.getInt("maximumShortNameChars", maximumShortNameChars);
        timeZone = config.getString("timeZone", timeZone);
        try {
            FUtil.ZONE_ID = ZoneId.of(timeZone); // One clock per server, so a war server elsewhere can keep its own evenings
        } catch (DateTimeException e) {
            plugin.getLogger().severe("Unknown time zone '" + timeZone + "' in config.yml. The server keeps running on " + FUtil.ZONE_ID + ".");
        }
        updateStatisticsInterval = config.getLong("updateStatisticsInterval", updateStatisticsInterval);
        allianceJoinCooldown = config.getLong("allianceJoinCooldown", allianceJoinCooldown);
        factionChatAdminIcon = config.getString("factionChatAdminIcon", factionChatAdminIcon);
        factionChatModIcon = config.getString("factionChatModIcon", factionChatModIcon);
        factionJoinCooldown = config.getLong("factionJoinCooldown", factionJoinCooldown);
        forbiddenNames = getStringList("forbiddenNames", forbiddenNames);
        recruitment = RecruitmentSettings.load(config.getConfigurationSection("recruitment"));
        inactiveAdminKickDays = config.getInt("inactiveAdminKickDays", inactiveAdminKickDays);
        inactiveKickDays = config.getInt("inactiveKickDays", inactiveKickDays);
        inactiveKickTimer = config.getLong("inactiveKickTimer", inactiveKickTimer);
        regionPriceBase = config.getDouble("regionPrice.base", regionPriceBase);
        regionPricePerChunk = config.getDouble("regionPrice.perChunk", regionPricePerChunk);
        regionPricePerRegion = config.getDouble("regionPrice.perRegion", regionPricePerRegion);
        regionPricePerRegionFactor = config.getDouble("regionPrice.perRegionFactor", regionPricePerRegionFactor);
        regionPriceTaxRate = config.getDouble("regionPrice.taxRate", regionPriceTaxRate);
        regionPriceTotalMultiplier = config.getDouble("regionPrice.totalMultiplier", regionPriceTotalMultiplier);
        taxConversionRate = config.getDouble("taxConversionRate", taxConversionRate);
        ticksPerBuildingTick = config.getInt("ticksPerBuildingTick", ticksPerBuildingTick);
        effectsPerTick = config.getInt("effectsPerTick", effectsPerTick);
        // Players are only kept in memory for five minutes after they left
        loggedOutBodySeconds = Math.clamp(config.getInt("war.loggedOutBodySeconds", loggedOutBodySeconds), 0, 240);
        warCastleRestoreInterval = config.getLong("war.castleRestoreInterval", warCastleRestoreInterval);
        warMaximumOccupiedRegions = config.getInt("war.maximumOccupiedRegions", warMaximumOccupiedRegions);
        warScorePerKill = config.getDouble("war.scorePerKill", warScorePerKill);
        warDailyVictoryPointPool = config.getInt("war.dailyVictoryPointPool", warDailyVictoryPointPool);
        warDailyWinnerBonus = config.getInt("war.dailyWinnerBonus", warDailyWinnerBonus);
        warCapitalVictoryPointPool = config.getInt("war.capitalVictoryPointPool", warCapitalVictoryPointPool);
        defaultCrystalCarrierHealth = config.getDouble("war.defaultCrystalCarrierHealth", defaultCrystalCarrierHealth);
        defaultObjectiveGuardHealth = config.getDouble("war.defaultObjectiveGuardHealth", defaultObjectiveGuardHealth);
        defaultGuardAttack = config.getDouble("war.defaultGuardAttack", defaultGuardAttack);
        crystalCarrierSpeedBuff = config.getDouble("war.crystalCarrierSpeedBuff", crystalCarrierSpeedBuff);
        commandsDisabledInWarZone = getStringList("war.disabledCommands", commandsDisabledInWarZone);
        defaultResourceLimits = new HashMap<>();
        for (Resource resource : Resource.values()) {
            defaultResourceLimits.put(resource, config.getInt("defaultResourceLimits." + resource.name(), 512));
        }
        // The client refuses all sounds of the pack if one has no volume
        atmosphereVolume = Math.clamp(config.getDouble("atmosphere.volume", atmosphereVolume), 0.01, 5);
        webCacheUpdateInterval = config.getLong("web.cacheUpdateInterval", webCacheUpdateInterval);
        webPort = config.getInt("web.port", webPort);
        webEnabled = config.getBoolean("web.enabled", webEnabled);
        webAuthToken = config.getString("web.authToken", webAuthToken);
        webCapitalColor = config.getString("web.capitalColor", webCapitalColor);
        webDefaultColor = config.getString("web.defaultColor", webDefaultColor);
        webWarZoneColor = config.getString("web.warZoneColor", webWarZoneColor);
    }

    public void lateLoad() { // Config values that depend on FConfig already being loaded
        maximumFactionDebts = new HashMap<>();
        for (FactionLevel factionLevel : FactionLevel.values()) {
            maximumFactionDebts.put(factionLevel, config.getDouble("maximumFactionDebt." + factionLevel.name(), 1000));
        }
        requiredPopulation = new HashMap<>();
        for (FactionLevel factionLevel : FactionLevel.values()) {
            HashMap<PopulationLevel, Integer> populationLevelIntegerHashMap = new HashMap<>();
            for (PopulationLevel populationLevel : PopulationLevel.values()) {
                populationLevelIntegerHashMap.put(populationLevel, config.getInt("requiredPopulation." + factionLevel.name() + "." + populationLevel.name(), 0));
            }
            requiredPopulation.put(factionLevel, populationLevelIntegerHashMap);
        }
        requiredBuildings = new HashMap<>();
        for (FactionLevel factionLevel : FactionLevel.values()) {
            Set<Building> buildings = new HashSet<>();
            for (String s : config.getStringList("requiredBuildings." + factionLevel.name())) {
                buildings.add(plugin.getBuildingManager().getById(s));
            }
            requiredBuildings.put(factionLevel, buildings);

        }
    }

    /* Getters */

    public long getAutoSaveInterval() {
        return autoSaveInterval;
    }

    public long getBackupInterval() {
        return backupInterval;
    }

    public int getBackupsBeforeDeletion() {
        return backupsBeforeDeletion;
    }

    public DataBackups.Retention getBackupRetention() {
        return backupRetention;
    }

    /** After how many days logged block changes are deleted, a whole month at a time. 0 keeps them forever. */
    public int getBlockLogRetentionDays() {
        return blockLogRetentionDays;
    }

    /** The most connections of each of the two pools, for the state and for the block log. */
    public int getDatabaseMaximumConnections() {
        return databaseMaximumConnections;
    }

    public int getDatabaseMinimumIdleConnections() {
        return databaseMinimumIdleConnections;
    }

    public @NotNull List<String> getExcludedWorlds() {
        return excludedWorlds;
    }

    public boolean isExcludedWorld(@NotNull World world) {
        for (String excluded : excludedWorlds) {
            if (world.getName().matches(excluded)) {
                return true;
            }
        }
        return false;
    }

    public @NotNull String getLanguage() {
        return language;
    }

    public int getMaximumAutomatedChunkManagerRadius() {
        return maximumAutomatedChunkManagerRadius;
    }

    public int getMaximumDescriptionChars() {
        return maximumDescriptionChars;
    }

    public int getMaximumLongNameChars() {
        return maximumLongNameChars;
    }

    public int getMaximumNameChars() {
        return maximumNameChars;
    }

    public int getMaximumShortNameChars() {
        return maximumShortNameChars;
    }

    public long getUpdateStatisticsInterval() {
        return updateStatisticsInterval;
    }

    public long getAllianceJoinCooldown() {
        return allianceJoinCooldown;
    }

    public @NotNull String getFactionChatAdminIcon() {
        return factionChatAdminIcon;
    }

    public @NotNull String getFactionChatModIcon() {
        return factionChatModIcon;
    }

    public @NotNull RecruitmentSettings getRecruitment() {
        return recruitment;
    }

    public long getFactionJoinCooldown() {
        return factionJoinCooldown;
    }

    /**
     * @return a List of regex faction names that are not allowed in tags and long tags.
     */
    public @NotNull List<String> getForbiddenNames() {
        return forbiddenNames;
    }

    /**
     * @param name the name to check
     * @return if the name matches a string in the list of forbidden faction names
     */
    public boolean isNameForbidden(@NotNull String name) {
        if (name.indexOf('<') >= 0 || name.indexOf('>') >= 0) {
            return true; // Would be read as formatting or a click wherever a text with the name is parsed
        }
        for (String regex : forbiddenNames) {
            if (name.matches(regex)) {
                return true;
            }
        }
        return false;
    }

    /** After how many days the leader of a faction is kicked. 0 for never. */
    public int getInactiveAdminKickDays() {
        return inactiveAdminKickDays;
    }

    /** After how many days any other member is kicked. 0 for never. */
    public int getInactiveKickDays() {
        return inactiveKickDays;
    }

    public long getInactiveKickTimer() {
        return inactiveKickTimer;
    }

    public @NotNull Map<FactionLevel, Double> getMaximumFactionDebts() {
        return maximumFactionDebts;
    }

    public double getRegionPriceBase() {
        return regionPriceBase;
    }

    public double getRegionPricePerChunk() {
        return regionPricePerChunk;
    }

    public double getRegionPricePerRegion() {
        return regionPricePerRegion;
    }

    public double getRegionPricePerRegionFactor() {
        return regionPricePerRegionFactor;
    }

    public double getRegionPriceTaxRate() {
        return regionPriceTaxRate;
    }

    public double getRegionPriceTotalMultiplier() {
        return regionPriceTotalMultiplier;
    }

    public @NotNull Map<Resource, Integer> getDefaultResourceLimits() {
        return defaultResourceLimits;
    }

    public @Nullable Map<PopulationLevel, Integer> getRequiredPopulation(@NotNull FactionLevel level) {
        return requiredPopulation.get(level);
    }

    public double getTaxConversionRate() {
        return taxConversionRate;
    }

    public int getTicksPerBuildingTick() {
        return ticksPerBuildingTick;
    }
    public int getEffectsPerTick() {
        return effectsPerTick;
    }

    /** How long players stay behind as a body when they log out where the war is fought. */
    public int getLoggedOutBodySeconds() {
        return loggedOutBodySeconds;
    }

    public long getWarCastleRestoreInterval() {
        return warCastleRestoreInterval;
    }

    public int getWarMaximumOccupiedRegions() {
        return warMaximumOccupiedRegions;
    }

    public double getWarScorePerKill() {
        return warScorePerKill;
    }

    public int getWarDailyVictoryPointPool() {
        return warDailyVictoryPointPool;
    }

    public int getWarDailyWinnerBonus() {
        return warDailyWinnerBonus;
    }

    public int getWarCapitalVictoryPointPool() {
        return warCapitalVictoryPointPool;
    }

    public double getDefaultCrystalCarrierHealth() {
        return defaultCrystalCarrierHealth;
    }

    public double getDefaultGuardAttack() {
        return defaultGuardAttack;
    }

    public double getDefaultObjectiveGuardHealth() {
        return defaultObjectiveGuardHealth;
    }

    public double getCrystalCarrierSpeedBuff() {
        return crystalCarrierSpeedBuff;
    }

    public @NotNull List<String> getCommandsDisabledInWarZone() {
        return commandsDisabledInWarZone;
    }

    public @Nullable Set<Building> getRequiredBuildings(@NotNull FactionLevel factionLevel) {
        return requiredBuildings.get(factionLevel);
    }

    /** How loud the sounds of the landscapes are, compared to the volumes in sounds.json. */
    public double getAtmosphereVolume() {
        return atmosphereVolume;
    }

    public long getWebCacheUpdateInterval() {
        return webCacheUpdateInterval;
    }

    public boolean isWebEnabled() {
        return webEnabled;
    }

    public String getWebAuthToken() {
        return webAuthToken;
    }

    public int getWebPort() {
        return webPort;
    }

    public String getWebCapitalColor() {
        return webCapitalColor;
    }

    public String getWebDefaultColor() {
        return webDefaultColor;
    }

    public String getWebWarZoneColor() {
        return webWarZoneColor;
    }
}

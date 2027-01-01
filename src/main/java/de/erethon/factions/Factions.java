package de.erethon.factions;

import de.erethon.factions.war.hud.WarHud;
import de.erethon.aergia.Aergia;
import de.erethon.aergia.placeholder.ChatPlaceholder;
import de.erethon.aergia.placeholder.ChatPlaceholders;
import de.erethon.aergia.placeholder.HoverEventBuilder;
import de.erethon.aergia.placeholder.HoverInfo;
import de.erethon.aergia.util.TickUtil;
import de.erethon.bedrock.chat.MessageUtil;
import de.erethon.bedrock.compatibility.Internals;
import de.erethon.bedrock.database.BedrockDBConnection;
import de.erethon.bedrock.misc.Registry;
import de.erethon.bedrock.plugin.EPlugin;
import de.erethon.bedrock.plugin.EPluginSettings;
import de.erethon.factions.atmosphere.AtmospherePack;
import de.erethon.factions.atmosphere.AtmosphereService;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.alliance.AllianceCache;
import de.erethon.factions.blocklog.BaselineManager;
import de.erethon.factions.blocklog.FaweBlockLogBridge;
import de.erethon.factions.blocklog.BlockLogListener;
import de.erethon.factions.blocklog.BlockLogManager;
import de.erethon.factions.blocklog.RenaturationService;
import de.erethon.factions.blocklog.mapupdate.MapUpdateSessionManager;
import de.erethon.factions.building.BuildSite;
import de.erethon.factions.building.BuildSiteCache;
import de.erethon.factions.building.BuildingManager;
import de.erethon.factions.economy.population.entities.Councillor;
import de.erethon.factions.command.logic.FCommandCache;
import de.erethon.factions.data.FConfig;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.data.db.FDatabaseManager;
import de.erethon.factions.economy.TaxManager;
import de.erethon.factions.economy.population.entities.Revolutionary;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.faction.FactionCache;
import de.erethon.factions.integration.BoltIntegration;
import de.erethon.factions.integration.DiscordBotListener;
import de.erethon.factions.integration.qxl.action.FactionResourceAction;
import de.erethon.factions.integration.qxl.action.FactionWarSupplyAction;
import de.erethon.factions.integration.qxl.action.PopulationHappinessAction;
import de.erethon.factions.integration.qxl.condition.AllianceCondition;
import de.erethon.factions.integration.qxl.condition.FactionBuildingCondition;
import de.erethon.factions.integration.qxl.condition.FactionMoneyCondition;
import de.erethon.factions.integration.qxl.condition.FactionRegionCondition;
import de.erethon.factions.integration.qxl.condition.HasFactionCondition;
import de.erethon.factions.integration.qxl.condition.PopulationCondition;
import de.erethon.factions.integration.qxl.condition.UnrestCondition;
import de.erethon.factions.integration.qxl.condition.WarPhaseCondition;
import de.erethon.factions.integration.qxl.objective.ChangeAllianceObjective;
import de.erethon.factions.integration.qxl.objective.FactionCreateObjective;
import de.erethon.factions.integration.qxl.objective.FactionDisbandObjective;
import de.erethon.factions.integration.qxl.objective.FactionRegionObjective;
import de.erethon.factions.integration.qxl.objective.JoinFactionObjective;
import de.erethon.factions.integration.qxl.objective.LeaveFactionObjective;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.player.FPlayerCache;
import de.erethon.factions.player.FPlayerListener;
import de.erethon.factions.marker.MarkerCache;
import de.erethon.factions.policy.FPolicyConfig;
import de.erethon.factions.poll.Poll;
import de.erethon.factions.poll.polls.CapturedRegionsPoll;
import de.erethon.factions.portal.PortalManager;
import de.erethon.factions.home.HomeConfig;
import de.erethon.factions.home.HomeService;
import de.erethon.factions.recruitment.RecruitmentService;
import de.erethon.factions.region.deadlands.DeadLandsService;
import de.erethon.factions.region.AutomatedChunkManager;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionBorderCalculator;
import de.erethon.factions.region.RegionCache;
import de.erethon.factions.region.RegionManager;
import de.erethon.factions.region.RegionType;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.region.living.LivingConfig;
import de.erethon.factions.region.living.LivingRegions;
import de.erethon.factions.region.TerrainSimulationPublisher;
import de.erethon.factions.region.protection.BlockProtectionListener;
import de.erethon.factions.region.protection.EntityProtectionListener;
import de.erethon.factions.region.schematic.RegionSchematicManager;
import de.erethon.factions.integration.UIFactionsListener;
import de.erethon.factions.statistic.FStatistics;
import de.erethon.factions.util.FLogger;
import de.erethon.factions.buildpalette.BuildPaletteManager;
import de.erethon.bedrock.misc.FileUtil;
import de.erethon.factions.data.PendingSaves;
import de.erethon.factions.economy.AccountBook;
import de.erethon.factions.economy.Payments;
import de.erethon.factions.economy.TycheBank;
import de.erethon.factions.util.DataBackups;
import de.erethon.factions.war.ObjectiveConfig;
import de.erethon.factions.war.War;
import de.erethon.factions.war.WarHistory;
import de.erethon.factions.war.WarListener;
import de.erethon.factions.war.WarPhase;
import de.erethon.factions.war.entities.CrystalChargeCarrier;
import de.erethon.factions.war.entities.ObjectiveGuard;
import de.erethon.factions.war.structure.WarObjectives;
import de.erethon.factions.web.RegionHttpServer;
import de.erethon.hecate.Hecate;
import de.erethon.questsxl.QuestsXL;
import de.erethon.questsxl.common.QRegistries;
import de.erethon.spellbook.teams.SpellbookTeam;
import de.erethon.spellbook.teams.TeamManager;
import de.erethon.tyche.EconomyService;
import de.erethon.tyche.TychePlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.minecraft.world.entity.EntityType;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.logging.Level;

public final class Factions extends EPlugin {

    private static Factions instance;

    public static final int AERGIA_PLACEHOLDER_WEIGHT = 2;

    /* Folders */
    public static File ALLIANCES;
    public static File BACKUPS;
    public static File BUILDINGS;
    public static File PALETTES;
    public static File BUILD_SITES;
    public static File FACTIONS;
    public static File REGIONS;
    public static File REGION_BORDERS;
    public static File SCHEMATICS;
    public static File PLAYERS;
    public static File PORTALS;
    public static File WAR;
    public static File WAR_HISTORY;
    public static File MARKERS;

    /* Files */
    private File debugFile;
    private File fLoggerFile;
    private File fConfigFile;
    private File fPolicyConfigFile;
    private File warPhaseManagerFile;

    /* Registries */
    private Registry<String, Function<ConfigurationSection, Poll<?>>> pollDeserializerRegistry;

    /* Dependencies */
    private EconomyService economyService;
    private AccountBook accountBook;
    private final Payments payments = new Payments(error -> getLogger().log(Level.SEVERE, "Could not finish what was paid for", error));

    /* Configs */
    private FConfig fConfig;
    private FPolicyConfig fPolicyConfig;
    private FDatabaseManager databaseManager;

    /* Caches */
    private AllianceCache allianceCache;
    private FactionCache factionCache;
    private RegionManager regionManager;
    private FPlayerCache fPlayerCache;
    private PortalManager portalManager;
    private FCommandCache fCommandCache;
    private BuildSiteCache buildSiteCache;
    private MarkerCache markerCache;

    /* Instances */
    private BuildingManager buildingManager;
    private BuildPaletteManager buildPaletteManager;
    private de.erethon.factions.war.WarUpgradeConfig warUpgradeConfig = de.erethon.factions.war.WarUpgradeConfig.defaults();
    private de.erethon.factions.war.campaign.WarCampaign warCampaign;
    private de.erethon.factions.war.LogisticsConfig logisticsConfig = de.erethon.factions.war.LogisticsConfig.defaults();
    private de.erethon.factions.war.ScoringConfig scoringConfig = de.erethon.factions.war.ScoringConfig.defaults();
    private de.erethon.factions.war.edict.EdictConfig edictConfig = de.erethon.factions.war.edict.EdictConfig.empty();
    private de.erethon.factions.war.edict.EdictService edictService;
    private de.erethon.factions.war.gear.GearNormalizationConfig gearNormalizationConfig = de.erethon.factions.war.gear.GearNormalizationConfig.defaults();
    private de.erethon.factions.economy.EconomyRules writtenEconomyRules = de.erethon.factions.economy.EconomyRules.defaults();
    private de.erethon.factions.economy.EconomyRules economyRules = de.erethon.factions.economy.EconomyRules.defaults();
    private de.erethon.factions.faction.TownRuins townRuins;
    private de.erethon.factions.war.WinnersQuarter winnersQuarter;
    private de.erethon.factions.economy.charter.TownCharters townCharters = de.erethon.factions.economy.charter.TownCharters.disabled();
    private de.erethon.factions.war.gear.GearNormalizer gearNormalizer;
    private de.erethon.factions.meta.MetaScheduler metaScheduler;
    private ObjectiveConfig objectiveConfig = ObjectiveConfig.load(new org.bukkit.configuration.MemoryConfiguration());
    private WarObjectives warObjectives;
    private WarHud warHud;
    private de.erethon.factions.war.landsturm.Landsturm landsturm;
    private de.erethon.factions.war.landsturm.Mercenaries mercenaries;
    private de.erethon.factions.alliance.PopulationConfig populationConfig = de.erethon.factions.alliance.PopulationConfig.defaults();
    private de.erethon.factions.faction.FactionTitles factionTitles = de.erethon.factions.faction.FactionTitles.defaults();
    private de.erethon.factions.player.Hunger hunger;
    private de.erethon.factions.alliance.AlliancePopulation alliancePopulation;
    private de.erethon.factions.alliance.AllianceChoice allianceChoice;
    private TaxManager taxManager;
    private WarHistory warHistory;
    private War war;
    private RegionBorderCalculator regionBorderCalculator;
    private RegionSchematicManager regionSchematicManager;

    /* Block Logging */
    private BlockLogManager blockLogManager;
    private BaselineManager baselineManager;
    private FaweBlockLogBridge faweBlockLogBridge;
    private RenaturationService renaturationService;
    private MapUpdateSessionManager mapUpdateSessionManager;

    /* Tasks */
    private BukkitTask backupTask;
    private BukkitTask saveDataTask;
    private BukkitTask blockLogRetentionTask;
    private BukkitTask pendingSavesTask;
    private BukkitTask updateStatisticsTask;
    private BukkitTask webCacheUpdateTask;

    /* Listeners */
    private BlockLogListener blockLogListener;
    private BlockProtectionListener blockProtectionListener;
    private DiscordBotListener discordBotListener;
    private EntityProtectionListener entityProtectionListener;
    private FPlayerListener fPlayerListener;
    private UIFactionsListener uiFactionsListener;
    private WarListener warListener;
    private de.erethon.factions.loggedout.LoggedOutPlayers loggedOutPlayers;

    /* Web */
    private RegionHttpServer regionHttpServer;

    public Factions() {
        settings = EPluginSettings.builder()
                .internals(Internals.v1_20_R1.andHigher())
                .forcePaper(true)
                .permissions(true)
                .economy(true)
                .build();
    }

    @Override
    public void onLoad() {
        super.onLoad();
        loadRegistries();
    }

    @Override
    public void onEnable() {
        if (!Bukkit.getPluginManager().isPluginEnabled("FastAsyncWorldEdit")) {
            getLogger().warning("FastAsyncWorldEdit is unavailable. Factions cannot start until a compatible FAWE build is installed.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        super.onEnable();
        instance = this;
        if (Bukkit.getPluginManager().isPluginEnabled("Tyche")) {
            economyService = TychePlugin.getEconomyService();
        }
        loadCore();
    }

    @Override
    public void onDisable() {
        HandlerList.unregisterAll(this);
        Bukkit.getScheduler().cancelTasks(this);
        // Each part on its own, as a problem in one of them must never keep the data from being saved.
        shutDown("payments", payments, open -> {
            if (!open.finish(30_000)) {
                getLogger().severe("The economy did not answer in time, so somebody may have paid for something they did not get.");
            }
        });
        shutDown("logged out players", loggedOutPlayers, de.erethon.factions.loggedout.LoggedOutPlayers::shutdown);
        shutDown("payday", taxManager, TaxManager::shutdown);
        shutDown("war campaign", warCampaign, de.erethon.factions.war.campaign.WarCampaign::saveState);
        shutDown("meta scheduler", metaScheduler, de.erethon.factions.meta.MetaScheduler::shutdown);
        shutDown("atmosphere", atmosphereService, AtmosphereService::shutdown);
        shutDown("dead lands", deadLandsService, DeadLandsService::shutdown);
        shutDown("homes", homeService, HomeService::shutdown);
        shutDown("recruitment", recruitmentService, RecruitmentService::shutdown);
        shutDown("town projects", townProjects, de.erethon.factions.economy.project.TownProjects::shutdown);
        shutDown("town contracts", townContracts, de.erethon.factions.economy.contract.TownContracts::shutdown);
        shutDown("living regions", livingRegions, LivingRegions::shutdown);
        livingRegions = null;
        shutDown("war objectives", warObjectives, WarObjectives::shutdown);
        shutDown("war hud", warHud, WarHud::shutdown);
        shutDown("landsturm", landsturm, de.erethon.factions.war.landsturm.Landsturm::shutdown);
        shutDown("terrain simulation", terrainSimulationPublisher, TerrainSimulationPublisher::close);
        terrainSimulationPublisher = null;
        shutDown("placeholders", this, Factions::unregisterAergiaPlaceholders);
        shutDown("web application", this, Factions::stopWebApplication);
        shutDown("block log", blockLogManager, BlockLogManager::shutdown);
        shutDown("FAWE block log", faweBlockLogBridge, FaweBlockLogBridge::unregister);
        shutDown("map updates", mapUpdateSessionManager, MapUpdateSessionManager::clearAllVisuals);
        if (allianceCache != null && factionCache != null && regionManager != null
                && databaseManager != null && fPlayerCache != null && war != null) {
            shutDown("data", this, Factions::saveData);
        }
        shutDown("build palettes", buildPaletteManager, BuildPaletteManager::saveUsage);
        shutDown("bookings", accountBook, book -> {
            if (!book.awaitBookings(30_000)) {
                getLogger().severe("The economy did not take all bookings in time.");
            }
        });
        shutDown("last changes", pendingSaves, PendingSaves::flush);
        shutDown("database", databaseManager, FDatabaseManager::close);
        FLogger.closeWriter();
    }

    private <T> void shutDown(@NotNull String name, @Nullable T part, @NotNull Consumer<T> action) {
        if (part == null) {
            return;
        }
        try {
            action.accept(part);
        } catch (Exception | LinkageError e) {
            getLogger().log(Level.SEVERE, "Could not shut down or save: " + name, e);
        }
    }

    private DeadLandsService deadLandsService;
    private HomeService homeService;
    private RecruitmentService recruitmentService;
    /** Null without QuestsXL. */
    private @Nullable LivingRegions livingRegions;
    private de.erethon.factions.economy.contract.TownContracts townContracts;
    private de.erethon.factions.economy.project.TownProjects townProjects;
    private AtmosphereService atmosphereService;
    /** For the regular saves, per tick. */
    private static final long SAVE_NANOS = 1_000_000;
    private final PendingSaves pendingSaves = new PendingSaves(error -> getLogger().log(Level.SEVERE, "Could not save something", error));

    public @NotNull PendingSaves getPendingSaves() {
        return pendingSaves;
    }

    public DeadLandsService getDeadLandsService() {
        return deadLandsService;
    }

    private TerrainSimulationPublisher terrainSimulationPublisher;

    public void invalidateTerrainSimulation() {
        if (this.terrainSimulationPublisher != null) {
            this.terrainSimulationPublisher.invalidate();
        }
    }

    public void loadCore() {
        initFolders();
        initFiles();
        loadFLogger();
        loadConfigs();
        loadFMessages();
        initializeDatabase();
        if (hasEconomyProvider()) {
            accountBook = new AccountBook(new TycheBank(economyService), FLogger.ERROR::log);
            getServer().getPluginManager().registerEvents(new TycheBank.ChangeListener(accountBook), this);
        }
        initializeCaches();
        // Edicts load before the caches: alliance polls (the emperor's edict vote) resolve edict ids.
        loadEdicts();
        edictService = new de.erethon.factions.war.edict.EdictService(this, new File(getDataFolder(), "edict-state.yml"));
        loadPopulation();
        alliancePopulation = new de.erethon.factions.alliance.AlliancePopulation(this);
        allianceChoice = new de.erethon.factions.alliance.AllianceChoice(this);
        if (!loadCaches()) {
            return; // Nothing else starts, so the shutdown saves nothing on top of what is missing
        }
        if (this.terrainSimulationPublisher == null) {
            this.terrainSimulationPublisher = new TerrainSimulationPublisher(this);
        }
        int editableChunks = this.terrainSimulationPublisher.publish();
        getLogger().info("Enabled ambient terrain simulation in " + editableChunks + " claimed chunks.");
        loadBuildPalettes();
        loadWarUpgrades();
        loadLogistics();
        loadScoring();
        loadObjectives();
        loadGearNormalization();
        loadEconomyRules();
        buildSiteCache.removeOrphaned(); // Needs to know which of the items left in them a town takes
        loadTownCharters();
        loadWinnersQuarter();
        loadHome();
        loadTitles();
        loadHunger();
        metaScheduler = new de.erethon.factions.meta.MetaScheduler(this);
        de.erethon.factions.meta.MetaFirstWins.register(this);
        warCampaign = new de.erethon.factions.war.campaign.WarCampaign(WAR);
        loadCampaign();
        initializeBlockLogSystem();
        War.initializeAlliances();
        loadTaxManager();
        loadWarHistory();
        warHud = new WarHud(this);
        war = new War();
        war.start();
        warObjectives = new WarObjectives(this);
        if (Bukkit.getPluginManager().isPluginEnabled("PrometheusExporter")) {
            FStatistics.initialize();
        }
        runWebApplication();
        runTasks();
        loadCommands();
        registerListeners();
        new de.erethon.factions.player.PlayerListDisplay(this);
        registerAergiaPlaceholders();
        registerCustomEntities();
        if (Bukkit.getPluginManager().isPluginEnabled("QuestsXL")) {
            registerQXLComponents();
        }
        // After the war exists: the timetable skips starts that fall into war phases.
        loadMetas();
        landsturm = new de.erethon.factions.war.landsturm.Landsturm(this, new File(WAR, "landsturm-data.yml"));
        mercenaries = new de.erethon.factions.war.landsturm.Mercenaries(this, new File(WAR, "mercenaries-data.yml"));
        loadLandsturm();
        townContracts = new de.erethon.factions.economy.contract.TownContracts(this);
        townProjects = new de.erethon.factions.economy.project.TownProjects(this);
        if (Bukkit.getPluginManager().isPluginEnabled("QuestsXL")) {
            livingRegions = new LivingRegions(this, readLivingConfig());
            register(livingRegions);
            livingRegions.start();
        }
        de.erethon.factions.war.WarMountBlocker.register(this);
        de.erethon.factions.war.WarTravelBlocker.register(this);
        BoltIntegration.setup(this);
    }

    public void initFolders() {
        initFolder(getDataFolder());
        initFolder(ALLIANCES = new File(getDataFolder(), "alliances"));
        initFolder(BACKUPS = new File(getDataFolder(), "backups"));
        initFolder(BUILDINGS = new File(getDataFolder(), "buildings"));
        initFolder(PALETTES = new File(getDataFolder(), "palettes"));
        initFolder(BUILD_SITES = new File(getDataFolder(), "sites"));
        initFolder(FACTIONS = new File(getDataFolder(), "factions"));
        initFolder(REGIONS = new File(getDataFolder(), "regions"));
        initFolder(REGION_BORDERS = new File(getDataFolder(), "region_borders"));
        initFolder(SCHEMATICS = new File(getDataFolder(), "schematics"));
        initFolder(PLAYERS = new File(getDataFolder(), "players"));
        initFolder(PORTALS = new File(getDataFolder(), "portals"));
        initFolder(WAR = new File(getDataFolder(), "war"));
        initFolder(WAR_HISTORY = new File(WAR, "history"));
        initFolder(MARKERS = new File(getDataFolder(), "markers"));
    }

    public void initFiles() {
        debugFile = new File(getDataFolder(), "debug.txt");
        fLoggerFile = new File(getDataFolder(), "logger.yml");
        fConfigFile = new File(getDataFolder(), "config.yml");
        fPolicyConfigFile = new File(getDataFolder(), "policies.yml");
    }

    public void loadFLogger() {
        FLogger.load(fLoggerFile, debugFile);
    }

    public void loadRegistries() {
        pollDeserializerRegistry = new Registry<>();
        pollDeserializerRegistry.add(CapturedRegionsPoll.class.getSimpleName(), CapturedRegionsPoll::new);
        pollDeserializerRegistry.add(de.erethon.factions.war.edict.EdictPoll.class.getSimpleName(), de.erethon.factions.war.edict.EdictPoll::new);
    }

    public void loadConfigs() {
        fConfig = new FConfig(fConfigFile);
        fConfig.lateInit();
        fConfig.lateLoad();
        AtmospherePack.install(this, fConfig.getAtmosphereVolume());
        fPolicyConfig = new FPolicyConfig(fPolicyConfigFile);
    }

    public void loadFMessages() {
        reloadBedrockMessageHandler();
        de.erethon.factions.data.LanguageUpdates.apply(this);
        reloadMessageHandler();
        bedrockMessageHandler.setDefaultLanguage(fConfig.getLanguage());
        messageHandler.setDefaultLanguage(fConfig.getLanguage());
    }

    public void initializeDatabase() {
        try {
            YamlConfiguration config = YamlConfiguration.loadConfiguration(new File(Bukkit.getWorldContainer(), "environment.yml"));
            BedrockDBConnection connection = new BedrockDBConnection(config.getString("dbUrl"),
                    config.getString("dbUser"),
                    config.getString("dbPassword"),
                    "org.postgresql.ds.PGSimpleDataSource", fConfig.getDatabaseMaximumConnections(), fConfig.getDatabaseMinimumIdleConnections());
            databaseManager = new FDatabaseManager(this, connection);
            databaseManager.awaitReady();
        } catch (Exception e) {
            FLogger.ERROR.log("Failed to initialize Factions database: " + e.getMessage());
            e.printStackTrace();
            throw new IllegalStateException("Factions runtime database is required", e);
        }
    }

    public void initializeCaches() {
        allianceCache = new AllianceCache(ALLIANCES);
        buildingManager = new BuildingManager(BUILDINGS);
        regionManager = new RegionManager(REGIONS);
        factionCache = new FactionCache(FACTIONS);
        regionBorderCalculator = new RegionBorderCalculator(this, REGION_BORDERS);
        regionSchematicManager = new RegionSchematicManager(this);
        fPlayerCache = new FPlayerCache(this);
        portalManager = new PortalManager(PORTALS);
        buildSiteCache = new BuildSiteCache(BUILD_SITES);
        markerCache = new MarkerCache(MARKERS);
    }

    /** Alliances know what they occupied only from the owners of the regions. */
    private void restoreOccupiedRegions() {
        for (RegionCache cache : regionManager) {
            for (Region region : cache) {
                if (region instanceof WarRegion && region.getType() == RegionType.WAR_ZONE && region.getAlliance() != null) {
                    region.getAlliance().getTemporaryRegions().add(region);
                }
            }
        }
    }

    /** @return false if the regions are gone and the server shuts down */
    public boolean loadCaches() {
        allianceCache.loadAll();
        databaseManager.preloadRegionStates(regionManager::loadAll);
        // Before the factions load: they would drop every region they do not find, and save that
        if (regionManager.hasLostAllRegions()) {
            getLogger().severe(" ");
            getLogger().severe("There are region files, but not a single region could be loaded!");
            getLogger().severe("The world may have got a new UUID, which has to match the folder name in plugins/Factions/regions, or the files are broken.");
            getLogger().severe(" ");
            getLogger().severe("Shutting down the server to prevent griefing...");
            Bukkit.shutdown();
            return false;
        }
        factionCache.loadAll();
        databaseManager.applyRegionOwnership();
        restoreOccupiedRegions();
        regionBorderCalculator.loadCache();
        portalManager.loadAll();
        fPlayerCache.loadAll();
        markerCache.loadAll();
        int buildSites = 0;
        for (Faction faction : factionCache.getCache().values()) {
            for (BuildSite site : faction.getFactionBuildings()) {
                try {
                    site.load();
                    buildSites++;
                } catch (IOException | InvalidConfigurationException e) {
                    FLogger.ERROR.log("Failed to load building site " + site.getUUIDString() + " for faction " + faction.getName() + ": " + e.getMessage());
                }
            }
        }
        FLogger.INFO.log("Loaded " + buildSites + " building sites");

        Region region = regionManager.getRegionById(0);
        if (region != null) {
            int chunkCount = region.getChunks().size();
            if (chunkCount == 0) {
                getLogger().severe(" ");
                getLogger().severe("Failed to load any chunks for region ID 0! The region files are likely corrupted (again).");
                getLogger().severe("Please restore the region files from a backup.");
                getLogger().severe(" ");
                getLogger().severe("Shutting down the server to prevent griefing...");
                Bukkit.shutdown();
            }
        }
        return true;
    }

    public void loadBuildPalettes() {
        File[] existing = PALETTES.listFiles((dir, name) -> name.endsWith(".yml"));
        if (existing == null || existing.length == 0) {
            for (String id : List.of("stone", "wood", "brick", "glass")) {
                FileUtil.initFile(this, new File(PALETTES, id + ".yml"), "defaults/palettes/" + id + ".yml");
            }
        }
        buildPaletteManager = new BuildPaletteManager(PALETTES, new File(getDataFolder(), "palette_usage.yml"));
        buildPaletteManager.load();
    }

    public void loadWarUpgrades() {
        File file = FileUtil.initFile(this, new File(WAR, "upgrades.yml"), "defaults/upgrades.yml");
        org.bukkit.configuration.file.YamlConfiguration config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        for (String problem : de.erethon.factions.war.WarUpgradeConfig.validate(config)) {
            FLogger.WARN.log("war/upgrades.yml: " + problem);
        }
        warUpgradeConfig = de.erethon.factions.war.WarUpgradeConfig.load(config);
    }

    public @NotNull de.erethon.factions.war.WarUpgradeConfig getWarUpgradeConfig() {
        return warUpgradeConfig;
    }

    public void loadLogistics() {
        File file = FileUtil.initFile(this, new File(WAR, "logistics.yml"), "defaults/logistics.yml");
        org.bukkit.configuration.file.YamlConfiguration config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        for (String problem : de.erethon.factions.war.LogisticsConfig.validate(config)) {
            FLogger.WARN.log("war/logistics.yml: " + problem);
        }
        logisticsConfig = de.erethon.factions.war.LogisticsConfig.load(config);
    }

    /** Loads war/scoring.yml: which actions earn war score and how much. */
    public void loadScoring() {
        File file = FileUtil.initFile(this, new File(WAR, "scoring.yml"), "defaults/scoring.yml");
        org.bukkit.configuration.file.YamlConfiguration config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        for (String problem : de.erethon.factions.war.ScoringConfig.validate(config)) {
            FLogger.WARN.log("war/scoring.yml: " + problem);
        }
        scoringConfig = de.erethon.factions.war.ScoringConfig.load(config);
    }

    /** Loads war/objectives.yml: how gates, crystals, capture circles and castle walls behave. */
    public void loadObjectives() {
        File file = FileUtil.initFile(this, new File(WAR, "objectives.yml"), "defaults/objectives.yml");
        org.bukkit.configuration.file.YamlConfiguration config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        for (String problem : ObjectiveConfig.validate(config)) {
            FLogger.WARN.log("war/objectives.yml: " + problem);
        }
        objectiveConfig = ObjectiveConfig.load(config);
    }

    public @NotNull WarObjectives getWarObjectives() {
        return warObjectives;
    }

    public @NotNull WarHud getWarHud() {
        return warHud;
    }

    public @NotNull ObjectiveConfig getObjectiveConfig() {
        return objectiveConfig;
    }

    public @NotNull de.erethon.factions.war.ScoringConfig getScoringConfig() {
        return scoringConfig;
    }

    /** Loads war/gear.yml: how equipped gear is normalized in scaled PvP regions. */
    public void loadGearNormalization() {
        File file = FileUtil.initFile(this, new File(WAR, "gear.yml"), "defaults/gear.yml");
        org.bukkit.configuration.file.YamlConfiguration config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        for (String problem : de.erethon.factions.war.gear.GearNormalizationConfig.validate(config)) {
            FLogger.WARN.log("war/gear.yml: " + problem);
        }
        gearNormalizationConfig = de.erethon.factions.war.gear.GearNormalizationConfig.load(config);
        if (gearNormalizer != null) {
            gearNormalizer.refreshAll();
        }
    }

    public @NotNull de.erethon.factions.war.gear.GearNormalizationConfig getGearNormalizationConfig() {
        return gearNormalizationConfig;
    }

    public @Nullable de.erethon.factions.war.gear.GearNormalizer getGearNormalizer() {
        return gearNormalizer;
    }

    /** Loads war/metas.yml: the world-boss timetable. */
    public void loadMetas() {
        File file = FileUtil.initFile(this, new File(WAR, "metas.yml"), "defaults/metas.yml");
        org.bukkit.configuration.file.YamlConfiguration config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        for (String problem : de.erethon.factions.meta.MetaTimetableConfig.validate(config)) {
            FLogger.WARN.log("war/metas.yml: " + problem);
        }
        if (metaScheduler != null) {
            metaScheduler.apply(de.erethon.factions.meta.MetaTimetableConfig.load(config));
        }
    }

    public @NotNull de.erethon.factions.meta.MetaScheduler getMetaScheduler() {
        return metaScheduler;
    }

    /** Keeps the goods of deliveries in line with what the builder's depot asks for the same blocks. */
    public void applyDepotPrices() {
        var cheapest = depotPrices();
        for (String problem : writtenEconomyRules.depotProblems(cheapest)) {
            FLogger.WARN.log("war/economy.yml: " + problem + " This is used until the file is changed.");
        }
        economyRules = writtenEconomyRules.withDepotPrices(cheapest);
        de.erethon.factions.economy.resource.Resource.hide(economyRules.hiddenResources());
    }

    public @NotNull java.util.Map<org.bukkit.Material, Double> depotPrices() {
        return buildPaletteManager == null ? java.util.Map.of() : de.erethon.factions.buildpalette.BlockConversion.cheapest(
                buildPaletteManager.getPalettes(), de.erethon.factions.buildpalette.BlockConversion.serverSteps());
    }

    /** Loads war/economy.yml: offline safety, territory upkeep and the member economy view. */
    public void loadEconomyRules() {
        File file = FileUtil.initFile(this, new File(WAR, "economy.yml"), "defaults/economy.yml");
        org.bukkit.configuration.file.YamlConfiguration config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        writtenEconomyRules = de.erethon.factions.economy.EconomyRules.load(config);
        List<String> depotProblems = writtenEconomyRules.depotProblems(depotPrices()); // applyDepotPrices names them
        for (String problem : de.erethon.factions.economy.EconomyRules.validate(config)) {
            if (!depotProblems.contains(problem)) {
                FLogger.WARN.log("war/economy.yml: " + problem);
            }
        }
        applyDepotPrices();
    }

    /** Loads war/charters.yml: one specialisation per town. */
    public void loadWinnersQuarter() {
        if (winnersQuarter == null) {
            winnersQuarter = new de.erethon.factions.war.WinnersQuarter(this);
        }
        File file = FileUtil.initFile(this, new File(WAR, "quarter.yml"), "defaults/quarter.yml");
        org.bukkit.configuration.file.YamlConfiguration config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        for (String problem : de.erethon.factions.war.WinnersQuarter.Settings.validate(config)) {
            FLogger.WARN.log("war/quarter.yml: " + problem);
        }
        winnersQuarter.setSettings(de.erethon.factions.war.WinnersQuarter.Settings.load(config));
    }

    public @org.jetbrains.annotations.Nullable de.erethon.factions.war.WinnersQuarter getWinnersQuarter() {
        return winnersQuarter;
    }

    /** Resting, comfort and residents. */
    /** Loads titles.yml: the titles of factions and their members in each alliance. */
    public void loadTitles() {
        File file = FileUtil.initFile(this, new File(getDataFolder(), "titles.yml"), "defaults/titles.yml");
        org.bukkit.configuration.file.YamlConfiguration config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        for (String problem : de.erethon.factions.faction.FactionTitles.validate(config)) {
            FLogger.ERROR.log("titles.yml: " + problem);
        }
        factionTitles = de.erethon.factions.faction.FactionTitles.load(config);
    }

    public @NotNull de.erethon.factions.faction.FactionTitles getFactionTitles() {
        return factionTitles;
    }

    /** Loads hunger.yml: how fast players get hungry. */
    public void loadHunger() {
        File file = FileUtil.initFile(this, new File(getDataFolder(), "hunger.yml"), "defaults/hunger.yml");
        org.bukkit.configuration.file.YamlConfiguration config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        for (String problem : de.erethon.factions.player.Hunger.Settings.validate(config)) {
            FLogger.ERROR.log("hunger.yml: " + problem);
        }
        de.erethon.factions.player.Hunger.Settings settings = de.erethon.factions.player.Hunger.Settings.load(config);
        if (hunger == null) {
            hunger = new de.erethon.factions.player.Hunger(this, settings);
        } else {
            hunger.setSettings(settings);
        }
    }

    public void loadHome() {
        File folder = new File(getDataFolder(), "home");
        folder.mkdirs();
        File file = FileUtil.initFile(this, new File(folder, "home.yml"), "defaults/home.yml");
        org.bukkit.configuration.file.YamlConfiguration config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        for (String problem : HomeConfig.validate(config)) {
            FLogger.ERROR.log("home/home.yml: " + problem);
        }
        if (homeService == null) {
            homeService = new HomeService(this, HomeConfig.load(config));
        } else {
            homeService.setConfig(HomeConfig.load(config));
        }
    }

    public RecruitmentService getRecruitmentService() {
        return recruitmentService;
    }

    public HomeService getHomeService() {
        return homeService;
    }

    public void loadTownCharters() {
        File file = FileUtil.initFile(this, new File(WAR, "charters.yml"), "defaults/charters.yml");
        org.bukkit.configuration.file.YamlConfiguration config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        for (String problem : de.erethon.factions.economy.charter.TownCharters.validate(config)) {
            FLogger.WARN.log("war/charters.yml: " + problem);
        }
        townCharters = de.erethon.factions.economy.charter.TownCharters.load(config);
    }

    public @org.jetbrains.annotations.Nullable de.erethon.factions.faction.TownRuins getTownRuins() {
        return townRuins;
    }

    public @NotNull de.erethon.factions.economy.charter.TownCharters getTownCharters() {
        return townCharters;
    }

    public @NotNull de.erethon.factions.economy.EconomyRules getEconomyRules() {
        return economyRules;
    }

    /** Loads living/living.yml: the regions nobody can claim, and what happens in them. */
    public void loadLiving() {
        LivingConfig config = readLivingConfig();
        if (livingRegions != null) livingRegions.apply(config);
    }

    private @NotNull LivingConfig readLivingConfig() {
        File folder = new File(getDataFolder(), "living");
        folder.mkdirs();
        File file = FileUtil.initFile(this, new File(folder, "living.yml"), "defaults/living.yml");
        org.bukkit.configuration.file.YamlConfiguration config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        for (String problem : LivingConfig.validate(config)) {
            FLogger.WARN.log("living/living.yml: " + problem);
        }
        return LivingConfig.load(config);
    }

    public @Nullable LivingRegions getLivingRegions() {
        return livingRegions;
    }

    /** Loads war/landsturm.yml: militia for outnumbered defenders and mercenary contracts. */
    public void loadLandsturm() {
        File file = FileUtil.initFile(this, new File(WAR, "landsturm.yml"), "defaults/landsturm.yml");
        org.bukkit.configuration.file.YamlConfiguration config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        for (String problem : de.erethon.factions.war.landsturm.LandsturmConfig.validate(config)) {
            FLogger.WARN.log("war/landsturm.yml: " + problem);
        }
        if (landsturm != null) {
            landsturm.apply(de.erethon.factions.war.landsturm.LandsturmConfig.load(config));
        }
    }

    public @Nullable de.erethon.factions.war.landsturm.Landsturm getLandsturm() {
        return landsturm;
    }

    public @Nullable de.erethon.factions.war.landsturm.Mercenaries getMercenaries() {
        return mercenaries;
    }

    /** Loads war/edicts.yml: the imperial edict pool the season winner votes from. */
    public void loadEdicts() {
        File file = FileUtil.initFile(this, new File(WAR, "edicts.yml"), "defaults/edicts.yml");
        org.bukkit.configuration.file.YamlConfiguration config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        for (String problem : de.erethon.factions.war.edict.EdictConfig.validate(config)) {
            FLogger.WARN.log("war/edicts.yml: " + problem);
        }
        edictConfig = de.erethon.factions.war.edict.EdictConfig.load(config);
    }

    public @NotNull de.erethon.factions.war.edict.EdictConfig getEdictConfig() {
        return edictConfig;
    }

    public @NotNull de.erethon.factions.war.edict.EdictService getEdictService() {
        return edictService;
    }

    public @Nullable de.erethon.factions.war.edict.EdictService getEdictServiceOrNull() {
        return edictService;
    }

    /** Loads war/population.yml: alliance join balancing, recruit bonus and free switch. */
    public void loadPopulation() {
        File file = FileUtil.initFile(this, new File(WAR, "population.yml"), "defaults/population.yml");
        org.bukkit.configuration.file.YamlConfiguration config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        for (String problem : de.erethon.factions.alliance.PopulationConfig.validate(config)) {
            FLogger.WARN.log("war/population.yml: " + problem);
        }
        populationConfig = de.erethon.factions.alliance.PopulationConfig.load(config);
    }

    public @NotNull de.erethon.factions.alliance.PopulationConfig getPopulationConfig() {
        return populationConfig;
    }

    public @NotNull de.erethon.factions.alliance.AlliancePopulation getAlliancePopulation() {
        return alliancePopulation;
    }

    public @NotNull de.erethon.factions.alliance.AllianceChoice getAllianceChoice() {
        return allianceChoice;
    }

    /** Loads war/campaign.yml: resource nodes, war effort board, contribution tracks and the chronicle. */
    public void loadCampaign() {
        File file = FileUtil.initFile(this, new File(WAR, "campaign.yml"), "defaults/campaign.yml");
        org.bukkit.configuration.file.YamlConfiguration config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        for (String problem : de.erethon.factions.war.campaign.CampaignConfig.validate(config)) {
            FLogger.WARN.log("war/campaign.yml: " + problem);
        }
        if (warCampaign != null) {
            warCampaign.setConfig(de.erethon.factions.war.campaign.CampaignConfig.load(config));
        }
    }

    public @NotNull de.erethon.factions.war.campaign.WarCampaign getWarCampaign() {
        return warCampaign;
    }

    public @NotNull de.erethon.factions.war.LogisticsConfig getLogisticsConfig() {
        return logisticsConfig;
    }

    public void loadTaxManager() {
        taxManager = new TaxManager();
    }

    public void loadWarHistory() {
        warHistory = new WarHistory(WAR_HISTORY);
        warHistory.load();
    }

    public void initializeBlockLogSystem() {
        try {
            FLogger.INFO.detail("Initializing block logging system...");
            YamlConfiguration config = YamlConfiguration.loadConfiguration(new File(Bukkit.getWorldContainer(), "environment.yml"));
            try {
                BedrockDBConnection connection = new BedrockDBConnection(config.getString("dbUrl"),
                        config.getString("dbUser"),
                        config.getString("dbPassword"),
                        "org.postgresql.ds.PGSimpleDataSource", fConfig.getDatabaseMaximumConnections(), fConfig.getDatabaseMinimumIdleConnections());
                blockLogManager = new BlockLogManager(this, connection);
                blockLogManager.initialize();
            }
            catch (Exception e) {
                QuestsXL.log("Failed to connect to database. Block logging will not work.");
                e.printStackTrace();
                return;
            }

            baselineManager = new BaselineManager(this, regionSchematicManager, blockLogManager);
            renaturationService = new RenaturationService(this, blockLogManager, baselineManager);
            renaturationService.startSweepTask();
            if (blockLogRetentionTask != null) {
                blockLogRetentionTask.cancel();
            }
            blockLogRetentionTask = Bukkit.getScheduler().runTaskTimerAsynchronously(this,
                    () -> blockLogManager.dropOldMonths(fConfig.getBlockLogRetentionDays()), TickUtil.MINUTE, TickUtil.HOUR * 24);
            mapUpdateSessionManager = new MapUpdateSessionManager();

            if (Bukkit.getPluginManager().isPluginEnabled("FastAsyncWorldEdit")
                    || Bukkit.getPluginManager().isPluginEnabled("WorldEdit")) {
                faweBlockLogBridge = new FaweBlockLogBridge(this, blockLogManager);
                faweBlockLogBridge.register();
            }

            FLogger.INFO.detail("Block logging system initialized successfully");
        } catch (Exception e) {
            FLogger.ERROR.log("Failed to initialize block logging system: " + e.getMessage());
            e.printStackTrace();
        }
    }

    public void runTasks() {
        factionCache.runKickTask();
        townRuins = new de.erethon.factions.faction.TownRuins(this);
        townRuins.startTask();
        alliancePopulation.start();
        if (taxManager != null) {
            taxManager.runFactionTaxTask();
        }
        runSaveDataTask();
        runBackupTask();
        if (Bukkit.getPluginManager().isPluginEnabled("PrometheusExporter")) {
            updateStatisticsTask();
        }
        if (fConfig.isWebEnabled()) {
            runWebCacheUpdateTask();
        }
    }

    public void loadCommands() {
        setCommandCache(fCommandCache = new FCommandCache(this));
        fCommandCache.register(this);
    }

    public void registerListeners() {
        if (blockLogManager != null) {
            register(blockLogListener = new BlockLogListener(this, blockLogManager));
        }
        if (renaturationService != null) {
            register(renaturationService); // Register as listener for chunk load events
        }
        register(blockProtectionListener = new BlockProtectionListener());
        if (Aergia.inst().getDiscordConfig().isEnabled()) {
            register(discordBotListener = new DiscordBotListener());
        }
        register(new de.erethon.factions.region.protection.NoHoppers(this));
        register(loggedOutPlayers = new de.erethon.factions.loggedout.LoggedOutPlayers(this));
        loggedOutPlayers.start();
        register(entityProtectionListener = new EntityProtectionListener());
        de.erethon.factions.region.protection.PlayerCombatRule.register();
        register(fPlayerListener = new FPlayerListener());
        register(uiFactionsListener = new UIFactionsListener());
        register(warListener = new WarListener());
        register(deadLandsService = new DeadLandsService(this));
        deadLandsService.start();
        register(homeService);
        register(hunger);
        homeService.start();
        register(recruitmentService = new RecruitmentService(this));
        recruitmentService.start();
        register(atmosphereService = new AtmosphereService(this, deadLandsService));
        atmosphereService.start();
        if (Bukkit.getPluginManager().isPluginEnabled("Hephaestus")) {
            register(new de.erethon.factions.war.logistics.WarSupplyItems(this));
            register(gearNormalizer = new de.erethon.factions.war.gear.GearNormalizer(this));
        }
    }

    private void register(Listener listener) {
        Bukkit.getPluginManager().registerEvents(listener, this);
    }

    public void registerAergiaPlaceholders() {
        // Add UI components.
        for (FPlayer fPlayer : fPlayerCache.getCachedUsers()) {
            uiFactionsListener.applyToUIUpdater(fPlayer.getUIUpdater());
        }
        // Register faction placeholders.
        ChatPlaceholders.register(ChatPlaceholder.builder()
                .placeholder("faction")
                .baseBuilder((s, r, aq) -> {
                    FPlayer fSender = fPlayerCache.getByPlayer(s.getPlayer());
                    // Leaders choose the name themselves, so it is never read as tags: a click in it would sit in every chat line
                    Component faction = fSender.hasFaction() ? Component.text(fSender.getFaction().getDisplayShortName()) : FMessage.GENERAL_LONER.message();
                    return Component.text(fSender.hasAlliance() && fSender.getAlliance().hasIcon() ? fSender.getAlliance().getIcon() + " " : "")
                            .append(Component.text()
                                    .color(fSender.getAllianceColor())
                                    .append(MessageUtil.parse("<dark_gray>[</dark_gray>"))
                                    .append(faction)
                                    .append(MessageUtil.parse("<dark_gray>]</dark_gray> "))
                                    .build());
                })
                .clickBuilder((s, r, aq) -> {
                    FPlayer fPlayer = fPlayerCache.getByPlayer(s.getPlayer());
                    return !fPlayer.hasFaction() ? null : ClickEvent.suggestCommand("/f show " + fPlayer.getFaction().getName());
                })
                .addHoverInfo((s, r, aq) -> {
                    FPlayer fPlayer = fPlayerCache.getByPlayer(s.getPlayer());
                    return !fPlayer.hasFaction() ? null : MessageUtil.parse("<gold>Fraktion</gold><dark_gray>:</dark_gray> ")
                            .append(Component.text(fPlayer.getFaction().getName(), net.kyori.adventure.text.format.NamedTextColor.GRAY));
                })
                .build());
        ChatPlaceholders.register(ChatPlaceholder.builder()
                .placeholder("faction-rank")
                .baseStringBuilder((s, r, aq) -> {
                    FPlayer fPlayer = fPlayerCache.getByPlayer(s.getPlayer());
                    if (!fPlayer.hasFaction()) {
                        return "";
                    }
                    return fPlayer.isAdminRaw() ? fConfig.getFactionChatAdminIcon() : fPlayer.isMod() ? fConfig.getFactionChatModIcon() : "";
                })
                .build());
        ChatPlaceholders.register(ChatPlaceholder.builder()
                .placeholder("faction-title")
                .baseBuilder((s, r, aq) -> {
                    FPlayer fPlayer = fPlayerCache.getByPlayer(s.getPlayer());
                    if (!fPlayer.hasFaction()) {
                        return Component.empty();
                    }
                    return Component.text(fPlayer.getTitle()); // Plain text, as players are meant to choose it
                })
                .build());
        HoverInfo info = (sender, recipient, aq) -> {
            FPlayer fSender = fPlayerCache.getByPlayer(sender.getPlayer());
            return FMessage.PLACEHOLDER_ALLIANCE_DISPLAY.message(fSender.getAllianceTag())
                    .appendNewline()
                    .append(FMessage.PLACEHOLDER_FACTION_DISPLAY.message(fSender.getFactionTag()))
                    .append(!fSender.hasFaction() ? Component.empty() : Component.newline().append(FMessage.PLACEHOLDER_RANK_DISPLAY.message(
                            factionTitles.rank(fSender.getFaction(), fSender.getUniqueId(), recipient.getPlayer().locale()))))
                    .appendNewline()
                    .appendNewline();
        };
        // Replace default display name placeholder.
        ChatPlaceholder displayNamePlaceholder = ChatPlaceholders.get("player-display-name");
        if (displayNamePlaceholder != null) {
            displayNamePlaceholder.setBaseTextBuilder((s, r, aq) -> Component.text()
                    .color(fPlayerCache.getByPlayer(s.getPlayer()).getAllianceColor())
                    .content(s.getLastName())
                    .build());
        }
        // Add hover info to default placeholders.
        registerPlaceholderInfo("player-name", info);
        registerPlaceholderInfo("player-display-name", info);
        registerPlaceholderInfo("recipient-name", info);
        registerPlaceholderInfo("recipient-display-name", info);
    }

    private void registerPlaceholderInfo(String placeholder, HoverInfo info) {
        ChatPlaceholder chatPlaceholder = ChatPlaceholders.get(placeholder);
        if (chatPlaceholder == null) {
            return;
        }
        HoverEventBuilder hoverBuilder = chatPlaceholder.getHoverEventBuilder();
        if (hoverBuilder == null) {
            return;
        }
        hoverBuilder.addHoverInfo(AERGIA_PLACEHOLDER_WEIGHT, info);
    }

    public void unregisterAergiaPlaceholders() {
        if (fPlayerCache == null) {
            return;
        }
        // Remove added UI components.
        for (FPlayer fPlayer : fPlayerCache.getCachedUsers()) {
            // Somebody who was looked up while offline, such as a member of a faction, is in the cache without a player.
            if (fPlayer.getPlayer() == null || fPlayer.getUIUpdater() == null) {
                continue;
            }
            fPlayer.getUIBossBar().getCenter().remove(UIFactionsListener.FACTIONS_INFO_ID);
            fPlayer.getUIBossBar().getCenter().remove(UIFactionsListener.REGION_DISPLAY_ID);
            fPlayer.getUIBossBar().getRight().remove(UIFactionsListener.RESTED_ID);
            fPlayer.getUIBossBar().getRight().remove(UIFactionsListener.WAR_ID);
            fPlayer.getUIActionBar().getCenter().remove(AutomatedChunkManager.ACTION_BAR_ID);
        }
        // Remove faction placeholders.
        ChatPlaceholders.unregister("faction");
        ChatPlaceholders.unregister("faction-rank");
        ChatPlaceholders.unregister("faction-title");
        // Remove hover info of default placeholders.
        unregisterPlaceholderInfo("player-name");
        unregisterPlaceholderInfo("player-display-name");
        unregisterPlaceholderInfo("recipient-name");
        unregisterPlaceholderInfo("recipient-display-name");
    }

    private void unregisterPlaceholderInfo(String placeholder) {
        ChatPlaceholder chatPlaceholder = ChatPlaceholders.get(placeholder);
        if (chatPlaceholder == null || chatPlaceholder.getHoverEventBuilder() == null) {
            return;
        }
        chatPlaceholder.getHoverEventBuilder().removeHoverInfo(AERGIA_PLACEHOLDER_WEIGHT);
    }

    public void registerCustomEntities() {
        EntityType.customEntities.put("factions_crystal_charge_carrier", Map.entry(this, CrystalChargeCarrier.class));
        EntityType.customEntities.put("factions_objective_guard", Map.entry(this, ObjectiveGuard.class));
        EntityType.customEntities.put("factions_revolutionary", Map.entry(this, Revolutionary.class));
        EntityType.customEntities.put("factions_councillor", Map.entry(this, Councillor.class));
    }

    public void registerQXLComponents() {
        QuestsXL qxl = QuestsXL.get();
        if (qxl == null) {
            return;
        }
        de.erethon.factions.integration.qxl.AllianceVariables.register(this);
        // Actions
        qxl.registerComponent(QRegistries.ACTIONS, "population_happiness", PopulationHappinessAction::new);
        qxl.registerComponent(QRegistries.ACTIONS, "faction_resource", FactionResourceAction::new);
        qxl.registerComponent(QRegistries.ACTIONS, "faction_war_supply", FactionWarSupplyAction::new);
        qxl.registerComponent(QRegistries.ACTIONS, "faction_war_effort", de.erethon.factions.integration.qxl.action.FactionWarEffortAction::new);
        qxl.registerComponent(QRegistries.ACTIONS, "faction_war_council", de.erethon.factions.integration.qxl.action.FactionWarCouncilAction::new);
        qxl.registerComponent(QRegistries.ACTIONS, "scaled_level", de.erethon.factions.integration.qxl.action.ScaledLevelAction::new);
        qxl.registerComponent(QRegistries.ACTIONS, "rescue_resident", de.erethon.factions.integration.qxl.action.RescueResidentAction::new);
        qxl.registerComponent(QRegistries.ACTIONS, "alliance_status", de.erethon.factions.integration.qxl.action.AllianceStatusAction::new);
        // Conditions
        qxl.registerComponent(QRegistries.CONDITIONS, "alliance", AllianceCondition::new);
        qxl.registerComponent(QRegistries.CONDITIONS, "faction_building", FactionBuildingCondition::new);
        qxl.registerComponent(QRegistries.CONDITIONS, "faction_money", FactionMoneyCondition::new);
        qxl.registerComponent(QRegistries.CONDITIONS, "faction_region", FactionRegionCondition::new);
        qxl.registerComponent(QRegistries.CONDITIONS, "has_faction", HasFactionCondition::new);
        qxl.registerComponent(QRegistries.CONDITIONS, "faction_population", PopulationCondition::new);
        qxl.registerComponent(QRegistries.CONDITIONS, "faction_unrest", UnrestCondition::new);
        qxl.registerComponent(QRegistries.CONDITIONS, "war_phase", WarPhaseCondition::new);
        qxl.registerComponent(QRegistries.CONDITIONS, "region_threat", de.erethon.factions.integration.qxl.condition.RegionThreatCondition::new);
        qxl.registerComponent(QRegistries.CONDITIONS, "region_standing", de.erethon.factions.integration.qxl.condition.RegionStandingCondition::new);
        // Objectives
        qxl.registerComponent(QRegistries.OBJECTIVES, "change_alliance", ChangeAllianceObjective::new);
        qxl.registerComponent(QRegistries.OBJECTIVES, "faction_create", FactionCreateObjective::new);
        qxl.registerComponent(QRegistries.OBJECTIVES, "faction_disband", FactionDisbandObjective::new);
        qxl.registerComponent(QRegistries.OBJECTIVES, "faction_region", FactionRegionObjective::new);
        qxl.registerComponent(QRegistries.OBJECTIVES, "faction_join", JoinFactionObjective::new);
        qxl.registerComponent(QRegistries.OBJECTIVES, "faction_leave", LeaveFactionObjective::new);
    }

    /* Web */

    public void runWebApplication() {
        if (!fConfig.isWebEnabled()) {
            return;
        }
        FLogger.WEB.log("Starting web application...");
        try {
            regionHttpServer = new RegionHttpServer();
            regionHttpServer.start();
        } catch (Exception e) {
            FLogger.ERROR.log("Failed to start web application: " + e.getMessage());
        }
    }

    public void stopWebApplication() {
        if (regionHttpServer != null) {
            try {
                FLogger.WEB.log("Stopping web application...");
                regionHttpServer.stopServer();
            } catch (Exception e) {
                FLogger.ERROR.log("Failed to stop web application: " + e.getMessage());
            }
        }
    }

    /* Tasks */

    public void runSaveDataTask() {
        if (saveDataTask != null) {
            saveDataTask.cancel();
        }
        long interval = fConfig.getAutoSaveInterval() * TickUtil.MINUTE;
        saveDataTask = Bukkit.getScheduler().runTaskTimer(this, this::autosave, interval, interval);
        if (pendingSavesTask != null) {
            pendingSavesTask.cancel();
        }
        pendingSavesTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
            payments.tick();
            pendingSaves.tick(SAVE_NANOS);
        }, 1, 1);
    }

    public void runBackupTask() {
        if (backupTask != null) {
            backupTask.cancel();
            backupTask = null;
        }
        if (fConfig.getBackupInterval() <= 0 || !fConfig.getBackupRetention().enabled()) {
            return;
        }
        long interval;
        try {
            interval = Math.multiplyExact(fConfig.getBackupInterval(), TickUtil.MINUTE);
        } catch (ArithmeticException invalid) {
            getLogger().warning("The backup interval is too large. Scheduled backups are disabled.");
            return;
        }
        backupTask = Bukkit.getScheduler().runTaskTimerAsynchronously(this, this::createBackup, interval, interval);
    }

    public void updateStatisticsTask() {
        if (updateStatisticsTask != null) {
            updateStatisticsTask.cancel();
        }
        long interval = fConfig.getUpdateStatisticsInterval() * TickUtil.MINUTE;
        updateStatisticsTask = Bukkit.getScheduler().runTaskTimerAsynchronously(this, FStatistics::update, interval, interval);
    }

    public void runWebCacheUpdateTask() {
        if (webCacheUpdateTask != null) {
            webCacheUpdateTask.cancel();
        }
        long interval = fConfig.getWebCacheUpdateInterval() * TickUtil.MINUTE;
        webCacheUpdateTask = Bukkit.getScheduler().runTaskTimerAsynchronously(this, this::updateWebCache, interval, interval);
    }

    /* Data storing */

    public synchronized void createBackup() {
        try {
            DataBackups.create(getDataFolder().toPath(), fConfig.getBackupRetention());
        } catch (IOException failure) {
            getLogger().log(java.util.logging.Level.WARNING, "Failed to create the Factions data backup", failure);
        }
    }

    /** Collects the state of everything on the main thread, a little per tick. Only what changed is written, in the background. */
    private void autosave() {
        FLogger.DEBUG.log("Saving data...");
        List<Runnable> saves = new ArrayList<>();
        allianceCache.forEach(alliance -> saves.add(alliance::saveNow));
        factionCache.forEach(faction -> saves.add(faction::saveNow));
        for (RegionCache cache : regionManager) {
            cache.forEach(region -> saves.add(() -> {
                if (cache.getById(region.getId()) == region) { // It may have been deleted meanwhile
                    region.saveNow();
                }
            }));
        }
        saves.add(databaseManager::saveAllRegionStates);
        saves.addAll(fPlayerCache.saves());
        saves.add(portalManager::saveAll);
        saves.add(markerCache::saveAll);
        saves.add(warHistory::saveAll);
        saves.add(war::save);
        pendingSaves.regular(saves);
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            regionBorderCalculator.saveCache();
        });
    }

    /** Saves everything at once, for the shutdown. */
    public void saveData() {
        FLogger.DEBUG.log("Saving data...");
        pendingSaves.cancelRegular();
        pendingSaves.flush();
        // Each part on its own here too, as one broken faction must not cost the players and the war their data.
        shutDown("alliances", allianceCache, AllianceCache::saveAll);
        shutDown("factions", factionCache, FactionCache::saveAll);
        shutDown("regions", regionManager, RegionManager::saveAll);
        shutDown("region states", databaseManager, FDatabaseManager::saveAllRegionStates);
        shutDown("region borders", regionBorderCalculator, RegionBorderCalculator::saveCache);
        shutDown("players", fPlayerCache, FPlayerCache::saveAll);
        shutDown("portals", portalManager, PortalManager::saveAll);
        shutDown("markers", markerCache, MarkerCache::saveAll);
        shutDown("war history", warHistory, WarHistory::saveAll);
        shutDown("war", war, War::save);
    }

    public void updateWebCache() {
        FLogger.DEBUG.log("Updating web cache...");
        regionHttpServer.getCache().updateCache();
    }

    public void ensureTeamForPlayer(@NotNull Player player) {
        if (Bukkit.getPluginManager().getPlugin("Hecate") == null) {
            return;
        }
        TeamManager teamManager = Hecate.getInstance().getSpellbook().getTeamManager();
        FPlayer fPlayer = fPlayerCache.getByPlayerIfCached(player);
        if (fPlayer == null || fPlayer.getAlliance() == null) {
            return;
        }
        Alliance alliance = fPlayer.getAlliance();
        SpellbookTeam team = getTeam(teamManager, alliance);
        if (teamManager.getTeam(player) == team) {
            return;
        }
        teamManager.setTeam(player, team);
        FLogger.WAR.detail("Added player " + player.getName() + " to team " + team.name() + " (" + team.id() + ") for alliance " + alliance.getName() + " (" + alliance.getId() + ")");
    }

    private static SpellbookTeam getTeam(TeamManager teamManager, Alliance alliance) {
        SpellbookTeam team = teamManager.getTeam(String.valueOf(alliance.getId()));
        if (team == null) {
            Color color = Color.fromRGB(alliance.getColor().red(), alliance.getColor().green(), alliance.getColor().blue());
            teamManager.createTeam(String.valueOf(alliance.getId()), alliance.getName(), color);
            team = teamManager.getTeam(String.valueOf(alliance.getId()));
        }
        return team;
    }

    /**
     * Lets spells treat a mob like a player of the alliance.
     *
     * @param alliance null once the mob is gone
     */
    public void setTeamOfMob(@NotNull LivingEntity mob, @Nullable Alliance alliance) {
        if (Bukkit.getPluginManager().getPlugin("Hecate") == null) {
            return;
        }
        TeamManager teamManager = Hecate.getInstance().getSpellbook().getTeamManager();
        if (alliance == null) {
            teamManager.removeEntityFromTeam(mob);
        } else {
            teamManager.addEntityToTeam(mob, getTeam(teamManager, alliance), false);
        }
    }

    /* Getters and setters */

    public @NotNull Registry<String, Function<ConfigurationSection, Poll<?>>> getPollDeserializerRegistry() {
        return pollDeserializerRegistry;
    }

    public @NotNull FConfig getFConfig() {
        return fConfig;
    }

    public @NotNull FPolicyConfig getFPolicyConfig() {
        return fPolicyConfig;
    }

    public @NotNull de.erethon.factions.economy.project.TownProjects getTownProjects() {
        return townProjects;
    }

    public @NotNull de.erethon.factions.economy.contract.TownContracts getTownContracts() {
        return townContracts;
    }

    public @NotNull FDatabaseManager getDatabaseManager() {
        return databaseManager;
    }

    public @NotNull AllianceCache getAllianceCache() {
        return allianceCache;
    }

    public @NotNull FactionCache getFactionCache() {
        return factionCache;
    }

    public @NotNull RegionManager getRegionManager() {
        return regionManager;
    }

    public @NotNull RegionBorderCalculator getRegionBorderCalculator() {
        return regionBorderCalculator;
    }

    public @NotNull FPlayerCache getFPlayerCache() {
        return fPlayerCache;
    }

    public @NotNull PortalManager getPortalManager() {
        return portalManager;
    }

    public @NotNull FCommandCache getFCommandCache() {
        return fCommandCache;
    }

    public @NotNull BuildPaletteManager getBuildPaletteManager() {
        return buildPaletteManager;
    }

    public @NotNull BuildingManager getBuildingManager() {
        return buildingManager;
    }

    public @NotNull BuildSiteCache getBuildSiteCache() {
        return buildSiteCache;
    }

    public @NotNull MarkerCache getMarkerCache() {
        return markerCache;
    }

    public @NotNull WarHistory getWarHistory() {
        return warHistory;
    }

    public @NotNull RegionSchematicManager getRegionSchematicManager() {
        return regionSchematicManager;
    }

    public @Nullable War getWar() {
        return war;
    }

    public @NotNull WarPhase getCurrentWarPhase() {
        return war.getCurrentPhase();
    }

    public @Nullable TaxManager getTaxManager() {
        return taxManager;
    }

    public @NotNull BlockProtectionListener getBlockProtectionListener() {
        return blockProtectionListener;
    }

    public @NotNull DiscordBotListener getDiscordBotListener() {
        return discordBotListener;
    }

    public @NotNull EntityProtectionListener getEntityProtectionListener() {
        return entityProtectionListener;
    }

    public @NotNull FPlayerListener getFPlayerListener() {
        return fPlayerListener;
    }

    public @NotNull UIFactionsListener getUIFactionsListener() {
        return uiFactionsListener;
    }

    public @NotNull de.erethon.factions.loggedout.LoggedOutPlayers getLoggedOutPlayers() {
        return loggedOutPlayers;
    }

    public @NotNull WarListener getWarListener() {
        return warListener;
    }

    public @Nullable RegionHttpServer getRegionHttpServer() {
        return regionHttpServer;
    }

    public @Nullable de.erethon.factions.blocklog.BlockLogManager getBlockLogManager() {
        return blockLogManager;
    }

    public @Nullable de.erethon.factions.blocklog.BaselineManager getBaselineManager() {
        return baselineManager;
    }

    public @Nullable de.erethon.factions.blocklog.RenaturationService getRenaturationService() {
        return renaturationService;
    }

    public @Nullable MapUpdateSessionManager getMapUpdateSessionManager() {
        return mapUpdateSessionManager;
    }

    public boolean hasEconomyProvider() {
        return Bukkit.getPluginManager().isPluginEnabled("Tyche") && economyService != null;
    }

    /** The money of factions and alliances. Null without an economy. */
    public AccountBook getAccountBook() {
        return accountBook;
    }

    /** For everything that depends on money being taken first. */
    public @NotNull Payments getPayments() {
        return payments;
    }

    public EconomyService getEconomyService() {
        return economyService;
    }

    /* Statics */

    public static @NotNull File getPlayerFile(@NotNull UUID uuid) {
        return new File(PLAYERS, uuid + ".yml");
    }

    public static @NotNull Factions get() {
        return instance;
    }

    public static @NotNull Factions getInstance() {
        return instance;
    }

    public static void log(String message) {
        get().getLogger().info(message);
    }

    public static void log(Component message) {
        get().getComponentLogger().info(message);
    }

}

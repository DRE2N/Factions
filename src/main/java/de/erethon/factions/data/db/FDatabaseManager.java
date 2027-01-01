package de.erethon.factions.data.db;

import com.zaxxer.hikari.HikariDataSource;
import de.erethon.bedrock.database.BedrockDBConnection;
import de.erethon.bedrock.database.EDatabaseManager;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.building.BuildSite;
import de.erethon.factions.data.db.dao.FStateDao;
import de.erethon.factions.economy.contract.TownContract;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.entity.FLegalEntity;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.ClaimableRegion;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionCache;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.util.DataBackups;
import de.erethon.factions.util.FLogger;
import de.erethon.factions.war.RegionalWarTracker;
import de.erethon.factions.war.WarHistory;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jdbi.v3.core.Jdbi;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Loads on the calling thread. Saves only take over the finished state there and write it in the background, see {@link WriteQueue}.
 */
public class FDatabaseManager extends EDatabaseManager {

    private static final int THREADS = 2;
    private static final long SHUTDOWN_LIMIT = 60_000;
    private static final String FACTIONS = "f_factions", ALLIANCES = "f_alliance_state", PLAYERS = "f_players", BUILD_SITES = "f_build_sites",
            WAR = "f_war_state", CARAVANS = "f_active_caravan_routes", REGION_WARS = "f_region_war_state", NAMED = "f_named_state",
            STRUCTURES = "f_war_structure_state", OWNERSHIP = "f_region_ownership", WAR_HISTORY = "f_war_history", FILES = "file";

    private final Factions plugin;
    private FStateDao stateDao;
    private java.util.Map<List<Object>, FStateDao.RegionState> regionStates;
    private CompletableFuture<Void> projectChanges = CompletableFuture.completedFuture(null);
    /** What was saved last. */
    private final Map<WriteQueue.Key, Object> saved = new ConcurrentHashMap<>();
    private final WriteQueue writes = new WriteQueue(asyncExecutor, 5000, message -> FLogger.ERROR.log(message));

    public FDatabaseManager(Factions plugin, BedrockDBConnection connection) {
        super(connection, Executors.newFixedThreadPool(THREADS, Thread.ofPlatform().name("Factions-Database-", 1).factory()));
        this.plugin = plugin;
        getInitializationFuture().whenComplete((unused, throwable) -> {
            if (throwable != null) {
                FLogger.ERROR.log("Factions database initialization failed: " + throwable.getMessage());
                throwable.printStackTrace();
                return;
            }
            stateDao = getDao(FStateDao.class);
            FLogger.INFO.log("Factions database initialized");
        });
    }

    @Override
    protected CompletableFuture<Void> initializeSchema() {
        return CompletableFuture.runAsync(() -> jdbi.useHandle(handle -> {
            handle.execute("""
                CREATE TABLE IF NOT EXISTS f_schema_version (
                    version INTEGER PRIMARY KEY,
                    applied_at TIMESTAMP NOT NULL DEFAULT NOW()
                )
                """);

            handle.execute("""
                CREATE TABLE IF NOT EXISTS f_alliance_state (
                    alliance_id INTEGER PRIMARY KEY,
                    uuid UUID NOT NULL,
                    name TEXT NOT NULL,
                    description TEXT,
                    state TEXT NOT NULL DEFAULT '',
                    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
                )
                """);

            handle.execute("""
                CREATE TABLE IF NOT EXISTS f_factions (
                    faction_id INTEGER PRIMARY KEY,
                    uuid UUID NOT NULL,
                    alliance_id INTEGER,
                    name TEXT NOT NULL,
                    description TEXT,
                    state TEXT NOT NULL DEFAULT '',
                    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
                )
                """);

            handle.execute("""
                CREATE TABLE IF NOT EXISTS f_players (
                    player_uuid UUID PRIMARY KEY,
                    state TEXT NOT NULL DEFAULT '',
                    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
                )
                """);

            handle.execute("""
                CREATE TABLE IF NOT EXISTS f_region_ownership (
                    world_id UUID NOT NULL,
                    region_id INTEGER NOT NULL,
                    owner_faction_id INTEGER,
                    alliance_id INTEGER,
                    last_claiming_price DOUBLE PRECISION NOT NULL DEFAULT 0,
                    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
                    PRIMARY KEY (world_id, region_id)
                )
                """);

            handle.execute("""
                CREATE TABLE IF NOT EXISTS f_faction_economy (
                    faction_id INTEGER PRIMARY KEY,
                    state TEXT NOT NULL DEFAULT '',
                    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
                )
                """);

            handle.execute("""
                CREATE TABLE IF NOT EXISTS f_build_sites (
                    uuid UUID PRIMARY KEY,
                    state TEXT NOT NULL DEFAULT '',
                    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
                )
                """);

            handle.execute("""
                CREATE TABLE IF NOT EXISTS f_build_site_sections (
                    build_site_uuid UUID NOT NULL,
                    section_id TEXT NOT NULL,
                    state TEXT NOT NULL DEFAULT '',
                    PRIMARY KEY (build_site_uuid, section_id)
                )
                """);

            handle.execute("""
                CREATE TABLE IF NOT EXISTS f_build_site_positions (
                    build_site_uuid UUID NOT NULL,
                    position_id TEXT NOT NULL,
                    state TEXT NOT NULL DEFAULT '',
                    PRIMARY KEY (build_site_uuid, position_id)
                )
                """);

            handle.execute("""
                CREATE TABLE IF NOT EXISTS f_build_site_material_progress (
                    build_site_uuid UUID NOT NULL,
                    progress_key TEXT NOT NULL,
                    amount INTEGER NOT NULL DEFAULT 0,
                    PRIMARY KEY (build_site_uuid, progress_key)
                )
                """);

            handle.execute("""
                CREATE TABLE IF NOT EXISTS f_build_site_item_buffers (
                    build_site_uuid UUID NOT NULL,
                    buffer_name TEXT NOT NULL,
                    state TEXT NOT NULL DEFAULT '',
                    PRIMARY KEY (build_site_uuid, buffer_name)
                )
                """);

            handle.execute("""
                CREATE TABLE IF NOT EXISTS f_war_state (
                    id INTEGER PRIMARY KEY DEFAULT 1,
                    state TEXT NOT NULL DEFAULT '',
                    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
                    CHECK (id = 1)
                )
                """);

            handle.execute("""
                CREATE TABLE IF NOT EXISTS f_war_scores (
                    alliance_id INTEGER PRIMARY KEY,
                    total_score INTEGER NOT NULL DEFAULT 0,
                    objective_score INTEGER NOT NULL DEFAULT 0,
                    player_kill_score INTEGER NOT NULL DEFAULT 0,
                    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
                )
                """);

            handle.execute("""
                CREATE TABLE IF NOT EXISTS f_region_war_state (
                    world_id UUID NOT NULL,
                    region_id INTEGER NOT NULL,
                    state TEXT NOT NULL DEFAULT '',
                    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
                    PRIMARY KEY (world_id, region_id)
                )
                """);

            handle.execute("""
                CREATE TABLE IF NOT EXISTS f_war_structure_state (
                    world_id UUID NOT NULL,
                    region_id INTEGER NOT NULL,
                    structure_name TEXT NOT NULL,
                    state TEXT NOT NULL DEFAULT '',
                    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
                    PRIMARY KEY (world_id, region_id, structure_name)
                )
                """);

            handle.execute("""
                CREATE TABLE IF NOT EXISTS f_active_caravan_routes (
                    route_id TEXT PRIMARY KEY,
                    state TEXT NOT NULL DEFAULT '',
                    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
                )
                """);

            handle.execute("""
                CREATE TABLE IF NOT EXISTS f_war_history (
                    end_date BIGINT PRIMARY KEY,
                    state TEXT NOT NULL DEFAULT ''
                )
                """);

            handle.execute("""
                CREATE TABLE IF NOT EXISTS f_town_contracts (
                    id UUID PRIMARY KEY,
                    faction_id INTEGER NOT NULL,
                    alliance_id INTEGER NOT NULL,
                    author UUID NOT NULL,
                    resource TEXT NOT NULL,
                    amount INTEGER NOT NULL,
                    delivered INTEGER NOT NULL DEFAULT 0,
                    reward BIGINT NOT NULL,
                    paid BIGINT NOT NULL DEFAULT 0,
                    expires BIGINT NOT NULL
                )
                """);
            handle.execute("ALTER TABLE f_town_contracts ADD COLUMN IF NOT EXISTS project UUID");
            handle.execute("""
                CREATE TABLE IF NOT EXISTS f_town_projects (
                    id UUID PRIMARY KEY,
                    state TEXT NOT NULL
                )
                """);

            handle.execute("""
                CREATE TABLE IF NOT EXISTS f_named_state (
                    name TEXT PRIMARY KEY,
                    state TEXT NOT NULL DEFAULT '',
                    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
                )
                """);

            handle.execute("CREATE SEQUENCE IF NOT EXISTS f_faction_id_seq MINVALUE 0 START 0");
            handle.createQuery("""
                SELECT setval('f_faction_id_seq', GREATEST(nextval('f_faction_id_seq'), COALESCE(MAX(faction_id), -1) + 1)) FROM f_factions
                """).mapTo(Long.class).one();

            handle.execute("INSERT INTO f_schema_version (version) VALUES (1) ON CONFLICT (version) DO NOTHING");
        }), asyncExecutor);
    }

    @Override
    protected void registerCustomMappers() {
    }

    @Override
    protected void configureJdbiPlugins(Jdbi jdbiInstance) {
        super.configureJdbiPlugins(jdbiInstance);
    }

    public void awaitReady() {
        getInitializationFuture().join();
        if (stateDao == null) {
            stateDao = getDao(FStateDao.class);
        }
    }

    private void save(String table, Object id, Runnable write) {
        awaitReady();
        WriteQueue.Key key = new WriteQueue.Key(table, id);
        synchronized (saved) {
            saved.remove(key);
            writes.submit(key, write);
        }
    }

    /**
     * Saves only if the state is not the one that was saved last.
     *
     * @param state anything that is equal if nothing changed. It is kept in memory
     */
    private void saveIfChanged(String table, Object id, Object state, Runnable write) {
        awaitReady();
        WriteQueue.Key key = new WriteQueue.Key(table, id);
        synchronized (saved) {
            if (state.equals(saved.put(key, state))) {
                return;
            }
            writes.submit(key, () -> {
                try {
                    write.run();
                } catch (RuntimeException | LinkageError e) {
                    saved.remove(key, state); // So that the next save tries it again, even if nothing changes until then
                    throw e;
                }
            });
        }
    }

    /** Stands for a long text without keeping it. */
    private static String fingerprint(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // Every Java has it
        }
    }

    /** Waits for what was saved before, so that nothing older is read. */
    private void awaitSaved(String table, Object id) {
        awaitReady();
        writes.settle(new WriteQueue.Key(table, id)::equals);
    }

    private void awaitSaved(String table) {
        awaitReady();
        writes.settle(key -> key.table().equals(table));
    }

    /** Writes what is left before the connections close. */
    @Override
    public void close() {
        writes.close(SHUTDOWN_LIMIT);
        if (asyncExecutor instanceof ExecutorService executor) {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(SHUTDOWN_LIMIT, TimeUnit.MILLISECONDS)) {
                    FLogger.ERROR.log("The database was still busy on shutdown, lost " + executor.shutdownNow().size() + " changes");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        // The inherited close() logs through the plugin instance that all plugins share. It is gone once one of them is disabled.
        if (dataSource instanceof HikariDataSource pool) {
            pool.close();
        }
    }

    public List<FStateDao.EntityState> loadFactions() {
        awaitSaved(FACTIONS);
        return stateDao.getFactions();
    }

    public int nextFactionId() {
        awaitSaved(FACTIONS);
        return stateDao.getNextFactionId();
    }

    public void saveLegalEntity(FLegalEntity entity, String state) {
        int id = entity.getId();
        UUID uuid = entity.getUniqueId();
        String name = entity.getName(), description = entity.getDescription();
        String print = fingerprint(name + "\n" + description + "\n" + state);
        if (entity instanceof Faction faction) {
            Integer alliance = faction.getAlliance() == null ? null : faction.getAlliance().getId();
            saveIfChanged(FACTIONS, id, print + alliance, () -> stateDao.upsertFaction(id, uuid, alliance, name, description, state));
        } else if (entity instanceof Alliance) {
            saveIfChanged(ALLIANCES, id, print, () -> stateDao.upsertAlliance(id, uuid, name, description, state));
        }
    }

    public Optional<String> loadAllianceState(int id) {
        awaitSaved(ALLIANCES, id);
        return stateDao.getAlliance(id).map(FStateDao.EntityState::state);
    }

    /** @return the unique ID of the alliance, empty if it was never saved */
    public Optional<UUID> loadAllianceId(int id) {
        awaitSaved(ALLIANCES, id);
        return stateDao.getAlliance(id).map(FStateDao.EntityState::uuid);
    }

    public void deleteFaction(int id) {
        save(FACTIONS, id, () -> stateDao.deleteFaction(id));
    }

    public Optional<String> loadPlayerState(UUID uuid) {
        awaitSaved(PLAYERS, uuid);
        return stateDao.getPlayer(uuid).map(FStateDao.PlayerState::state);
    }

    public void savePlayer(FPlayer player, String state) {
        UUID uuid = player.getUniqueId();
        save(PLAYERS, uuid, () -> stateDao.upsertPlayer(uuid, state));
    }

    public Optional<String> loadBuildSiteState(UUID uuid) {
        awaitSaved(BUILD_SITES, uuid);
        return stateDao.getBuildSite(uuid).map(FStateDao.BuildSiteState::state);
    }

    public java.util.Map<UUID, String> loadBuildSiteStates() {
        awaitSaved(BUILD_SITES);
        java.util.Map<UUID, String> states = new java.util.HashMap<>();
        stateDao.getBuildSites().forEach(site -> states.put(site.uuid(), site.state()));
        return states;
    }

    public void saveBuildSite(BuildSite site) {
        UUID uuid = site.getUuid();
        SavedValues state = SavedValues.of(site);
        saveIfChanged(BUILD_SITES, uuid, state, () -> stateDao.upsertBuildSite(uuid, state.toText()));
    }

    public void deleteBuildSite(UUID uuid) {
        save(BUILD_SITES, uuid, () -> stateDao.deleteBuildSite(uuid));
    }

    public Optional<String> loadWarState() {
        awaitSaved(WAR);
        return stateDao.getWarState();
    }

    public void saveWarState(String state) {
        saveIfChanged(WAR, 1, fingerprint(state), () -> stateDao.upsertWarState(state));
    }

    /** Saved states by player of everyone whose state was saved since the given time (logout, changes). */
    public java.util.Map<UUID, String> loadPlayerStatesSince(java.time.Instant since) {
        awaitSaved(PLAYERS);
        java.util.Map<UUID, String> states = new java.util.HashMap<>();
        jdbi.useHandle(handle -> handle.createQuery("SELECT player_uuid, state FROM f_players WHERE updated_at >= :since")
                .bind("since", java.sql.Timestamp.from(since))
                .map((rs, ctx) -> java.util.Map.entry(rs.getObject("player_uuid", UUID.class), rs.getString("state")))
                .forEach(entry -> states.put(entry.getKey(), entry.getValue())));
        return states;
    }

    public Optional<String> loadActiveCaravanRoutesState() {
        awaitSaved(CARAVANS);
        return jdbi.withHandle(handle -> handle.createQuery("SELECT state FROM f_active_caravan_routes WHERE route_id = 'active'")
                .mapTo(String.class)
                .findOne());
    }

    public void saveActiveCaravanRoutesState(String state) {
        saveIfChanged(CARAVANS, "active", fingerprint(state), () -> jdbi.useHandle(handle -> handle.createUpdate("""
                INSERT INTO f_active_caravan_routes (route_id, state, updated_at)
                VALUES ('active', :state, NOW())
                ON CONFLICT (route_id) DO UPDATE SET state = EXCLUDED.state, updated_at = NOW()
                """)
                .bind("state", state)
                .execute()));
    }

    public Optional<String> loadRegionWarState(WarRegion region) {
        awaitSaved(REGION_WARS, List.of(region.getWorldId(), region.getId()));
        return stateDao.getRegionWarState(region.getWorldId(), region.getId());
    }

    public void saveRegionWarState(WarRegion region, String state) {
        UUID world = region.getWorldId();
        int id = region.getId();
        saveIfChanged(REGION_WARS, List.of(world, id), fingerprint(state), () -> stateDao.upsertRegionWarState(world, id, state));
    }

    /**
     * Loads the state of a single part of the plugin.
     *
     * @param oldFile where the state was kept before. It is taken over once
     */
    public YamlConfiguration loadNamedState(String name, java.io.File oldFile) {
        awaitSaved(NAMED, name);
        Optional<String> state = stateDao.getNamedState(name);
        if (state.isPresent() || !oldFile.isFile()) {
            return fromString(state.orElse(""));
        }
        YamlConfiguration old = YamlConfiguration.loadConfiguration(oldFile);
        // At once, as the file is gone afterwards.
        stateDao.upsertNamedState(name, old.saveToString());
        if (!oldFile.renameTo(new java.io.File(oldFile.getParentFile(), oldFile.getName() + ".old"))) {
            FLogger.ERROR.log("Could not rename " + oldFile.getName() + " after moving it to the database.");
        }
        return old;
    }

    public void saveNamedState(String name, YamlConfiguration state) {
        String text = state.saveToString();
        save(NAMED, name, () -> stateDao.upsertNamedState(name, text));
    }

    public Optional<String> loadStructureState(WarRegion region, String name) {
        awaitSaved(STRUCTURES, List.of(region.getWorldId(), region.getId(), name));
        return stateDao.getStructureState(region.getWorldId(), region.getId(), name);
    }

    public void saveStructureState(WarRegion region, String name, String state) {
        UUID world = region.getWorldId();
        int id = region.getId();
        save(STRUCTURES, List.of(world, id, name), () -> stateDao.upsertStructureState(world, id, name, state));
    }

    public void deleteStructureState(WarRegion region, String name) {
        UUID world = region.getWorldId();
        int id = region.getId();
        save(STRUCTURES, List.of(world, id, name), () -> stateDao.deleteStructureState(world, id, name));
    }

    public void saveRegionWarTracker(RegionalWarTracker tracker) {
        Region region = tracker.getRegion();
        if (!(region instanceof WarRegion warRegion)) {
            return;
        }
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.set("tracker", tracker.serialize());
        saveRegionWarState(warRegion, cfg.saveToString());
    }

    public void applyRegionOwnership() {
        awaitSaved(OWNERSHIP);
        for (FStateDao.RegionState row : readRegionStates()) {
            Region region = plugin.getRegionManager().getCache(row.worldId()) == null ? null : plugin.getRegionManager().getCache(row.worldId()).getById(row.regionId());
            if (region == null) {
                continue;
            }
            region.restoreAlliance(row.allianceId() == null ? null : plugin.getAllianceCache().getById(row.allianceId()));
            if (region instanceof ClaimableRegion claimable) {
                if (row.ownerFactionId() != null && plugin.getFactionCache().isUnreadable(row.ownerFactionId())) {
                    claimable.restoreUnreadableOwner(row.ownerFactionId());
                }
                claimable.restoreClaim(row.ownerFactionId() == null ? null : plugin.getFactionCache().getById(row.ownerFactionId()),
                        row.lastClaimingPrice());
            }
        }
    }

    public void saveRegionState(Region region) {
        Integer allianceId = region.getAlliance() == null ? null : region.getAlliance().getId();
        // Boxed, or null would be unboxed and no region could be saved
        Integer ownerId = region.getOwner() == null ? region.getUnreadableOwner() : Integer.valueOf(region.getOwner().getId());
        double lastClaimingPrice = region instanceof ClaimableRegion claimable ? claimable.getLastClaimingPrice() : 0;
        saveRegionState(region.getWorldId(), region.getId(), ownerId, allianceId, lastClaimingPrice);
    }

    private void saveRegionState(UUID world, int id, Integer owner, Integer alliance, double lastClaimingPrice) {
        saveIfChanged(OWNERSHIP, List.of(world, id), ownership(owner, alliance, lastClaimingPrice), () -> stateDao.upsertRegionState(world, id, owner, alliance, lastClaimingPrice));
    }

    /** What the database has already does not have to be saved again. */
    private List<FStateDao.RegionState> readRegionStates() {
        List<FStateDao.RegionState> states = stateDao.getRegionStates();
        synchronized (saved) {
            states.forEach(state -> saved.putIfAbsent(new WriteQueue.Key(OWNERSHIP, List.of(state.worldId(), state.regionId())),
                    ownership(state.ownerFactionId(), state.allianceId(), state.lastClaimingPrice())));
        }
        return states;
    }

    /** Equal if nothing has to be saved. */
    private static String ownership(Integer owner, Integer alliance, double lastClaimingPrice) {
        return owner + "/" + alliance + "/" + lastClaimingPrice;
    }

    /** Reads the states of all regions at once, for as long as the action takes. */
    public void preloadRegionStates(Runnable action) {
        awaitSaved(OWNERSHIP);
        java.util.Map<List<Object>, FStateDao.RegionState> states = new java.util.HashMap<>();
        readRegionStates().forEach(state -> states.put(List.of(state.worldId(), state.regionId()), state));
        regionStates = states;
        try {
            action.run();
        } finally {
            regionStates = null;
        }
    }

    public void migrateRegionAllianceIfAbsent(Region region, int allianceId) {
        if (allianceId < 0) {
            return;
        }
        List<Object> key = List.of(region.getWorldId(), region.getId());
        Optional<FStateDao.RegionState> existing;
        if (regionStates != null) {
            existing = Optional.ofNullable(regionStates.get(key));
        } else {
            awaitSaved(OWNERSHIP, key);
            existing = stateDao.getRegionState(region.getWorldId(), region.getId());
        }
        if (existing.isPresent() && existing.get().allianceId() != null) {
            return;
        }
        Integer ownerId = existing.map(FStateDao.RegionState::ownerFactionId).orElse(null);
        double lastClaimingPrice = existing.map(FStateDao.RegionState::lastClaimingPrice).orElse(
                region instanceof ClaimableRegion claimable ? claimable.getLastClaimingPrice() : 0d
        );
        saveRegionState(region.getWorldId(), region.getId(), ownerId, allianceId, lastClaimingPrice);
    }

    public void loadWarHistoryInto(WarHistory history) {
        awaitSaved(WAR_HISTORY);
        for (FStateDao.WarHistoryState row : stateDao.getWarHistory()) {
            YamlConfiguration cfg = fromString(row.state());
            history.addLoadedEntry(row.endDate(), cfg);
        }
    }

    public void saveWarHistoryEntry(WarHistory.Entry entry, String state) {
        long end = entry.getEndDate();
        saveIfChanged(WAR_HISTORY, end, fingerprint(state), () -> stateDao.upsertWarHistory(end, state));
    }

    public List<TownContract> loadTownContracts() {
        awaitReady();
        return jdbi.withHandle(handle -> handle.createQuery("SELECT * FROM f_town_contracts")
                .map((rs, ctx) -> {
                    Resource resource = Resource.getById(rs.getString("resource"));
                    return resource == null ? null : new TownContract(rs.getObject("id", UUID.class), rs.getInt("faction_id"), rs.getInt("alliance_id"),
                            rs.getObject("author", UUID.class), resource, rs.getInt("amount"), rs.getInt("delivered"), rs.getLong("reward"), rs.getLong("paid"), rs.getLong("expires"), rs.getObject("project", UUID.class));
                })
                .list()).stream().filter(java.util.Objects::nonNull).toList();
    }

    public CompletableFuture<Void> insertTownContract(TownContract contract) {
        return CompletableFuture.runAsync(() -> jdbi.useHandle(handle -> handle.createUpdate("""
                INSERT INTO f_town_contracts (id, faction_id, alliance_id, author, resource, amount, reward, expires, project)
                VALUES (:id, :faction, :alliance, :author, :resource, :amount, :reward, :expires, :project)
                """)
                .bind("id", contract.id()).bind("faction", contract.faction()).bind("alliance", contract.alliance()).bind("author", contract.author())
                .bind("resource", contract.resource().getId()).bind("amount", contract.amount()).bind("reward", contract.reward()).bind("expires", contract.expires()).bind("project", contract.project())
                .execute()), asyncExecutor);
    }

    /** Adds to what has been delivered and paid. Changes may arrive in any order. */
    public void changeTownContract(UUID id, int units, long pay) {
        logged(CompletableFuture.runAsync(() -> jdbi.useHandle(handle -> handle.createUpdate(
                "UPDATE f_town_contracts SET delivered = delivered + :units, paid = paid + :pay WHERE id = :id")
                .bind("units", units).bind("pay", pay).bind("id", id).execute()), asyncExecutor), id);
    }

    public void deleteTownContract(UUID id) {
        logged(CompletableFuture.runAsync(() -> jdbi.useHandle(handle -> handle.createUpdate("DELETE FROM f_town_contracts WHERE id = :id")
                .bind("id", id).execute()), asyncExecutor), id);
    }

    public List<String> loadTownProjects() {
        awaitReady();
        return jdbi.withHandle(handle -> handle.createQuery("SELECT state FROM f_town_projects").mapTo(String.class).list());
    }

    /** Saves run one after the other, so that an older state never replaces a newer one. */
    public void saveTownProject(UUID id, String state) {
        changeProject(id, () -> jdbi.useHandle(handle -> handle.createUpdate("""
                INSERT INTO f_town_projects (id, state) VALUES (:id, :state)
                ON CONFLICT (id) DO UPDATE SET state = EXCLUDED.state
                """).bind("id", id).bind("state", state).execute()));
    }

    public void deleteTownProject(UUID id) {
        changeProject(id, () -> jdbi.useHandle(handle -> handle.createUpdate("DELETE FROM f_town_projects WHERE id = :id").bind("id", id).execute()));
    }

    private synchronized void changeProject(UUID id, Runnable change) {
        projectChanges = projectChanges.thenRunAsync(change, asyncExecutor).exceptionally(error -> {
            FLogger.ERROR.log("Could not save the town project " + id + ": " + error.getMessage());
            return null;
        });
    }

    private static void logged(CompletableFuture<Void> change, UUID contract) {
        change.exceptionally(error -> {
            FLogger.ERROR.log("Could not save the town contract " + contract + ": " + error.getMessage());
            return null;
        });
    }


    public static YamlConfiguration fromString(String state) {
        YamlConfiguration cfg = new YamlConfiguration();
        if (state == null || state.isBlank()) {
            return cfg;
        }
        try {
            cfg.loadFromString(state);
        } catch (InvalidConfigurationException e) {
            FLogger.ERROR.log("Failed to parse DB state: " + e.getMessage());
        }
        return cfg;
    }

    /** The trackers of the war are saved with their regions. */
    public void saveAllRegionStates() {
        for (RegionCache cache : plugin.getRegionManager()) {
            for (Region region : cache) {
                saveRegionState(region);
            }
        }
    }

    /* Files */

    /** Replaces the content of a file in the background, if it changed since the last time. The values must not change any more. */
    public void saveFile(File file, ConfigurationSection config) {
        SavedValues state = SavedValues.of(config);
        saveIfChanged(FILES, file, state, () -> replace(file.toPath(), state.toText(), plugin.getDataFolder().toPath().resolve(DataBackups.UNFINISHED)));
    }

    /** Waits until everything saved before is in the files. */
    public void awaitFiles() {
        awaitSaved(FILES);
    }

    public boolean deleteFile(File file) {
        awaitSaved(FILES, file);
        saved.remove(new WriteQueue.Key(FILES, file));
        return file.delete();
    }

    /** Nobody ever sees half of a file, not even after a crash. */
    private static void replace(Path file, String content, Path unfinished) {
        // Not beside the file, where it would be loaded as a region or vanish in the middle of a backup.
        Path temporary = unfinished.resolve(UUID.nameUUIDFromBytes(file.toString().getBytes(StandardCharsets.UTF_8)) + ".tmp");
        try {
            Files.createDirectories(unfinished);
            Files.createDirectories(file.getParent());
            try (FileOutputStream stream = new FileOutputStream(temporary.toFile())) {
                stream.write(content.getBytes(StandardCharsets.UTF_8));
                stream.getFD().sync(); // Otherwise a power cut can leave an empty file, even though it was renamed
            }
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

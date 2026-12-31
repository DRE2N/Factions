package de.erethon.factions.blocklog;

import com.zaxxer.hikari.HikariDataSource;
import de.erethon.bedrock.database.BedrockDBConnection;
import de.erethon.bedrock.database.EDatabaseManager;
import de.erethon.factions.Factions;
import de.erethon.factions.blocklog.dao.BlockLogDAO;
import de.erethon.factions.blocklog.dao.RegionBaselineDAO;
import de.erethon.factions.blocklog.dao.RenaturationProgressDAO;
import de.erethon.factions.blocklog.model.BlockChange;
import de.erethon.factions.blocklog.model.ChangeType;
import de.erethon.factions.blocklog.model.LoggedChange;
import de.erethon.factions.util.FLogger;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.Jdbi;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Main manager for the block logging system.
 * Handles async logging, queuing, and batch operations.
 *
 * @author Malfrador
 */
public class BlockLogManager extends EDatabaseManager {

    private static final int BATCH_SIZE = 10000;
    private static final int BATCH_INTERVAL_MS = 5000;
    private static final int MAX_QUEUE_SIZE = 100000;
    private static final int THREADS = 2;
    private static final int SHUTDOWN_LIMIT_MS = 30000;
    private static final DateTimeFormatter PARTITION_NAME_FORMAT = DateTimeFormatter.ofPattern("yyyy_MM");

    private final Factions plugin;
    private final ConcurrentLinkedQueue<LoggedChange> blockQueue;
    private final AtomicLong queueSize;
    private final AtomicBoolean shuttingDown;
    private final AtomicInteger externalEditLoggingSuppressionDepth;
    private final AtomicBoolean overflowing = new AtomicBoolean(false);
    private final BlockLogOverflow overflow;
    /** Whether there may be changes on disk. At the start those from before. */
    private volatile boolean stored = true;
    /** region id → current baseline version, so that logging a block needs no query */
    private final Map<Integer, Integer> baselineVersions = new ConcurrentHashMap<>();
    private final Set<YearMonth> ensuredPartitions;

    private BlockLogDAO blockLogDAO;
    private RegionBaselineDAO regionBaselineDAO;
    private RenaturationProgressDAO renaturationProgressDAO;
    private BlockPalette palette;

    private volatile boolean ready = false;

    private Thread batchProcessorThread;

    public BlockLogManager(Factions plugin, BedrockDBConnection connection) {
        super(connection, Executors.newFixedThreadPool(THREADS, Thread.ofPlatform().name("Factions-BlockLog-", 1).factory()));
        this.plugin = plugin;
        this.blockQueue = new ConcurrentLinkedQueue<>();
        this.queueSize = new AtomicLong(0);
        this.shuttingDown = new AtomicBoolean(false);
        this.externalEditLoggingSuppressionDepth = new AtomicInteger(0);
        this.overflow = new BlockLogOverflow(plugin.getDataFolder().toPath().resolve("blocklog-overflow"));
        this.ensuredPartitions = ConcurrentHashMap.newKeySet();
    }

    @Override
    protected CompletableFuture<Void> initializeSchema() {
        return CompletableFuture.runAsync(() -> {
            jdbi.useHandle(handle -> {
                FLogger.REGION.log("Initializing block log database schema...");

                // Initialize palette first (block_log references it)
                palette = new BlockPalette(jdbi);
                palette.initialize();

                // Create block_log table with partitioning
                handle.execute("""
                    CREATE TABLE IF NOT EXISTS block_log (
                        id BIGSERIAL,
                        region_id INTEGER NOT NULL,
                        x INTEGER NOT NULL,
                        y SMALLINT NOT NULL,
                        z INTEGER NOT NULL,
                        world_name VARCHAR(64) NOT NULL,
                        
                        old_block_id INTEGER NOT NULL DEFAULT 0,
                        new_block_id INTEGER NOT NULL DEFAULT 0,
                        
                        change_type VARCHAR(32) NOT NULL,
                        cause_uuid UUID,
                        cause_name VARCHAR(64),
                        reverted BOOLEAN NOT NULL DEFAULT FALSE,
                        reverted_at TIMESTAMP,
                        reverted_by_uuid UUID,
                        reverted_by_name VARCHAR(64),
                        
                        timestamp TIMESTAMP NOT NULL DEFAULT NOW(),
                        baseline_version INTEGER DEFAULT 1,
                        
                        PRIMARY KEY (id, timestamp)
                    ) PARTITION BY RANGE (timestamp)
                    """);

                // Migration: add rollback tracking columns for older deployments.
                handle.execute("ALTER TABLE block_log ADD COLUMN IF NOT EXISTS reverted BOOLEAN NOT NULL DEFAULT FALSE");
                handle.execute("ALTER TABLE block_log ADD COLUMN IF NOT EXISTS reverted_at TIMESTAMP");
                handle.execute("ALTER TABLE block_log ADD COLUMN IF NOT EXISTS reverted_by_uuid UUID");
                handle.execute("ALTER TABLE block_log ADD COLUMN IF NOT EXISTS reverted_by_name VARCHAR(64)");

                try {
                    boolean hasOldColumns = handle.createQuery("""
                        SELECT EXISTS (
                            SELECT 1 FROM information_schema.columns
                            WHERE table_name = 'block_log' AND column_name = 'old_block_data'
                        )
                        """).mapTo(Boolean.class).one();
                    if (hasOldColumns) {
                        FLogger.REGION.log("Migrating block_log table from BYTEA to palette IDs...");
                        handle.execute("ALTER TABLE block_log DROP COLUMN IF EXISTS old_block_data");
                        handle.execute("ALTER TABLE block_log DROP COLUMN IF EXISTS new_block_data");
                        handle.execute("ALTER TABLE block_log ADD COLUMN IF NOT EXISTS old_block_id INTEGER NOT NULL DEFAULT 0");
                        handle.execute("ALTER TABLE block_log ADD COLUMN IF NOT EXISTS new_block_id INTEGER NOT NULL DEFAULT 0");
                        FLogger.REGION.log("block_log migration complete");
                    }
                } catch (Exception e) {
                    FLogger.REGION.log("block_log migration check skipped: " + e.getMessage());
                }

                // Keep the next partition ready so month rollover does not break long-running servers.
                ensureMonthlyPartition(handle, YearMonth.now());
                ensureMonthlyPartition(handle, YearMonth.now().plusMonths(1));

                // Region baseline table
                handle.execute("""
                    CREATE TABLE IF NOT EXISTS region_baseline (
                        region_id INTEGER PRIMARY KEY,
                        current_version INTEGER NOT NULL DEFAULT 1,
                        current_schematic_path VARCHAR(512),
                        created_at TIMESTAMP NOT NULL DEFAULT NOW(),
                        updated_at TIMESTAMP NOT NULL DEFAULT NOW()
                    )
                    """);

                // Region baseline history table
                handle.execute("""
                    CREATE TABLE IF NOT EXISTS region_baseline_history (
                        region_id INTEGER NOT NULL,
                        version INTEGER NOT NULL,
                        schematic_path VARCHAR(512) NOT NULL,
                        created_at TIMESTAMP NOT NULL DEFAULT NOW(),
                        notes TEXT,
                        PRIMARY KEY (region_id, version)
                    )
                    """);

                // Renaturation progress table
                handle.execute("""
                    CREATE TABLE IF NOT EXISTS renaturation_progress (
                        region_id INTEGER PRIMARY KEY,
                        started_at TIMESTAMP NOT NULL DEFAULT NOW(),
                        current_y_level SMALLINT NOT NULL,
                        max_y_processed SMALLINT NOT NULL,
                        min_y_target SMALLINT NOT NULL,
                        phase VARCHAR(32) NOT NULL,
                        decay_rules_json JSONB,
                        last_processed TIMESTAMP NOT NULL DEFAULT NOW(),
                        estimated_completion TIMESTAMP
                    )
                    """);

                // Migration: rename old column if it exists
                try {
                    handle.execute("ALTER TABLE renaturation_progress RENAME COLUMN decay_rules TO decay_rules_json");
                } catch (Exception ignored) {
                    // Column already renamed or doesn't exist
                }

                handle.execute("""
                    CREATE INDEX IF NOT EXISTS idx_renaturation_active 
                        ON renaturation_progress (phase, last_processed)
                        WHERE phase != 'COMPLETE'
                    """);

                FLogger.REGION.log("Block log database schema initialized successfully");
            });
        }, asyncExecutor);
    }

    @Override
    protected void registerCustomMappers() {
        // Row mapper is registered via @RegisterRowMapper on BlockLogDAO
    }

    @Override
    protected void configureJdbiPlugins(Jdbi jdbiInstance) {
        super.configureJdbiPlugins(jdbiInstance);
    }

    /**
     * Initializes the manager and starts the batch processor.
     */
    public void initialize() {
        getInitializationFuture().whenComplete((result, throwable) -> {
            if (throwable != null) {
                FLogger.ERROR.log("BlockLogManager schema initialization failed: " + throwable.getMessage());
                throwable.printStackTrace();
                return;
            }
            this.blockLogDAO = getDao(BlockLogDAO.class);
            this.regionBaselineDAO = getDao(RegionBaselineDAO.class);
            this.renaturationProgressDAO = getDao(RenaturationProgressDAO.class);

            regionBaselineDAO.getCurrentVersions().forEach(version -> baselineVersions.put(version.regionId(), version.version()));

            startBatchProcessor();
            ready = true;
            FLogger.REGION.log("BlockLogManager initialized and batch processor started");
        });
    }

    /**
     * Returns true if the manager has finished async initialization and is ready to accept events.
     */
    public boolean isReady() {
        return ready;
    }

    /** The current baseline version of a region, 0 if it has none. From memory, for any thread. */
    public int getBaselineVersion(int regionId) {
        return baselineVersions.getOrDefault(regionId, 0);
    }

    /** Has to follow every change of the version in the database. */
    void setBaselineVersion(int regionId, int version) {
        baselineVersions.put(regionId, version);
    }

    /**
     * Queues a block change for logging.
     *
     * @param change The block change to log
     */
    public void logBlockChange(BlockChange change) {
        log(new LoggedChange(change));
    }

    private void log(LoggedChange change) {
        if (shuttingDown.get()) {
            FLogger.ERROR.log("Cannot log block change - system is shutting down");
            return;
        }

        blockQueue.offer(change);
        if (queueSize.incrementAndGet() > MAX_QUEUE_SIZE && overflowing.compareAndSet(false, true)) {
            asyncExecutor.execute(this::storeOverflow);
        }
    }

    /**
     * Suppresses external edit logging (e.g. WorldEdit hooks) for the current operation scope.
     * Use with try-with-resources and keep the scope as narrow as possible.
     */
    public AutoCloseable suppressExternalEditLogging() {
        externalEditLoggingSuppressionDepth.incrementAndGet();
        return () -> externalEditLoggingSuppressionDepth.updateAndGet(v -> Math.max(0, v - 1));
    }

    public boolean isExternalEditLoggingSuppressed() {
        return externalEditLoggingSuppressionDepth.get() > 0;
    }

    /**
     * Logs a block placement.
     */
    public void logPlace(int regionId, int x, int y, int z, String worldName,
                         byte[] oldBlockData, byte[] newBlockData,
                         UUID causeUuid, String causeName) {
        log(new LoggedChange(new BlockChange(regionId, x, y, z, worldName, BlockPalette.AIR_ID, BlockPalette.AIR_ID,
                ChangeType.PLAYER_PLACE, causeUuid, causeName, Timestamp.from(Instant.now()), getBaselineVersion(regionId)),
                oldBlockData, newBlockData));
    }

    /**
     * Logs a block break.
     */
    public void logBreak(int regionId, int x, int y, int z, String worldName,
                        byte[] oldBlockData, byte[] newBlockData,
                        UUID causeUuid, String causeName) {
        log(new LoggedChange(new BlockChange(regionId, x, y, z, worldName, BlockPalette.AIR_ID, BlockPalette.AIR_ID,
                ChangeType.PLAYER_BREAK, causeUuid, causeName, Timestamp.from(Instant.now()), getBaselineVersion(regionId)),
                oldBlockData, newBlockData));
    }

    /**
     * Logs a block that was blown up.
     */
    public void logExplosion(int regionId, int x, int y, int z, String worldName, byte[] oldBlockData, String causeName) {
        log(new LoggedChange(new BlockChange(regionId, x, y, z, worldName, BlockPalette.AIR_ID, BlockPalette.AIR_ID,
                ChangeType.EXPLOSION, null, causeName, Timestamp.from(Instant.now()), getBaselineVersion(regionId)),
                oldBlockData, null));
    }

    /**
     * Starts the batch processor thread.
     */
    private void startBatchProcessor() {
        batchProcessorThread = new Thread(() -> {
            FLogger.REGION.log("Batch processor thread started");
            long lastBatch = System.currentTimeMillis();

            while (!shuttingDown.get()) {
                try {
                    long now = System.currentTimeMillis();
                    boolean due = now - lastBatch >= BATCH_INTERVAL_MS;
                    long queueCount = queueSize.get();

                    // Process batch if we hit size threshold or time threshold
                    if (due && queueCount > 0 || queueCount >= BATCH_SIZE) {
                        boolean written = processBatch();
                        lastBatch = now;
                        if (!written) {
                            Thread.sleep(BATCH_INTERVAL_MS);
                        }
                    } else if (due && stored) {
                        lastBatch = now;
                        stored = false;
                        boolean more = true;
                        try {
                            more = writeOverflow();
                        } finally {
                            stored |= more;
                        }
                    }

                    // Sleep for a bit to avoid spinning
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    // On shutdown, the rest is written there.
                    break;
                } catch (Exception e) {
                    FLogger.ERROR.log("Error in batch processor: " + e.getMessage());
                    e.printStackTrace();
                }
            }

            FLogger.REGION.log("Batch processor thread stopped");
        }, "BlockLog-BatchProcessor");
        batchProcessorThread.start();
    }

    /**
     * Processes a batch of block changes from the queue.
     *
     * @return false if the database did not take it. The changes are back in the queue then
     */
    private boolean processBatch() {
        List<LoggedChange> batch = take(BATCH_SIZE);
        if (batch.isEmpty()) {
            return true;
        }
        try {
            insert(batch);
            FLogger.REGION.detail("Processed batch of " + batch.size() + " block changes");
            return true;
        } catch (Exception e) {
            FLogger.ERROR.log("Failed to insert batch of " + batch.size() + " block changes: " + e.getMessage());
            e.printStackTrace();
            // Re-queue the failed changes
            blockQueue.addAll(batch);
            queueSize.addAndGet(batch.size());
            return false;
        }
    }

    private List<LoggedChange> take(long limit) {
        List<LoggedChange> changes = new ArrayList<>();
        LoggedChange change;
        while (changes.size() < limit && (change = blockQueue.poll()) != null) {
            changes.add(change);
            queueSize.decrementAndGet();
        }
        return changes;
    }

    /** All or nothing. */
    private void insert(List<LoggedChange> changes) {
        List<BlockChange> resolved = new ArrayList<>(changes.size());
        for (LoggedChange change : changes) {
            resolved.add(change.resolve(palette::getOrCreate));
        }
        jdbi.useHandle(handle -> ensurePartitionsForBatch(handle, resolved));
        jdbi.useTransaction(handle -> {
            BlockLogDAO dao = handle.attach(BlockLogDAO.class);
            for (int from = 0; from < resolved.size(); from += BATCH_SIZE) {
                dao.batchInsert(resolved.subList(from, Math.min(from + BATCH_SIZE, resolved.size())));
            }
        });
    }

    /**
     * Moves half of the queue to the disk, if the database is slower than the changes come in.
     */
    private void storeOverflow() {
        try {
            while (queueSize.get() > MAX_QUEUE_SIZE) {
                store(take(MAX_QUEUE_SIZE / 2));
            }
        } catch (IOException e) {
            FLogger.ERROR.log("Failed to store block changes on disk, keeping them in memory: " + e.getMessage());
        } finally {
            overflowing.set(false);
        }
    }

    private void store(List<LoggedChange> changes) throws IOException {
        try {
            overflow.store(changes);
            stored = true;
            FLogger.REGION.log("Stored " + changes.size() + " block changes on disk until the database can take them");
        } catch (IOException e) {
            blockQueue.addAll(changes);
            queueSize.addAndGet(changes.size());
            throw e;
        }
    }

    /**
     * Writes the oldest changes that were stored on disk to the database.
     *
     * @return true if there may be more
     */
    private boolean writeOverflow() throws IOException {
        Path file = overflow.oldest();
        if (file == null) {
            return false;
        }
        List<LoggedChange> changes;
        try {
            changes = overflow.read(file);
        } catch (IOException e) {
            FLogger.ERROR.log("Could not read the block changes in " + file + ": " + e.getMessage());
            overflow.setAside(file);
            return true;
        }
        insert(changes);
        overflow.remove(file);
        FLogger.REGION.log("Wrote " + changes.size() + " block changes from the disk to the database");
        return true;
    }

    /**
     * Shuts down the block log manager gracefully. What the database does not take in time is stored on disk for the next start.
     */
    public void shutdown() {
        FLogger.REGION.log("Shutting down BlockLogManager...");
        shuttingDown.set(true);
        long deadline = System.currentTimeMillis() + SHUTDOWN_LIMIT_MS;
        ExecutorService executor = (ExecutorService) asyncExecutor;
        executor.shutdown();
        try {
            // Not interrupted, as that could break a batch that is just being written.
            if (batchProcessorThread != null) {
                batchProcessorThread.join(SHUTDOWN_LIMIT_MS);
            }
            executor.awaitTermination(Math.max(1, deadline - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        if (!blockQueue.isEmpty()) {
            FLogger.REGION.log("Processing remaining " + queueSize.get() + " block changes before shutdown");
        }
        boolean written = true;
        while (written && !blockQueue.isEmpty() && System.currentTimeMillis() < deadline) {
            written = processBatch();
        }
        if (!blockQueue.isEmpty()) {
            try {
                store(take(Long.MAX_VALUE));
            } catch (IOException e) {
                FLogger.ERROR.log("Lost " + queueSize.get() + " block changes on shutdown: " + e.getMessage());
            }
        }

        // The inherited close() logs through the plugin instance that all plugins share. It is gone once one of them is disabled.
        if (dataSource instanceof HikariDataSource pool) {
            pool.close();
        }
        FLogger.REGION.log("BlockLogManager shut down");
    }

    private void ensurePartitionsForBatch(Handle handle, List<BlockChange> batch) {
        Set<YearMonth> months = new HashSet<>();
        for (BlockChange change : batch) {
            months.add(YearMonth.from(change.timestamp().toLocalDateTime()));
        }
        for (YearMonth month : months) {
            ensureMonthlyPartition(handle, month);
        }
    }

    private void ensureMonthlyPartition(Handle handle, YearMonth month) {
        if (ensuredPartitions.contains(month)) {
            return;
        }

        synchronized (ensuredPartitions) {
            if (ensuredPartitions.contains(month)) {
                return;
            }

            String partitionName = getMonthPartitionName(month);
            YearMonth nextMonth = month.plusMonths(1);
            handle.execute(String.format("""
                CREATE TABLE IF NOT EXISTS %s PARTITION OF block_log
                    FOR VALUES FROM ('%s 00:00:00') TO ('%s 00:00:00')
                """, partitionName, month.atDay(1), nextMonth.atDay(1)));

            createPartitionIndexes(handle, partitionName);
            ensuredPartitions.add(month);
        }
    }

    private void createPartitionIndexes(Handle handle, String partitionName) {
        handle.execute(String.format("""
            CREATE INDEX IF NOT EXISTS idx_%s_region_time
                ON %s (region_id, timestamp DESC)
            """, partitionName, partitionName));

        handle.execute(String.format("""
            CREATE INDEX IF NOT EXISTS idx_%s_region_active_time
                ON %s (region_id, timestamp DESC)
                WHERE reverted = FALSE
            """, partitionName, partitionName));

        handle.execute(String.format("""
            CREATE INDEX IF NOT EXISTS idx_%s_region_y
                ON %s (region_id, y DESC, timestamp DESC)
            """, partitionName, partitionName));

        handle.execute(String.format("""
            CREATE INDEX IF NOT EXISTS idx_%s_cause
                ON %s (cause_uuid, timestamp DESC)
            """, partitionName, partitionName));

        handle.execute(String.format("""
            CREATE INDEX IF NOT EXISTS idx_%s_position
                ON %s (world_name, x, y, z, timestamp DESC)
            """, partitionName, partitionName));

        handle.execute(String.format("""
            CREATE INDEX IF NOT EXISTS idx_%s_chunk_renat
                ON %s (region_id, world_name, x, z, change_type, y DESC)
                WHERE change_type = 'PLAYER_PLACE'
            """, partitionName, partitionName));
    }

    /**
     * Deletes the months that are older than the given number of days as a whole. Not on the main thread.
     *
     * @param days 0 to keep everything
     */
    public void dropOldMonths(int days) {
        if (days <= 0 || !ready || shuttingDown.get()) {
            return;
        }
        try {
            jdbi.useHandle(handle -> {
                List<String> partitions = handle.createQuery("SELECT c.relname FROM pg_inherits i JOIN pg_class c ON c.oid = i.inhrelid WHERE i.inhparent = 'block_log'::regclass")
                        .mapTo(String.class).list();
                for (Map.Entry<YearMonth, String> month : BlockLogMonths.expired(partitions, LocalDate.now(), days).entrySet()) {
                    synchronized (ensuredPartitions) {
                        ensuredPartitions.remove(month.getKey());
                        handle.useTransaction(transaction -> {
                            // The next try is tomorrow. Until then nobody should have to wait behind this.
                            transaction.execute("SET LOCAL lock_timeout = '5s'");
                            transaction.execute("DROP TABLE " + month.getValue());
                        });
                    }
                    FLogger.INFO.log("Deleted the block log of " + month.getKey() + ", as it is older than " + days + " days");
                }
            });
        } catch (RuntimeException e) {
            FLogger.ERROR.log("Could not delete old months of the block log: " + e.getMessage());
        }
    }

    private String getMonthPartitionName(YearMonth month) {
        return "block_log_" + month.format(PARTITION_NAME_FORMAT);
    }

    // Getters for DAOs
    public BlockLogDAO getBlockLogDAO() {
        return blockLogDAO;
    }

    public RegionBaselineDAO getRegionBaselineDAO() {
        return regionBaselineDAO;
    }

    public RenaturationProgressDAO getRenaturationProgressDAO() {
        return renaturationProgressDAO;
    }

    public BlockPalette getPalette() {
        return palette;
    }
}


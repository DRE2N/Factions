package de.erethon.factions.util;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.DayOfWeek;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Compressed snapshots of plugin files. PostgreSQL requires its own database backup. */
public final class DataBackups {

    /** Files that are being written. */
    public static final String UNFINISHED = "unfinished";
    /** The files in the last two folders come and go while a backup runs. */
    private static final Set<String> EXCLUDED = Set.of("backups", "config.yml", "logger.yml", "debug.txt", UNFINISHED, "blocklog-overflow");

    private DataBackups() {
    }

    public record Retention(int hourly, int daily, int weekly, int monthly) {
        public Retention {
            if (hourly < 0 || daily < 0 || weekly < 0 || monthly < 0) {
                throw new IllegalArgumentException("Backup retention values must be nonnegative");
            }
        }

        public boolean enabled() {
            return hourly > 0 || daily > 0 || weekly > 0 || monthly > 0;
        }
    }

    public static synchronized void create(Path dataDirectory, Retention retention) throws IOException {
        if (!retention.enabled()) {
            return;
        }
        Path source = dataDirectory.toRealPath();
        Path backups = source.resolve("backups");
        if (Files.isSymbolicLink(backups)) {
            throw new IOException("The backups directory must not be a symbolic link");
        }
        Files.createDirectories(backups);
        Path incoming = Files.createTempFile(backups, ".backup-", ".tmp");
        Path archive = backups.resolve("backup-" + System.currentTimeMillis() + "-" + UUID.randomUUID() + ".zip");
        try {
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(incoming))) {
                Files.walkFileTree(source, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                        if (!directory.equals(source) && excluded(directory)) {
                            return FileVisitResult.SKIP_SUBTREE;
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                        if (!excluded(file) && attributes.isRegularFile()) {
                            ZipEntry entry = new ZipEntry(source.relativize(file).toString().replace('\\', '/'));
                            entry.setLastModifiedTime(attributes.lastModifiedTime());
                            zip.putNextEntry(entry);
                            Files.copy(file, zip);
                            zip.closeEntry();
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    private boolean excluded(Path path) {
                        return EXCLUDED.contains(source.relativize(path).getName(0).toString());
                    }
                });
            }
            Files.move(incoming, archive, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(incoming);
        }
        try (var files = Files.list(backups)) {
            var archives = files.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .filter(path -> path.getFileName().toString().matches("backup-[0-9]+-[0-9a-f-]{36}\\.zip"))
                    .sorted(Comparator.comparingLong(DataBackups::timestamp).reversed()
                            .thenComparing(Path::toString))
                    .toList();
            Set<Path> kept = retained(archives, retention, ZonedDateTime.now());
            for (Path old : archives) {
                if (!kept.contains(old)) {
                    Files.delete(old);
                }
            }
        }
    }

    static Set<Path> retained(List<Path> archives, Retention retention, ZonedDateTime now) {
        List<Path> newestFirst = archives.stream()
                .sorted(Comparator.comparingLong(DataBackups::timestamp).reversed()
                        .thenComparing(Path::toString))
                .toList();
        Set<Path> kept = new HashSet<>();
        // Always retain the completed snapshot even when all configured time windows have elapsed.
        if (!newestFirst.isEmpty()) {
            kept.add(newestFirst.getFirst());
        }
        keepTier(newestFirst, kept, retention.hourly(), now, time -> time.truncatedTo(ChronoUnit.HOURS), ChronoUnit.HOURS);
        keepTier(newestFirst, kept, retention.daily(), now, time -> time.toLocalDate().atStartOfDay(time.getZone()), ChronoUnit.DAYS);
        keepTier(newestFirst, kept, retention.weekly(), now, time -> time.toLocalDate()
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(time.getZone()), ChronoUnit.WEEKS);
        keepTier(newestFirst, kept, retention.monthly(), now, time -> time.toLocalDate()
                .withDayOfMonth(1).atStartOfDay(time.getZone()), ChronoUnit.MONTHS);
        return kept;
    }

    private static void keepTier(List<Path> archives, Set<Path> kept, int periods, ZonedDateTime now,
                                 UnaryOperator<ZonedDateTime> bucket, ChronoUnit unit) {
        if (periods == 0) {
            return;
        }
        ZonedDateTime current = bucket.apply(now);
        ZonedDateTime oldest = current.minus(periods - 1L, unit);
        Set<ZonedDateTime> seen = new HashSet<>();
        for (Path archive : archives) {
            ZonedDateTime period = bucket.apply(java.time.Instant.ofEpochMilli(timestamp(archive)).atZone(now.getZone()));
            if (!period.isBefore(oldest) && !period.isAfter(current) && seen.add(period)) {
                kept.add(archive);
            }
        }
    }

    private static long timestamp(Path archive) {
        return Long.parseLong(archive.getFileName().toString().split("-")[1]);
    }
}

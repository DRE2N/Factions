package de.erethon.factions.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

class DataBackupsTest {

    @TempDir
    Path directory;

    @Test
    void createsAnIndependentArchiveWithoutCopyingBackupsOrLogs() throws Exception {
        Files.createDirectories(directory.resolve("regions"));
        Files.writeString(directory.resolve("regions/0.yml"), "name: Test");
        Files.createDirectories(directory.resolve("backups/old"));
        Files.writeString(directory.resolve("backups/old/ignored.yml"), "old data");
        Files.writeString(directory.resolve("debug.txt"), "debug log");
        Files.writeString(directory.resolve("config.yml"), "config");
        DataBackups.create(directory, new DataBackups.Retention(24, 7, 4, 3));

        Path archive;
        try (var files = Files.list(directory.resolve("backups"))) {
            archive = files.filter(path -> path.toString().endsWith(".zip")).findFirst().orElseThrow();
        }
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            assertEquals("name: Test", new String(zip.getInputStream(zip.getEntry("regions/0.yml")).readAllBytes()));
            assertNull(zip.getEntry("backups/old/ignored.yml"));
            assertNull(zip.getEntry("debug.txt"));
            assertNull(zip.getEntry("config.yml"));
        }
        try (var files = Files.list(directory.resolve("backups"))) {
            assertFalse(files.anyMatch(path -> path.toString().endsWith(".tmp")));
        }
    }

    @Test
    void combinesTimeTiersAndKeepsTheNewestSnapshotOfEachPeriod() {
        ZonedDateTime now = ZonedDateTime.parse("2026-11-23T15:30:00+01:00[Europe/Berlin]");
        Path current = snapshot(now);
        Path olderSameHour = snapshot(now.minusMinutes(10));
        Path previousHour = snapshot(now.minusHours(1));
        Path yesterday = snapshot(now.minusDays(1));
        Path previousWeek = snapshot(now.minusWeeks(2));
        Path previousMonth = snapshot(now.minusMonths(1));
        Path expired = snapshot(now.minusMonths(4));
        var retained = DataBackups.retained(
                List.of(expired, olderSameHour, previousMonth, previousWeek, yesterday, previousHour, current),
                new DataBackups.Retention(2, 2, 3, 2), now);
        assertEquals(Set.of(current, previousHour, yesterday, previousWeek, previousMonth), retained);
    }

    @Test
    void handlesDaylightSavingHoursAndDisabledTiers() {
        ZonedDateTime now = ZonedDateTime.parse("2026-10-25T02:30:00+01:00[Europe/Berlin]");
        Path current = snapshot(now);
        Path previousHour = snapshot(now.minusHours(1));
        Path older = snapshot(now.minusHours(2));
        assertEquals(Set.of(current, previousHour), DataBackups.retained(
                List.of(older, previousHour, current), new DataBackups.Retention(2, 0, 0, 0), now));
        assertEquals(Set.of(current), DataBackups.retained(
                List.of(older, current), new DataBackups.Retention(0, 0, 0, 0), now));
    }

    @Test
    void zeroRetentionDoesNotCreateBackupFiles() throws Exception {
        DataBackups.create(directory, new DataBackups.Retention(0, 0, 0, 0));
        assertFalse(Files.exists(directory.resolve("backups")));
    }

    private Path snapshot(ZonedDateTime time) {
        return directory.resolve("backup-" + time.toInstant().toEpochMilli() + "-" + UUID.randomUUID() + ".zip");
    }
}

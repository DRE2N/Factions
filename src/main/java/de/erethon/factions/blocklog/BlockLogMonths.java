package de.erethon.factions.blocklog;

import org.jetbrains.annotations.NotNull;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The block log has one partition per month. */
final class BlockLogMonths {

    private static final Pattern NAME = Pattern.compile("block_log_(\\d{4})_(0[1-9]|1[0-2])");

    private BlockLogMonths() {
    }

    /**
     * Finds the partitions in which even the last day is older than the limit.
     *
     * @param partitions names of partitions. Others than those of months are left alone
     * @param days       how many days are kept, 0 for all
     */
    static @NotNull SortedMap<YearMonth, String> expired(@NotNull Collection<String> partitions, @NotNull LocalDate today, int days) {
        SortedMap<YearMonth, String> expired = new TreeMap<>();
        if (days <= 0) {
            return expired;
        }
        LocalDate oldest = today.minusDays(days);
        for (String partition : partitions) {
            Matcher name = NAME.matcher(partition);
            if (!name.matches()) {
                continue;
            }
            YearMonth month = YearMonth.of(Integer.parseInt(name.group(1)), Integer.parseInt(name.group(2)));
            if (month.atEndOfMonth().isBefore(oldest)) {
                expired.put(month, partition);
            }
        }
        return expired;
    }
}

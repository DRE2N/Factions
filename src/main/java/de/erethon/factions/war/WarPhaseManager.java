package de.erethon.factions.war;

import de.erethon.aergia.util.TickUtil;
import de.erethon.bedrock.config.EConfig;
import de.erethon.factions.Factions;
import de.erethon.factions.event.WarPhaseChangeEvent;
import de.erethon.factions.util.FLogger;
import de.erethon.factions.util.FUtil;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * @author Fyreum
 */
public class WarPhaseManager extends EConfig {

    public static final int CONFIG_VERSION = 1;

    private static final long DAY_DURATION = TimeUnit.DAYS.toMillis(1);

    final Factions plugin = Factions.get();

    /** The Monday a season started. All weeks count from here, so time without the server does not matter. */
    private LocalDate seasonStart;
    /** Week to start in if no season has been saved yet. */
    private int firstWeek = 1;
    /** What ran when the server stopped. */
    private WarPhase lastPhase = WarPhase.UNDEFINED;
    private long lastPhaseEnd;
    private WarPhaseStage currentStage;
    private ZonedDateTime midnight;
    private final Map<Integer, Map<Integer, WarPhaseStage>> schedule = new HashMap<>();
    private BukkitTask runningTask;
    private boolean debugMode = false;

    public WarPhaseManager(@NotNull File file) {
        super(file, CONFIG_VERSION);
        initializeMidnight();
        initialize();
    }

    private void initializeMidnight() {
        midnight = LocalDate.now(FUtil.ZONE_ID).atStartOfDay(FUtil.ZONE_ID);
    }

    private long getCurrentProgress() {
        return System.currentTimeMillis() - midnight.toInstant().toEpochMilli();
    }

    private void rollOverDay() {
        midnight = midnight.plusDays(1);
    }

    /** The week of the schedule on a day, starting at 1. */
    static int weekOf(@NotNull LocalDate seasonStart, @NotNull LocalDate day, int weeks) {
        LocalDate monday = seasonStart.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return (int) Math.floorMod(Math.floorDiv(ChronoUnit.DAYS.between(monday, day), 7L), (long) Math.max(1, weeks)) + 1;
    }

    private int weekOf(@NotNull LocalDate day) {
        return weekOf(seasonStart, day, schedule.size());
    }

    private void startInWeek(int week) {
        LocalDate monday = midnight.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        seasonStart = monday.minusWeeks(Math.floorMod(week - 1, Math.max(1, schedule.size())));
    }

    /** Moves the season so that this week is the given one, and switches the phase if that changes it. */
    public void setCurrentWeek(int week) {
        startInWeek(week);
        cancelRunningTask();
        WarPhaseStage before = currentStage;
        initializeMidnight();
        findCurrentStage();
        WarPhaseStage scheduled = currentStage;
        currentStage = before;
        switchTo(scheduled);
    }

    public void updateCurrentStage() {
        Factions.log("Updating current war phase stage...");
        cancelRunningTask();
        switchTo(advance(ZonedDateTime.now(midnight.getZone())));
    }

    private void switchTo(@NotNull WarPhaseStage nextStage) {
        try {
            transitionToNewPhase(nextStage);
        } catch (RuntimeException e) {
            // The schedule has to go on, or the war stays in one phase until the next restart
            plugin.getLogger().log(Level.SEVERE, "The switch to war phase " + nextStage.getWarPhase().name() + " failed halfway", e);
            currentStage = nextStage;
        }
        scheduleNextPhaseSwitch();
        if (plugin.getWar() != null) {
            plugin.getWar().save();
        }
    }

    /** The stage after the current one. Moves on to the next day if this one is over. */
    @NotNull WarPhaseStage advance(@NotNull ZonedDateTime now) {
        WarPhaseStage nextStage = currentStage == null || now.isAfter(midnight.plusDays(1)) ? null : currentStage.getNextStage();
        if (nextStage == null) {
            rollOverDay();
            nextStage = getFirstStageOfTheDay();
        }
        return nextStage;
    }


    private void scheduleNextPhaseSwitch() {
        if (debugMode) {
            Factions.log("Debug mode active. Skipping phase switch.");
            return;
        }

        WarPhaseStage nextStage = getNextWarPhaseStage();
        long midnightEpochMillis = midnight.toInstant().toEpochMilli();
        long delay = currentStage.getDelay(midnightEpochMillis);

        if (delay <= 0) {
            FLogger.WARN.log("Invalid phase switch delay: " + delay + ". Using 1 minute fallback.");
            delay = TickUtil.MINUTE;
        }

        try {
            FLogger.WAR.detail("Scheduling phase switch to " + nextStage.getWarPhase().name() + " in " + delay + " ticks.");
            runningTask = Bukkit.getScheduler().runTaskLater(plugin, this::updateCurrentStage, delay); // Spawns and removes entities
        } catch (Exception e) {
            FLogger.ERROR.log("Failed to schedule phase switch task: " + e.getMessage());
            Bukkit.getScheduler().runTaskLater(plugin, this::updateCurrentStage, TickUtil.MINUTE);
        }
    }

    private void transitionToNewPhase(WarPhaseStage nextStage) {
        final WarPhase currentPhase = currentStage.getWarPhase();
        final WarPhase nextPhase = nextStage.getWarPhase();

        if (currentPhase != nextPhase) {
            currentPhase.onChangeTo(nextPhase);
            new WarPhaseChangeEvent(currentPhase, nextPhase).callEvent();
            nextPhase.announce();
        }
        currentStage = nextStage;
    }

    private void initializeStage() {
        findCurrentStage();
        closeMissedPhase();
        WarPhase.UNDEFINED.onChangeTo(currentStage.getWarPhase());
        new WarPhaseChangeEvent(WarPhase.UNDEFINED, currentStage.getWarPhase()).callEvent();
    }

    /** Finishes a war night whose end the server missed. */
    private void closeMissedPhase() {
        if (!lastPhase.isInfluencingScoring() && !lastPhase.isOpenCapital()) {
            return;
        }
        if (currentStage.getWarPhase() == lastPhase && System.currentTimeMillis() < lastPhaseEnd) {
            return;
        }
        FLogger.WAR.log("The phase " + lastPhase.name() + " ended while the server was down. Closing it now.");
        lastPhase.onChangeTo(WarPhase.TRUCE);
    }

    private void findCurrentStage() {
        long currentProgress = getCurrentProgress();
        currentStage = getFirstStageOfTheDay();

        // Validate and find the correct stage based on the current progress.
        while (currentStage != null && currentStage.getFullDuration() <= currentProgress) {
            WarPhaseStage nextStage = currentStage.getNextStage();
            FLogger.WAR.detail("Skipping stage " + currentStage.getWarPhase().name() + " with duration " + currentStage.getFullDuration());
            if (nextStage == null) {
                Factions.log("End of day reached. Moving to next day...");
                rollOverDay();
                currentStage = getFirstStageOfTheDay();
                // Recalculate progress for the new day.
                currentProgress = getCurrentProgress();
            } else {
                currentStage = nextStage;
                FLogger.WAR.detail("Moving to next stage " + currentStage.getWarPhase().name() + " with duration " + currentStage.getFullDuration());
            }
        }

        if (currentStage == null) {
            FLogger.ERROR.log("Failed to initialize war phase stage. Using PEACE phase.");
            currentStage = new WarPhaseStage(DAY_DURATION, 0, WarPhase.PEACE);
        }
    }

    /**
     * The war phase the schedule sets for a time, assuming the week cycle continues as it is now.
     * Debug overrides are ignored. Used to plan PvE around war nights.
     */
    public @NotNull WarPhase getScheduledPhaseAt(@NotNull ZonedDateTime time) {
        if (schedule.isEmpty()) {
            return WarPhase.PEACE;
        }
        ZonedDateTime target = time.withZoneSameInstant(FUtil.ZONE_ID);
        WarPhaseStage stage = stageOf(target.toLocalDate());
        long progress = java.time.Duration.between(target.toLocalDate().atStartOfDay(FUtil.ZONE_ID), target).toMillis();
        while (stage != null && stage.getFullDuration() <= progress) {
            stage = stage.getNextStage();
        }
        return stage == null ? WarPhase.PEACE : stage.getWarPhase();
    }

    private WarPhaseStage getFirstStageOfTheDay() {
        return stageOf(midnight.toLocalDate());
    }

    private WarPhaseStage stageOf(@NotNull LocalDate day) {
        return schedule.getOrDefault(weekOf(day), schedule.get(1)).get(day.getDayOfWeek().getValue());
    }

    /* Serialization */

    @Override
    public void initialize() {
        initValue("currentWeek", firstWeek);
        save();
    }

    /** Sets where the schedule stands. For tests. */
    void setPosition(@NotNull ZonedDateTime midnight, @NotNull Map<Integer, WarPhaseStage> days) {
        this.midnight = midnight;
        schedule.clear();
        schedule.put(1, days);
        startInWeek(1);
        currentStage = getFirstStageOfTheDay();
    }

    @Override
    public void load() {
        firstWeek = config.getInt("currentWeek", 1);
        try {
            ConfigurationSection scheduleSection = config.getConfigurationSection("schedule");
            if (scheduleSection == null) {
                FLogger.WARN.log("No war schedule found. Disabling war cycle...");
                setupInactiveSchedule();
                return;
            }
            for (String week : scheduleSection.getKeys(false)) {
                List<Integer> weeks = getSeparatedValues(week);
                ConfigurationSection weekSection = scheduleSection.getConfigurationSection(week);
                assert weekSection != null : "Section for week '" + week + "' not found.";
                for (int w : weeks) {
                    loadWeek(w, weekSection);
                }
            }
        } catch (Exception e) {
            FLogger.ERROR.log("Couldn't load WarPhaseManager: ");
            e.printStackTrace();
            FLogger.WARN.log("Disabling war cycle...");
            setupInactiveSchedule();
        }
        validateSchedule();
        if (seasonStart == null) {
            startInWeek(firstWeek);
        }
    }

    /** Enters the current phase. Everything the phases act on has to exist by now. */
    public void start() {
        initializeStage();
        scheduleNextPhaseSwitch();
    }

    private void validateSchedule() {
        if (schedule.isEmpty()) {
            FLogger.ERROR.log("War schedule is empty. Setting up inactive schedule...");
            setupInactiveSchedule();
            return;
        }

        int maxWeek = schedule.keySet().stream()
                .mapToInt(Integer::intValue)
                .max()
                .orElse(7);

        for (int week = 1; week <= maxWeek; week++) {
            Map<Integer, WarPhaseStage> days = schedule.computeIfAbsent(week, k -> new HashMap<>());

            for (int day = 1; day <= 7; day++) {
                if (!days.containsKey(day)) {
                    days.put(day, new WarPhaseStage(DAY_DURATION, 0, WarPhase.PEACE));
                }
            }
        }

        for (Map<Integer, WarPhaseStage> days : schedule.values()) {
            for (Map.Entry<Integer, WarPhaseStage> entry : days.entrySet()) {
                WarPhaseStage stage = entry.getValue();
                long fullDuration = stage.getLastWarPhaseStage().getFullDuration();

                if (fullDuration > DAY_DURATION) {
                    FLogger.ERROR.log("Duration exceeds day length in week/day " + entry.getKey() + ". Using PEACE phase.");
                    days.put(entry.getKey(), new WarPhaseStage(DAY_DURATION, 0, WarPhase.PEACE));
                } else if (fullDuration < DAY_DURATION) {
                    FLogger.WARN.log("Duration is shorter than day length in week/day " + entry.getKey() + ". Adding PEACE phase.");
                    stage.getLastWarPhaseStage().setNextStage(
                            new WarPhaseStage(DAY_DURATION - fullDuration, fullDuration, WarPhase.PEACE)
                    );
                }
            }
        }
    }

    private void setupInactiveSchedule() {
        for (int week = 1; week < 8; week++) {
            Map<Integer, WarPhaseStage> staleStages = new HashMap<>(7);
            for (int day = 1; day < 8; day++) {
                staleStages.put(day, new WarPhaseStage(DAY_DURATION, 0, WarPhase.PEACE));
            }
            schedule.put(week, staleStages);
        }
    }

    private void loadWeek(int week, ConfigurationSection section) {
        schedule.putIfAbsent(week, new HashMap<>());
        for (String key : section.getKeys(false)) {
            List<Integer> days = getSeparatedValues(key);
            ConfigurationSection daySection = section.getConfigurationSection(key);
            assert daySection != null : "Section for week '" + week + "' day '" + key + "' not found.";

            for (int day : days) {
                WarPhaseStage warPhaseStage = new WarPhaseStage(daySection, 0);
                WarPhaseStage lastStage = warPhaseStage.getLastWarPhaseStage();
                long fullDuration = lastStage.getLastWarPhaseStage().getFullDuration();

                if (fullDuration > DAY_DURATION) {
                    FLogger.ERROR.log("Duration of week " + week + " day " + day + " is too long. Inactive stage will be used instead...");
                    warPhaseStage = new WarPhaseStage(DAY_DURATION, 0, WarPhase.PEACE);
                } else if (fullDuration < DAY_DURATION) {
                    FLogger.WARN.log("Duration of week " + week + " day " + day + " is too short. Inactive stage will be used additionally...");
                    lastStage.setNextStage(new WarPhaseStage(DAY_DURATION - fullDuration, fullDuration, WarPhase.PEACE));
                }
                schedule.get(week).put(day, warPhaseStage);
            }
        }
    }

    private List<Integer> getSeparatedValues(String key) {
        List<Integer> result = new ArrayList<>();
        if (key.contains("-")) {
            String[] split = key.split("-");
            int start = Integer.parseInt(split[0]);
            int end = Integer.parseInt(split[1]);
            int max = Math.max(start, Math.max(end, 7));
            result.add(start); // Add the first value

            while (start != end) {
                if (++start > max) {
                    start -= max;
                }
                result.add(start);
            }
        } else {
            result.add(Integer.parseInt(key));
        }
        return result;
    }

    public void saveRuntimeState(@NotNull ConfigurationSection section) {
        section.set("seasonStart", seasonStart.toString());
        section.set("currentWeek", null);
        if (currentStage != null && !debugMode) {
            section.set("last", currentStage.getWarPhase().name());
            section.set("lastEnd", midnight.toInstant().toEpochMilli() + currentStage.getFullDuration());
        }
    }

    public void loadRuntimeState(@Nullable ConfigurationSection section) {
        if (section == null) {
            return;
        }
        String start = section.getString("seasonStart");
        if (start != null) {
            seasonStart = LocalDate.parse(start);
        } else if (section.contains("currentWeek")) {
            // Saved before seasons had a start date
            startInWeek(section.getInt("currentWeek"));
        }
        lastPhase = WarPhase.parse(section.getString("last", WarPhase.UNDEFINED.name()));
        lastPhaseEnd = section.getLong("lastEnd");
    }

    public int getCurrentWeek() {
        return weekOf(midnight.toLocalDate());
    }

    public int getWeeks() {
        return schedule.size();
    }

    public @NotNull LocalDate getSeasonStart() {
        return seasonStart;
    }

    /* Getters and setters */

    public @NotNull WarPhaseStage getCurrentWarPhaseStage() {
        return currentStage;
    }

    public @NotNull WarPhase getCurrentWarPhase() {
        if (currentStage == null) { // TODO: Quick fix for NPE
            return WarPhase.PEACE;
        }
        return currentStage.getWarPhase();
    }

    /** @return less than 0 while the schedule is on hold */
    public long getMillisUntilNextPhase() {
        return debugMode || currentStage == null ? -1 : currentStage.getDelay(midnight.toInstant().toEpochMilli()) * 50;
    }

    public @NotNull WarPhaseStage getNextWarPhaseStage() {
        return currentStage.getNextStage() == null ? getNextDayWarPhaseStage() : currentStage.getNextStage();
    }

    public @NotNull WarPhase getNextWarPhase() {
        return getNextWarPhaseStage().getWarPhase();
    }

    public @NotNull WarPhaseStage getNextDayWarPhaseStage() {
        return stageOf(midnight.toLocalDate().plusDays(1));
    }

    public @NotNull WarPhase getNextDayWarPhase() {
        return getNextDayWarPhaseStage().getWarPhase();
    }

    public @Nullable BukkitTask getRunningTask() {
        return runningTask;
    }

    public void setRunningTask(@Nullable BukkitTask runningTask) {
        this.runningTask = runningTask;
    }

    public void cancelRunningTask()  {
        if (runningTask != null) {
            runningTask.cancel();
            Factions.log("Cancelled running warphase task.");
            runningTask = null;
        }
    }

    public boolean isDebugMode() {
        return debugMode;
    }

    public void debugWarPhase(@NotNull WarPhase warPhase) {
        this.debugMode = true;
        cancelRunningTask();
        WarPhase oldPhase = currentStage.getWarPhase();
        oldPhase.onChangeTo(warPhase);
        this.currentStage = new WarPhaseStage(DAY_DURATION, 0, warPhase);
        this.currentStage.setNextStage(currentStage);
        if (oldPhase != warPhase) {
            new WarPhaseChangeEvent(oldPhase, warPhase).callEvent();
        }
        warPhase.announce();
    }

    public void disableDebugMode() {
        this.debugMode = false;
        cancelRunningTask();
        WarPhaseStage debugged = currentStage;
        findCurrentStage();
        WarPhaseStage scheduled = currentStage;
        this.currentStage = debugged;
        switchTo(scheduled);
    }
}

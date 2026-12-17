package de.erethon.factions.meta;

import de.erethon.aergia.Aergia;
import de.erethon.aergia.player.EPlayer;
import de.erethon.aergia.scoreboard.ScoreboardComponent;
import de.erethon.aergia.scoreboard.ScoreboardLines;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.util.FUtil;
import de.erethon.factions.war.WarPhaseManager;
import de.erethon.questsxl.QuestsXL;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Starts the world-boss metas on their timetable and shows what is coming next: an announcement
 * shortly before a start, a sidebar line, and the timetable dialog.
 */
public final class MetaScheduler {

    /** How late a start may still fire, e.g. after a lag spike or a restart right at the slot. */
    private static final Duration GRACE = Duration.ofMinutes(2);

    public record Slot(MetaTimetableConfig.Meta meta, ZonedDateTime start, boolean skipped) {
        public ZonedDateTime end() {
            return start.plusMinutes(meta.durationMinutes());
        }
    }

    private final Factions plugin;
    private final Map<String, Long> started = new HashMap<>();
    private final Map<String, Long> announced = new HashMap<>();
    private MetaTimetableConfig config = MetaTimetableConfig.empty();
    private BukkitTask task;
    private ScoreboardLines sidebar;

    public MetaScheduler(@NotNull Factions plugin) {
        this.plugin = plugin;
    }

    public void apply(@NotNull MetaTimetableConfig config) {
        this.config = config;
        QuestsXL qxl = qxl();
        if (qxl != null && qxl.getEventManager() != null) {
            qxl.getEventManager().chains().setScheduledEntries(config.enabled()
                    ? config.metas().values().stream().map(MetaTimetableConfig.Meta::event).toList() : List.of());
        }
        if (task == null) {
            task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 200L, 200L);
        }
        if (sidebar == null && Bukkit.getPluginManager().isPluginEnabled("Aergia")) {
            sidebar = player -> sidebarLines(player);
            Aergia.inst().getEScoreboard().addScores(sidebar);
        }
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        if (sidebar != null && Bukkit.getPluginManager().isPluginEnabled("Aergia")) {
            Aergia.inst().getEScoreboard().removeScores(sidebar);
        }
        sidebar = null;
    }

    public @NotNull MetaTimetableConfig getConfig() {
        return config;
    }

    /* Schedule */

    private void tick() {
        if (!config.enabled()) return;
        ZonedDateTime now = ZonedDateTime.now(FUtil.ZONE_ID);
        for (Slot slot : slots(now.minus(GRACE), Duration.ofMinutes(config.announceMinutes()).plus(GRACE))) {
            String key = slot.meta().id();
            long at = slot.start().toInstant().toEpochMilli();
            if (slot.skipped()) continue;
            if (!slot.start().isAfter(now)) {
                if (started.getOrDefault(key, 0L) == at) continue;
                started.put(key, at);
                start(slot);
            } else if (config.announceMinutes() > 0 && announced.getOrDefault(key, 0L) != at) {
                announced.put(key, at);
                long minutes = Math.max(1, Duration.between(now, slot.start()).toMinutes());
                broadcast(slot, "factions.meta.announce", Component.text(minutes));
            }
        }
    }

    private void start(Slot slot) {
        QuestsXL qxl = qxl();
        if (qxl == null || qxl.getEventManager() == null) return;
        if (qxl.getEventManager().chains().startScheduled(slot.meta().event())) {
            broadcast(slot, "factions.meta.started");
        } else {
            plugin.getLogger().warning("Meta " + slot.meta().id() + " could not start its event "
                    + slot.meta().event() + " (unknown, disabled or still running).");
        }
    }

    private void broadcast(Slot slot, String key, Component... extra) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            List<Component> args = new ArrayList<>();
            args.add(name(player, slot.meta()));
            args.add(where(player, slot.meta()));
            args.addAll(List.of(extra));
            player.sendMessage(FDialogFactory.localize(player, Component.translatable(key, args)));
        }
    }

    /**
     * All starts from {@code from} until {@code from + horizon}, in order. Starts during war
     * phases with PvP are included but marked as skipped.
     */
    public @NotNull List<Slot> slots(@NotNull ZonedDateTime from, @NotNull Duration horizon) {
        List<Slot> slots = new ArrayList<>();
        ZonedDateTime until = from.plus(horizon);
        WarPhaseManager phases = plugin.getWar() == null ? null : plugin.getWar().getPhaseManager();
        for (MetaTimetableConfig.Meta meta : config.metas().values()) {
            for (ZonedDateTime day = from.toLocalDate().atStartOfDay(FUtil.ZONE_ID);
                 !day.isAfter(until); day = day.plusDays(1)) {
                for (LocalTime time : meta.times()) {
                    ZonedDateTime start = day.with(time);
                    if (start.isBefore(from) || start.isAfter(until)) continue;
                    boolean skipped = config.skipWarNights() && phases != null && overlapsWar(phases, start, meta);
                    slots.add(new Slot(meta, start, skipped));
                }
            }
        }
        slots.sort(Comparator.comparing(Slot::start));
        return slots;
    }

    private static boolean overlapsWar(WarPhaseManager phases, ZonedDateTime start, MetaTimetableConfig.Meta meta) {
        for (int minute = 0; minute <= meta.durationMinutes(); minute += 15) {
            if (phases.getScheduledPhaseAt(start.plusMinutes(minute)).isAllowPvP()) return true;
        }
        return false;
    }

    /** The meta running right now, if its event chain is still going. */
    public @Nullable Slot running() {
        QuestsXL qxl = qxl();
        if (qxl == null || qxl.getEventManager() == null) return null;
        ZonedDateTime now = ZonedDateTime.now(FUtil.ZONE_ID);
        for (Slot slot : slots(now.minusMinutes(MetaTimetableConfig.MAX_DURATION), Duration.ofMinutes(MetaTimetableConfig.MAX_DURATION))) {
            if (!slot.skipped() && !slot.start().isAfter(now) && slot.end().isAfter(now)
                    && qxl.getEventManager().chains().isRunning(slot.meta().event())) {
                return slot;
            }
        }
        return null;
    }

    public @Nullable Slot next() {
        ZonedDateTime now = ZonedDateTime.now(FUtil.ZONE_ID);
        return slots(now, Duration.ofDays(2)).stream().filter(slot -> !slot.skipped()).findFirst().orElse(null);
    }

    /* Presentation */

    private List<ScoreboardComponent> sidebarLines(EPlayer ePlayer) {
        Player player = ePlayer.getPlayer();
        if (player == null || !config.enabled() || config.metas().isEmpty()) return List.of();
        Slot running = running();
        if (running != null) {
            Component line = FDialogFactory.localize(player, Component.translatable("factions.meta.sidebar_running",
                    name(player, running.meta())));
            return List.of(ScoreboardComponent.of(p -> line));
        }
        Slot next = next();
        if (next == null) return List.of();
        long minutes = Duration.between(ZonedDateTime.now(FUtil.ZONE_ID), next.start()).toMinutes();
        if (minutes > Math.max(15, config.announceMinutes())) return List.of();
        Component line = FDialogFactory.localize(player, Component.translatable("factions.meta.sidebar_next",
                Component.text(Math.max(1, minutes)), name(player, next.meta())));
        return List.of(ScoreboardComponent.of(p -> line));
    }

    /** The timetable dialog: today's and tomorrow's starts, with war nights crossed out. */
    public void showTimetable(@NotNull Player player) {
        ZonedDateTime now = ZonedDateTime.now(FUtil.ZONE_ID);
        List<Component> body = new ArrayList<>();
        if (!config.enabled() || config.metas().isEmpty()) {
            body.add(Component.translatable("factions.meta.none"));
        } else {
            Slot running = running();
            if (running != null) {
                body.add(Component.translatable("factions.meta.now", name(player, running.meta()), where(player, running.meta()))
                        .color(NamedTextColor.GOLD));
                body.add(Component.empty());
            }
            int day = -1;
            for (Slot slot : slots(now, Duration.ofHours(30))) {
                int dayOfYear = slot.start().getDayOfYear();
                if (dayOfYear != day) {
                    day = dayOfYear;
                    body.add(Component.translatable(dayOfYear == now.getDayOfYear() ? "factions.meta.today" : "factions.meta.tomorrow")
                            .color(NamedTextColor.GRAY));
                }
                Component time = Component.text(String.format("%02d:%02d  ", slot.start().getHour(), slot.start().getMinute()));
                Component line = time.append(name(player, slot.meta())).append(Component.text("  ")).append(where(player, slot.meta()));
                body.add(slot.skipped()
                        ? line.color(NamedTextColor.DARK_GRAY).append(Component.translatable("factions.meta.war_night"))
                        : line);
            }
        }
        FDialogFactory.showNotice(player, Component.translatable("factions.meta.title"), body);
    }

    private static Component name(Player player, MetaTimetableConfig.Meta meta) {
        return Component.text(meta.name("de".equals(player.locale().getLanguage())), NamedTextColor.YELLOW);
    }

    private Component where(Player player, MetaTimetableConfig.Meta meta) {
        Alliance alliance = meta.alliance() < 0 ? null : plugin.getAllianceCache().getById(meta.alliance());
        return alliance == null ? Component.translatable("factions.meta.neutral").color(NamedTextColor.GRAY)
                : Component.text("(").append(alliance.getColoredShortName()).append(Component.text(")")).color(NamedTextColor.GRAY);
    }

    private static @Nullable QuestsXL qxl() {
        return Bukkit.getPluginManager().isPluginEnabled("QuestsXL") ? QuestsXL.get() : null;
    }
}

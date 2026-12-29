package de.erethon.factions.war.hud;

import org.bukkit.command.CommandSender;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.player.RegionTitle;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.war.structure.CrystalWarStructure;
import de.erethon.factions.war.structure.GateWarStructure;
import de.erethon.factions.war.structure.OccupyWarStructure;
import de.erethon.factions.war.structure.WarCastleStructure;
import de.erethon.questsxl.player.PlayerUi;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What players see of the war at the top of their screen: the state of the region they fight over, and short notices of
 * what happened elsewhere. All of it is boss bars. The Erethon pack hides the strip of purple ones and paints the text,
 * everybody else sees ordinary bars.
 */
public final class WarHud implements Listener {

    private static final long NOTICE_MILLIS = 5000;
    /** While others are waiting. */
    private static final long SHORT_NOTICE_MILLIS = 2500;
    private static final int MOST_WAITING = 6;

    private record Notice(WarIcon icon, Component text) {
    }

    private static final class View {
        private final BossBar meters = bar(), status = bar(), notice = bar();
        private final Map<BossBar, Boolean> shown = new HashMap<>();
        private final Deque<Notice> waiting = new ArrayDeque<>();
        private Notice current;
        private long since;

        private static BossBar bar() {
            return BossBar.bossBar(Component.empty(), 0, BossBar.Color.PURPLE, BossBar.Overlay.PROGRESS);
        }
    }

    private final Factions plugin;
    private final Map<UUID, View> views = new HashMap<>();

    public WarHud(@NotNull Factions plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, () -> Bukkit.getOnlinePlayers().forEach(this::update), 20, 10);
    }

    /* Notices */

    /** Shows a line for a few seconds, after those that are waiting already. */
    public void notice(@NotNull Player player, @NotNull WarIcon icon, @NotNull Component text) {
        View view = views.computeIfAbsent(player.getUniqueId(), id -> new View());
        Notice notice = new Notice(icon, text);
        if (notice.equals(view.current) || view.waiting.contains(notice)) {
            return;
        }
        view.waiting.add(notice);
        if (view.waiting.size() > MOST_WAITING) {
            view.waiting.poll();
        }
        update(player);
    }

    /** The answer to something the player did, or a plain message on the console. */
    public void answer(@Nullable CommandSender receiver, @NotNull WarIcon icon, @NotNull Component text) {
        if (receiver instanceof Player player) {
            notice(player, icon, text);
        } else if (receiver != null) {
            receiver.sendMessage(text);
        }
    }

    /* Siege */

    /** Shows a change at once instead of with the next update. */
    public void refresh(@NotNull FPlayer fPlayer) {
        if (fPlayer.getPlayer() != null) {
            update(fPlayer.getPlayer());
        }
    }

    private void update(Player player) {
        if (Bukkit.getPluginManager().isPluginEnabled("QuestsXL")) {
            boolean newcomer = PlayerUi.isNewcomer(player);
            if (newcomer || PlayerUi.isInCutscene(player)) {
                hide(player, newcomer);
                return;
            }
        }
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        List<SiegeMeter> meters = fPlayer != null && fPlayer.getCurrentRegion() instanceof WarRegion region ? meters(fPlayer, region) : List.of();
        Component status = fPlayer != null && fPlayer.getCurrentRegion() instanceof WarRegion region ? status(fPlayer, region) : null;
        View view = views.get(player.getUniqueId());
        if (view == null) {
            if (meters.isEmpty() && status == null) {
                return;
            }
            views.put(player.getUniqueId(), view = new View());
        }
        boolean painted = RegionTitle.painted(player);
        show(player, view, view.meters, meters.isEmpty() ? null : painted ? WarHudStyle.meters(meters) : plain(meters), painted, BossBar.Color.YELLOW,
                meters.isEmpty() ? 0 : meters.getLast().share());
        show(player, view, view.status, status == null ? null : painted ? status.font(WarHudStyle.FONT).colorIfAbsent(WarHudStyle.TEXT) : status, painted, BossBar.Color.WHITE, 0);
        advance(view);
        Notice notice = view.current;
        show(player, view, view.notice, notice == null ? null : painted ? WarHudStyle.line(notice.icon(), notice.text()) : notice.text(), painted, BossBar.Color.WHITE, 0);
    }

    /** Notices wait until a cutscene is over. In the tutorial they are dropped, since they would mean nothing to the player. */
    private void hide(Player player, boolean forget) {
        View view = views.get(player.getUniqueId());
        if (view == null) {
            return;
        }
        for (BossBar bar : List.of(view.meters, view.status, view.notice)) {
            show(player, view, bar, null, false, BossBar.Color.WHITE, 0);
        }
        if (forget) {
            view.waiting.clear();
            view.current = null;
        }
    }

    private static void advance(View view) {
        long now = System.currentTimeMillis();
        if (view.current != null && now - view.since < (view.waiting.isEmpty() ? NOTICE_MILLIS : SHORT_NOTICE_MILLIS)) {
            return;
        }
        view.current = view.waiting.poll();
        view.since = now;
    }

    private static void show(Player player, View view, BossBar bar, @Nullable Component text, boolean painted, BossBar.Color plain, double progress) {
        boolean before = view.shown.getOrDefault(bar, false);
        if (text == null) {
            if (before) {
                player.hideBossBar(bar);
                view.shown.put(bar, false);
            }
            return;
        }
        bar.name(text);
        bar.color(painted ? BossBar.Color.PURPLE : plain);
        bar.progress(painted ? 0 : (float) Math.clamp(progress, 0, 1));
        if (!before) {
            player.showBossBar(bar);
            view.shown.put(bar, true);
        }
    }

    private static Component plain(List<SiegeMeter> meters) {
        TextComponent.Builder line = Component.text();
        for (int i = 0; i < meters.size(); i++) {
            if (i > 0) {
                line.append(Component.text("  |  ", NamedTextColor.DARK_GRAY));
            }
            line.append(meters.get(i).name().color(NamedTextColor.GRAY)).append(Component.text(" " + meters.get(i).percent() + " %", meters.get(i).color()));
        }
        return line.build();
    }

    /** From the outside to the inside, and what is being repaired at the end. */
    private List<SiegeMeter> meters(FPlayer viewer, WarRegion region) {
        List<SiegeMeter> meters = new ArrayList<>();
        boolean owner = region.getAlliance() != null && viewer.getWarAlliance() == region.getAlliance();
        if (plugin.getWarObjectives().isOpen(region) && viewer.getWarAlliance() != null) {
            Player player = viewer.getPlayer();
            region.getStructures(GateWarStructure.class).values().stream()
                    .min(Comparator.comparingDouble(gate -> gate.getBox().getCenter().distanceSquared(player.getLocation().toVector())))
                    .ifPresent(gate -> meters.add(gate.getMeter()));
            region.getStructures(CrystalWarStructure.class).values().stream()
                    .max(Comparator.comparingDouble(CrystalWarStructure::getEnergy))
                    .ifPresent(crystal -> meters.add(crystal.getMeter()));
            region.getStructures(OccupyWarStructure.class).values().stream().findFirst().ifPresent(circle -> meters.add(circle.getMeter()));
            // Nothing to defend against
            if (owner && meters.stream().allMatch(meter -> meter.icon() == WarIcon.FLAG ? meter.share() <= 0 : meter.share() >= 1)) {
                meters.clear();
            }
        } else if (owner) {
            region.getStructures(GateWarStructure.class).values().stream().filter(GateWarStructure::isDamaged).findFirst()
                    .ifPresent(gate -> meters.add(gate.getMeter()));
        }
        if (owner) {
            region.getStructures(WarCastleStructure.class).values().stream().filter(WarCastleStructure::isRepairing).findFirst()
                    .ifPresent(castle -> meters.add(new SiegeMeter(WarIcon.HAMMER, Component.translatable("factions.war.hud.repair"),
                            castle.getRepairProgress(), WarHudStyle.REPAIR)));
        }
        return meters;
    }

    /** The one thing that matters most to this player right now. */
    private @Nullable Component status(FPlayer viewer, WarRegion region) {
        Alliance alliance = viewer.getWarAlliance();
        if (alliance != null && alliance == region.getAlliance()
                && region.getStructures(GateWarStructure.class).values().stream().anyMatch(GateWarStructure::lacksSupplies)) {
            return Component.translatable("factions.war.gate.noSupplies");
        }
        if (alliance == null || !plugin.getWarObjectives().isOpen(region)) {
            return null;
        }
        if (region.getRegionalWarTracker().isCrystalCarrier(viewer.getPlayer())) {
            return Component.translatable("factions.war.hud.bringCharge");
        }
        for (OccupyWarStructure circle : region.getStructures(OccupyWarStructure.class).values()) {
            Component status = circle.getStatus(viewer);
            if (status != null) {
                return status;
            }
        }
        if (alliance == region.getAlliance()) {
            for (CrystalWarStructure crystal : region.getStructures(CrystalWarStructure.class).values()) {
                org.bukkit.Location carrier = crystal.getCarrierLocation();
                if (carrier != null) {
                    return Component.translatable("factions.war.hud.carrier", Component.text(carrier.getBlockX()), Component.text(carrier.getBlockZ()));
                }
            }
        }
        return null;
    }

    @EventHandler
    private void onQuit(PlayerQuitEvent event) {
        views.remove(event.getPlayer().getUniqueId());
    }

    public void shutdown() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            View view = views.remove(player.getUniqueId());
            if (view != null) {
                view.shown.forEach((bar, shown) -> player.hideBossBar(bar));
            }
        }
    }

    /** Shows something to all members of an alliance, or to everybody who takes part in the war. */
    public void noticeAll(@Nullable Alliance alliance, @NotNull WarIcon icon, @NotNull Component text) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
            if (fPlayer == null) {
                continue;
            }
            if (alliance == null ? fPlayer.getWarAlliance() != null : fPlayer.getAlliance() == alliance || fPlayer.getWarAlliance() == alliance) {
                notice(player, icon, text);
            }
        }
    }
}

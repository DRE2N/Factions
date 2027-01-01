package de.erethon.factions.economy.gui;

import de.erethon.factions.war.structure.GateWarStructure;
import de.erethon.factions.war.hud.SiegeMeter;
import de.erethon.factions.war.hud.WarIcon;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.economy.FEconomy;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.LazyChunk;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionCache;
import de.erethon.factions.region.RegionMap;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.util.FBroadcastUtil;
import de.erethon.factions.util.FUtil;
import de.erethon.factions.war.RegionalWarTracker;
import de.erethon.factions.war.WarHistory;
import de.erethon.factions.war.WarObjectiveTier;
import de.erethon.factions.war.WarObjectiveUpgrade;
import de.erethon.factions.war.WarPhase;
import de.erethon.factions.war.WarScore;
import de.erethon.factions.war.WarUpgradeConfig;
import de.erethon.factions.war.campaign.CampaignConfig;
import de.erethon.factions.war.campaign.TrackEvent;
import de.erethon.factions.war.campaign.WarCampaign;
import de.erethon.factions.war.campaign.WarEffort;
import de.erethon.factions.war.campaign.WarTrack;
import de.erethon.factions.war.edict.Edict;
import de.erethon.factions.war.edict.EdictEffect;
import de.erethon.factions.war.edict.EdictPoll;
import de.erethon.factions.war.edict.EdictService;
import de.erethon.factions.war.entities.caravans.ActiveCaravanRoute;
import de.erethon.factions.war.logistics.MusterOrder;
import de.erethon.factions.war.logistics.SupplyDispatcher;
import de.erethon.factions.war.logistics.WarChest;
import de.erethon.factions.war.structure.CrystalWarStructure;
import de.erethon.factions.war.structure.OccupyWarStructure;
import de.erethon.rhea.Rhea;
import de.erethon.rhea.RheaTip;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;

/**
 * The war window. Everyone sees how the war stands on a map of the border regions. Whoever leads a faction can
 * command regions and send supplies from the same pages.
 */
public final class FactionWarUi {
    private static final TextColor COPPER = FactionEconomyUi.COPPER;
    private static final TextColor SEA = FactionEconomyUi.SEA;
    private static final TextColor RED = FactionEconomyUi.RED;
    private static final TextColor SOFT = FactionEconomyUi.SOFT;
    private static final TextColor DIM = FactionEconomyUi.DIM;
    private static final TextColor WHITE = NamedTextColor.WHITE;
    private static final TextColor TEXT = TextColor.color(0xF1ECE2);
    private static final TextColor NOBODY = TextColor.color(0x8A9296);
    private static final TextColor UNAVAILABLE = TextColor.color(0x4A5459);
    private static final TextColor EMPTY = TextColor.color(0x3A474C);
    /** How long a page tells a player about their last click. */
    private static final long NOTICE_MILLIS = 6000;
    private static final int ALLIANCES = 3;
    private static final int FIGHTS = 2;
    private static final int GOALS = 5;
    private static final int STAGES = 3;
    private static final int EDICTS = 6;
    private static final int GOODS = 7;
    private static final int STOCKS = 6;
    private static final int COSTS = 3;
    /** Amounts that can be donated at once; -1 is everything that fits. */
    private static final int[] DONATIONS = {10, 50, 250, -1};

    private final FactionEconomyUi ui;
    private final Factions plugin = Factions.get();
    private final Map<UUID, Notice> notices = new HashMap<>();
    private final WarTimetable timetable = new WarTimetable();

    FactionWarUi(FactionEconomyUi ui) {
        this.ui = ui;
    }

    /** What came of the last click. Players do not see the chat behind the window. */
    private record Notice(Component text, long until) { }

    /** Whoever looks at the window, as they are right now. */
    private record Viewer(Player player, @Nullable FPlayer member, @Nullable Faction faction, @Nullable Alliance alliance, boolean officer, boolean leader) {
        String page(String id) {
            return officer ? id + "-officer" : id;
        }

        boolean holds(WarRegion region) {
            return alliance != null && region.getAlliance() == alliance;
        }
    }

    private Viewer viewer(Player player) {
        FPlayer member = plugin.getFPlayerCache().getByPlayer(player);
        Faction faction = member == null ? null : member.getFaction();
        return new Viewer(player, member, faction, member == null ? null : member.getAlliance(),
                faction != null && faction.isPrivileged(member), faction != null && (faction.isAdmin(member) || member.isBypass()));
    }

    private Component tr(Viewer viewer, String key, Component... args) {
        return ui.tr(viewer.player(), "war_" + key, args);
    }

    private static Component number(long value) {
        return Component.text(value);
    }

    private static Component of(long value, long whole) {
        return Component.text(value + " / " + whole);
    }

    /** Shows the message on the war pages for a moment. */
    private void tell(Player player, Component message) {
        notices.put(player.getUniqueId(), new Notice(ui.local(player, message), System.currentTimeMillis() + NOTICE_MILLIS));
    }

    private Rhea.DialogBuilder page(Viewer viewer, String id, Consumer<Player> reopen) {
        Player player = viewer.player();
        Rhea.DialogBuilder page = ui.warPage(player, id, viewer.faction() != null ? Component.text(viewer.faction().getName())
                : viewer.alliance() != null ? viewer.alliance().getColoredShortName() : Component.empty(), reopen);
        ui.put(page, "nav_map", tr(viewer, "map"));
        page.action("go:map", this::open);
        ui.put(page, "nav_score", tr(viewer, "score"));
        page.action("go:score", this::showScore);
        ui.put(page, "nav_alliance", viewer.alliance() == null ? tr(viewer, "alliance").color(DIM) : tr(viewer, "alliance"));
        if (viewer.alliance() == null) page.hover("go:alliance", tr(viewer, "no_alliance"));
        else page.action("go:alliance", click -> showAlliance(click, 0, 0));
        ui.put(page, "nav_edicts", tr(viewer, "edicts"));
        page.action("go:edicts", click -> showEdicts(click, 0));
        if (viewer.officer()) {
            ui.put(page, "nav_supply", tr(viewer, "supply"));
            page.action("go:supply", this::showSupply);
        }
        return page;
    }

    /** @param otherwise what the line says if there is nothing to tell */
    private void notice(Viewer viewer, Rhea.DialogBuilder page, Component otherwise) {
        Notice notice = notices.get(viewer.player().getUniqueId());
        if (notice != null && notice.until() < System.currentTimeMillis()) {
            notices.remove(viewer.player().getUniqueId());
            notice = null;
        }
        ui.put(page, "notice", notice != null ? notice.text() : otherwise);
        if (notice != null) page.hover("war:notice", notice.text());
    }

    /** A button that may be out of reach right now. */
    private void button(Rhea.DialogBuilder page, String action, String slot, Component label, @Nullable Component problem, Consumer<Player> click) {
        ui.put(page, slot, problem == null ? label : label.color(DIM));
        if (problem == null) page.action(action, click);
        else page.hover(action, problem);
    }

    /* The map */

    /** What a region is chosen for on the map. */
    private enum Pick {
        TOWN, CHEST;

        boolean chest() {
            return this == CHEST;
        }
    }

    /** Opens the war window. */
    public void open(@NotNull Player player) {
        showMap(player, null);
    }

    private void showMap(Player player, @Nullable Pick pick) {
        Viewer viewer = viewer(player);
        Pick picking = viewer.officer() ? pick : null;
        Rhea.DialogBuilder page = page(viewer, viewer.page("war-map"), click -> showMap(click, pick));
        phase(viewer, page);
        ranking(viewer, page);
        notice(viewer, page, tr(viewer, picking == null ? "fights" : picking.chest() ? "pick_chest" : "pick_town"));
        List<WarRegion> fights = fights();
        if (fights.isEmpty()) {
            page.icon("fight_icon_0", "check", SEA);
            ui.put(page, "fight_name_0", tr(viewer, "no_fights"));
        }
        for (int i = 0; i < Math.min(FIGHTS, fights.size()); i++) {
            WarRegion region = fights.get(i);
            Status status = status(region);
            page.icon("fight_icon_" + i, "weapons", status.color);
            ui.put(page, "fight_name_" + i, name(viewer, region));
            ui.put(page, "fight_detail_" + i, sides(viewer, region));
            ui.put(page, "fight_value_" + i, Component.text(percent(progress(region)) + " %", status.color));
            page.icon("fight_next_" + i, "next", DIM);
            page.action("fight:" + i, click -> showRegion(click, region));
            page.hover("fight:" + i, regionTip(viewer, region));
        }
        if (picking != null) {
            ui.put(page, "nearest", tr(viewer, "cancel"));
            page.action("way:nearest", click -> showSupplies(click, picking));
        } else {
            WarRegion nearest = nearestFight(viewer);
            WarRegion waypoint = nearest != null ? null : plugin.getWar().getNearestWaypoint(player.getLocation(), viewer.alliance());
            WarRegion target = nearest != null ? nearest : waypoint;
            button(page, "way:nearest", "nearest", tr(viewer, waypoint != null ? "way_waypoint" : "way_fight"),
                    target == null ? tr(viewer, "no_fights") : null, click -> lead(click, target, waypoint != null));
            if (target != null) page.hover("way:nearest", name(viewer, target));
        }
        Set<WarRegion> choices = picking == null ? null
                : new HashSet<>(plugin.getWar().getSupplyDispatcher().getDestinations(viewer.alliance()));
        map(viewer, page, null, choices, (click, region) -> {
            if (picking == null) {
                showRegion(click, region);
            } else {
                setDestination(click, viewer(click), region, picking.chest());
                showSupplies(click, picking);
            }
        });
        page.show(player);
    }

    private interface RegionClick {
        void accept(Player player, WarRegion region);
    }

    /** @param choices the regions that can be clicked, null for all of them */
    private void map(Viewer viewer, Rhea.DialogBuilder page, @Nullable WarRegion selected, @Nullable Set<WarRegion> choices, RegionClick click) {
        Set<String> drawn = ui.warAreas();
        Set<WarRegion> supplied = new HashSet<>();
        if (viewer.alliance() != null) {
            for (ActiveCaravanRoute caravan : plugin.getWar().getCaravanRouting().getActiveRoutes()) {
                if (viewer.holds(caravan.route().end())) supplied.add(caravan.route().end());
            }
        }
        for (WarRegion region : regions()) {
            String area = "war:" + region.getId();
            if (!drawn.contains(area)) continue;
            boolean available = choices == null || choices.contains(region);
            RegionalWarTracker tracker = region.getRegionalWarTracker();
            Rhea.Area look = Rhea.Area.of(!available ? UNAVAILABLE : region.getAlliance() == null ? NOBODY : region.getAlliance().getColor());
            Status status = status(region);
            if (status == Status.FIGHT) {
                Alliance attacker = attacker(region);
                look = look.striped(attacker == null ? RED : attacker.getColor());
            }
            if (region == selected || choices != null && available) look = look.outlined(region == selected ? WHITE : COPPER);
            if (status != Status.CALM) look = look.marked("weapons", status == Status.FIGHT ? WHITE : COPPER);
            else if (supplied.contains(region)) look = look.marked("horses", COPPER);
            else if (tracker.getTier() == WarObjectiveTier.CAPITAL) look = look.marked("crown", COPPER);
            else if (viewer.faction() != null && tracker.getOperatingFaction() == viewer.faction()) look = look.marked("star", COPPER);
            else if (tracker.isWaypointAvailable(viewer.alliance())) look = look.marked("right", SEA);
            page.area(area, look);
            RheaTip tip = regionTip(viewer, region);
            if (supplied.contains(region)) tip.value(tr(viewer, "caravan"), tr(viewer, "on_the_way"));
            if (!available) tip.text(FMessage.WAR_MUSTER_NO_ROUTE.message().color(RED));
            page.hover(area, tip);
            if (available) page.action(area, clicked -> click.accept(clicked, region));
        }
    }

    private void phase(Viewer viewer, Rhea.DialogBuilder page) {
        WarPhase phase = plugin.getCurrentWarPhase();
        page.icon("phase", phase.isAllowCapture() ? "weapons" : "clock", phase.isAllowCapture() ? RED : COPPER);
        ui.put(page, "phase_title", ui.local(viewer.player(), phase.getDisplayName().message()));
        ui.put(page, "phase_note", tr(viewer, "phase_" + phase.name().toLowerCase(Locale.ROOT)));
        List<WarTimetable.Entry> phases = timetable.entries();
        if (phases.size() < 2) return;
        ui.put(page, "phase_next", ui.local(viewer.player(), phases.get(1).phase().getDisplayName().message()));
        ui.put(page, "phase_time", tr(viewer, "in", timeLeft(viewer, phases.getFirst())).color(COPPER));
    }

    private Component timeLeft(Viewer viewer, WarTimetable.Entry phase) {
        Duration left = Duration.between(FUtil.getDateTime(), phase.end());
        long minutes = Math.max(1, Math.ceilDiv(left.toSeconds(), 60L));
        return minutes >= 24 * 60 ? tr(viewer, "days", number(minutes / (24 * 60)), number(minutes / 60 % 24))
                : minutes >= 60 ? tr(viewer, "hours", number(minutes / 60), number(minutes % 60)) : tr(viewer, "minutes", number(minutes));
    }

    private List<Alliance> ranked() {
        List<Alliance> ranked = plugin.getAllianceCache().ranked();
        return ranked.subList(0, Math.min(ALLIANCES, ranked.size()));
    }

    /** The alliances with their points of the season and what they hold. */
    private void ranking(Viewer viewer, Rhea.DialogBuilder page) {
        ui.put(page, "rank_heading", tr(viewer, "ranking"));
        ui.put(page, "rank_points_label", tr(viewer, "points"));
        ui.put(page, "rank_regions_label", tr(viewer, "regions"));
        List<Alliance> ranked = ranked();
        for (int i = 0; i < ranked.size(); i++) {
            rank(viewer, page, i, ranked.get(i), ranked);
            ui.put(page, "rank_count_" + i, number(regionCount(ranked.get(i))));
        }
    }

    private void rank(Viewer viewer, Rhea.DialogBuilder page, int row, Alliance alliance, List<Alliance> ranked) {
        double most = Math.max(1, ranked.getFirst().getWarScore());
        page.icon("rank_icon_" + row, plugin.getEdictService().isEmperor(alliance) ? "crown" : "flag", alliance.getColor());
        ui.put(page, "rank_name_" + row, Component.text(alliance.getDisplayShortName()));
        page.meter("rank_bar_" + row, alliance.getWarScore() / most, alliance.getColor());
        ui.put(page, "rank_score_" + row, ui.text(viewer.player(), alliance.getWarScore()));
        WarScore score = plugin.getWar().getScore();
        RheaTip tip = ui.tip(Component.text(alliance.getDisplayLongName())).icon("flag", alliance.getColor())
                .value(tr(viewer, "total"), ui.text(viewer.player(), alliance.getWarScore()))
                .value(tr(viewer, "today"), number(score.getTotalScore(alliance)))
                .value(tr(viewer, "regions"), number(regionCount(alliance)));
        if (plugin.getCurrentWarPhase().isInfluencingScoring()) {
            tip.value(tr(viewer, "next_points", number(score.getMinutesUntilNextTick())), Component.text("+" + score.getPotentialPointsNextTick(alliance), SEA));
        }
        page.hover("rank:" + row, tip);
    }

    private long regionCount(Alliance alliance) {
        return regions().stream().filter(region -> region.getAlliance() == alliance).count();
    }

    /* Regions */

    private enum Status {
        CALM("calm", SEA), OPEN("open", COPPER), FIGHT("fight", RED);

        private final String key;
        private final TextColor color;

        Status(String key, TextColor color) {
            this.key = key;
            this.color = color;
        }
    }

    private List<WarRegion> regions() {
        List<WarRegion> regions = new ArrayList<>();
        for (RegionCache cache : plugin.getRegionManager()) {
            for (Region region : cache) if (region instanceof WarRegion war) regions.add(war);
        }
        regions.sort(Comparator.comparing(Region::getId));
        return regions;
    }

    private Component name(Viewer viewer, WarRegion region) {
        return region.getName().isBlank() ? tr(viewer, "unnamed", number(region.getId())) : Component.text(region.getName());
    }

    private Status status(WarRegion region) {
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        if (tracker.isContested() || tracker.getHighestCaptureProgressPercent() >= RegionalWarTracker.WAYPOINT_CONTESTED_DISABLE_PERCENT) return Status.FIGHT;
        return tracker.hasRequiredCrystals() && tracker.isCaptureUnlocked() && plugin.getCurrentWarPhase().isAllowCapture() ? Status.OPEN : Status.CALM;
    }

    /** Alliances that try to take the region, the one that has come furthest first. */
    private static List<Alliance> attackers(WarRegion region) {
        Set<Alliance> attackers = new LinkedHashSet<>();
        Alliance leading = region.getRegionalWarTracker().getAttacker();
        if (leading != null) attackers.add(leading);
        region.getStructures(OccupyWarStructure.class).values().forEach(place -> attackers.addAll(place.getActiveAlliances()));
        attackers.remove(region.getAlliance());
        return List.copyOf(attackers);
    }

    private static @Nullable Alliance attacker(WarRegion region) {
        List<Alliance> attackers = attackers(region);
        return attackers.isEmpty() ? null : attackers.getFirst();
    }

    /** How close the region is to being taken, from 0 to 1. */
    private static double progress(WarRegion region) {
        return Math.clamp(region.getRegionalWarTracker().getHighestCaptureProgressPercent() / 100, 0, 1);
    }

    /** @return the regions to look at, those with fights first */
    private List<WarRegion> fights() {
        return regions().stream().filter(region -> status(region) != Status.CALM)
                .sorted(Comparator.comparing(this::status).thenComparing(FactionWarUi::progress).reversed()).toList();
    }

    private Component sides(Viewer viewer, WarRegion region) {
        Alliance attacker = attacker(region);
        Component owner = region.getAlliance() == null ? tr(viewer, "nobody") : Component.text(region.getAlliance().getDisplayShortName());
        return attacker == null ? owner : owner.append(Component.text(" – " + attacker.getDisplayShortName()));
    }

    private Component owner(Viewer viewer, WarRegion region) {
        return region.getAlliance() == null ? tr(viewer, "nobody") : Component.text(region.getAlliance().getDisplayShortName(), region.getAlliance().getColor());
    }

    private Component commander(Viewer viewer, RegionalWarTracker tracker) {
        return tracker.getOperatingFaction() == null ? tr(viewer, "nobody") : Component.text(tracker.getOperatingFaction().getName());
    }

    private RheaTip regionTip(Viewer viewer, WarRegion region) {
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        Status status = status(region);
        TextColor color = region.getAlliance() == null ? NOBODY : region.getAlliance().getColor();
        RheaTip tip = ui.tip(name(viewer, region)).icon(tracker.getTier() == WarObjectiveTier.CAPITAL ? "crown" : "building", color)
                .value(tr(viewer, "alliance"), owner(viewer, region))
                .value(tr(viewer, "status"), tr(viewer, status.key).color(status.color));
        if (status != Status.CALM || progress(region) > 0) {
            Alliance attacker = attacker(region);
            tip.value(tr(viewer, "capture"), Component.text((attacker == null ? "" : attacker.getDisplayShortName() + " ") + percent(progress(region)) + " %"))
                    .meter(progress(region), attacker == null ? RED : attacker.getColor());
        }
        return tip.value(tr(viewer, "worth"), tr(viewer, "worth_points", number(tracker.getRegionValue())))
                .value(tr(viewer, "command"), commander(viewer, tracker));
    }

    private static int percent(double fraction) {
        return (int) Math.floor(fraction * 100);
    }

    /** The title of the region pages. */
    private void regionHead(Viewer viewer, Rhea.DialogBuilder page, WarRegion region) {
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        Status status = status(region);
        page.icon("region_icon", tracker.getTier() == WarObjectiveTier.CAPITAL ? "crown" : "building",
                region.getAlliance() == null ? NOBODY : region.getAlliance().getColor());
        ui.put(page, "region_name", name(viewer, region));
        ui.put(page, "region_sub", tier(viewer, region));
        ui.put(page, "region_state", tr(viewer, status.key).color(status.color));
        ui.put(page, "way", tr(viewer, "way"));
        page.action("way:region", click -> lead(click, region, false));
    }

    private void pair(Viewer viewer, Rhea.DialogBuilder page, String id, Component value) {
        ui.put(page, id + "_label", tr(viewer, id));
        ui.put(page, id + "_value", value);
    }

    private Component tier(Viewer viewer, WarRegion region) {
        return tr(viewer, "tier_" + region.getRegionalWarTracker().getTier().name().toLowerCase(Locale.ROOT)).append(Component.text(" · ")).append(owner(viewer, region));
    }

    private void strength(Viewer viewer, Rhea.DialogBuilder page, String id, @Nullable SiegeMeter meter) {
        pair(viewer, page, id, meter == null ? tr(viewer, "none").color(DIM) : meter.share() <= 0 ? tr(viewer, "destroyed").color(RED) : Component.text(meter.percent() + " %"));
        if (meter != null) {
            page.meter(id + "_bar", meter.share(), meter.color());
        }
    }

    /** Opens the window at a region. */
    public void showRegion(@NotNull Player player, @NotNull WarRegion region) {
        Viewer viewer = viewer(player);
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        Rhea.DialogBuilder page = page(viewer, viewer.page("war-region"), click -> showRegion(click, region));
        regionHead(viewer, page, region);
        // One broken gate is enough to get in, and one crystal is enough to protect the circle
        strength(viewer, page, "gate", region.getStructures(GateWarStructure.class).values().stream().map(GateWarStructure::getMeter)
                .min(Comparator.comparingDouble(SiegeMeter::share)).orElse(null));
        strength(viewer, page, "crystals", region.getStructures(CrystalWarStructure.class).values().stream().map(CrystalWarStructure::getMeter)
                .max(Comparator.comparingDouble(SiegeMeter::share)).orElse(null));
        if (viewer.officer()) {
            if (tracker.getOperatingFaction() != null) {
                ui.put(page, "region_sub", tier(viewer, region).append(Component.text(" · ")).append(commander(viewer, tracker)));
            }
            pair(viewer, page, "capture", Component.text(percent(progress(region)) + " %"));
            Alliance attacker = attacker(region);
            page.meter("capture_bar", progress(region), attacker == null ? RED : attacker.getColor());
            if (viewer.holds(region)) supplies(viewer, page, tracker);
            else pair(viewer, page, "supplies", tr(viewer, "unknown").color(DIM));
            notice(viewer, page, tr(viewer, "orders"));
            orders(viewer, page, region);
        } else {
            pair(viewer, page, "command", commander(viewer, tracker));
            ui.put(page, "capture_heading", tr(viewer, "capture"));
            List<Alliance> attackers = attackers(region);
            if (attackers.isEmpty()) ui.put(page, "capture_name_0", tr(viewer, "no_attack").color(SOFT));
            for (int i = 0; i < Math.min(ALLIANCES, attackers.size()); i++) {
                Alliance alliance = attackers.get(i);
                double share = alliance == tracker.getAttacker() ? progress(region) : 0;
                ui.put(page, "capture_name_" + i, Component.text(alliance.getDisplayShortName()));
                page.meter("capture_bar_" + i, share, alliance.getColor());
                ui.put(page, "capture_value_" + i, Component.text(percent(share) + " %"));
            }
            pair(viewer, page, "worth", tr(viewer, "worth_points", number(tracker.getRegionValue())));
            pair(viewer, page, "waypoint", waypoint(viewer, region));
        }
        ui.put(page, "overview", tr(viewer, "overview"));
        page.action("go:overview", this::open);
        map(viewer, page, region, null, this::showRegion);
        page.show(player);
    }

    private Component waypoint(Viewer viewer, WarRegion region) {
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        if (tracker.isWaypointAvailable(viewer.alliance())) return tr(viewer, "waypoint_ready").color(SEA);
        return tracker.getWaypointSpawn() == null || tracker.getUpgradeLevel(WarObjectiveUpgrade.WAYPOINT) == 0 ? tr(viewer, "none")
                : tr(viewer, "waypoint_locked").color(SOFT);
    }

    private void supplies(Viewer viewer, Rhea.DialogBuilder page, RegionalWarTracker tracker) {
        int supplies = tracker.getRepairSupplies(), room = supplies + tracker.getRepairSupplySpace();
        double share = room <= 0 ? 0 : (double) supplies / room;
        pair(viewer, page, "supplies", of(supplies, room).color(share < .25 ? RED : TEXT));
        page.meter("supplies_bar", share, share < .25 ? RED : SEA);
    }

    /* Commands of a faction */

    private void orders(Viewer viewer, Rhea.DialogBuilder page, WarRegion region) {
        Faction faction = viewer.faction();
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        Component foreign = viewer.holds(region) ? null : tr(viewer, "foreign_region");
        boolean commands = tracker.getOperatingFaction() == faction;
        order(viewer, page, "command", commands ? "check" : "flag", tr(viewer, commands ? "order_commanded" : "order_command"), commands,
                foreign != null ? foreign : tracker.getOperatingFaction() != null && !commands
                        ? tr(viewer, "commanded_by", Component.text(tracker.getOperatingFaction().getName())) : null,
                click -> {
                    takeCommand(click, viewer(click), region);
                    showRegion(click, region);
                });
        order(viewer, page, "front", "home", tr(viewer, "order_front"), false, foreign, click -> showFront(click, region));
        for (Pick pick : Pick.values()) {
            boolean current = isFront(faction, region, pick.chest());
            order(viewer, page, pick.chest() ? "chest" : "supply", current ? "check" : pick.chest() ? "chest" : "horses",
                    tr(viewer, "order_" + (pick.chest() ? "chest" : "supply")), current,
                    current ? null : getFrontProblem(viewer.player(), faction, region, pick.chest()), click -> {
                        setDestination(click, viewer(click), region, pick.chest());
                        showRegion(click, region);
                    });
        }
    }

    /** @param done whether there is nothing left to order */
    private void order(Viewer viewer, Rhea.DialogBuilder page, String id, String icon, Component label, boolean done, @Nullable Component problem,
                       Consumer<Player> click) {
        page.icon("order_icon_" + id, problem == null ? icon : "lock", problem != null ? DIM : done ? SEA : COPPER);
        ui.put(page, "order_" + id, problem != null ? label.color(DIM) : done ? label.color(SEA) : label);
        if (problem != null) page.hover("order:" + id, ui.local(viewer.player(), problem));
        else if (done) page.hover("order:" + id, tr(viewer, "order_active"));
        else page.action("order:" + id, click);
    }

    private void takeCommand(Player player, Viewer viewer, WarRegion region) {
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        if (!viewer.officer()) {
            tell(player, FMessage.ERROR_NO_PERMISSION.message());
        } else if (tracker.getOperatingFaction() != null || !tracker.canOperate(viewer.faction())) {
            tell(player, FMessage.ERROR_REGION_ALREADY_CLAIMED.message());
        } else {
            tracker.setOperatingFaction(viewer.faction());
            region.saveData();
            tell(player, FMessage.WAR_OBJECTIVE_CLAIMED.message(name(viewer, region)));
        }
    }

    /**
     * @param chest whether it is about the war chest of the alliance, otherwise about the goods of the faction
     * @return why the player can not send caravans to this region, null if they can
     */
    public @Nullable Component getFrontProblem(@NotNull Player player, @NotNull Faction faction, @NotNull WarRegion region, boolean chest) {
        FPlayer member = plugin.getFPlayerCache().getByPlayer(player);
        if (member == null || (chest ? !faction.isAdmin(member) && !member.isBypass() : !faction.isPrivileged(member))) {
            return (chest ? FMessage.WAR_CHEST_NO_SEND_PERMISSION : FMessage.WAR_MUSTER_NO_PERMISSION).message();
        }
        Alliance alliance = faction.getAlliance();
        if (alliance == null || region.getAlliance() != alliance) return FMessage.ERROR_PERMITLESS_ALLIANCE.message();
        return plugin.getWar().getSupplyDispatcher().getDestinations(alliance).contains(region) ? null : FMessage.WAR_MUSTER_NO_ROUTE.message();
    }

    /** @return whether the caravans go to this region already */
    public boolean isFront(@NotNull Faction faction, @NotNull WarRegion region, boolean chest) {
        SupplyDispatcher dispatcher = plugin.getWar().getSupplyDispatcher();
        return region == (!chest ? dispatcher.getDestination(faction)
                : faction.getAlliance() == null ? null : dispatcher.getChestDestination(faction.getAlliance()));
    }

    /** Sends the caravans to this region from now on, if the player may do that, and opens the page about them. */
    public void setFront(@NotNull Player player, @NotNull Faction faction, @NotNull WarRegion region, boolean chest) {
        Viewer viewer = viewer(player);
        if (viewer.faction() == faction) setDestination(player, viewer, region, chest);
        showSupplies(player, chest ? Pick.CHEST : Pick.TOWN);
    }

    private void setDestination(Player player, Viewer viewer, WarRegion region, boolean chest) {
        Faction faction = viewer.faction();
        if (faction == null) {
            tell(player, FMessage.ERROR_NO_PERMISSION.message());
            return;
        }
        if (isFront(faction, region, chest)) return;
        Component problem = getFrontProblem(player, faction, region, chest);
        if (problem != null) {
            tell(player, problem);
            return;
        }
        if (chest) {
            faction.getAlliance().getWarChest().setDestinationRegionId(region.getId());
            faction.getAlliance().saveData();
        } else {
            faction.getMusterOrder().setDestinationRegionId(region.getId());
            faction.saveData();
        }
        tell(player, tr(viewer, chest ? "chest_redirected" : "supply_redirected", name(viewer, region)).color(NamedTextColor.GREEN));
    }

    /* Finding the way */

    private @Nullable WarRegion nearestFight(Viewer viewer) {
        Location location = viewer.player().getLocation();
        return fights().stream().filter(region -> region.getWorld() == location.getWorld())
                .min(Comparator.comparingDouble(region -> center(region).distanceSquared(location))).orElse(null);
    }

    /** The chunk of the region that is closest to its middle, so that the way does not end next to it. */
    private static Location center(WarRegion region) {
        World world = region.getWorld();
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (LazyChunk chunk : region.getChunks()) {
            minX = Math.min(minX, chunk.getX());
            maxX = Math.max(maxX, chunk.getX());
            minZ = Math.min(minZ, chunk.getZ());
            maxZ = Math.max(maxZ, chunk.getZ());
        }
        double middleX = (minX + maxX) / 2.0, middleZ = (minZ + maxZ) / 2.0;
        return region.getChunks().stream().min(Comparator.comparingDouble(chunk -> Math.hypot(chunk.getX() - middleX, chunk.getZ() - middleZ)))
                .map(chunk -> new Location(world, chunk.getX() * 16 + 8, 64, chunk.getZ() * 16 + 8)).orElseGet(world::getSpawnLocation);
    }

    private void lead(Player player, WarRegion region, boolean waypoint) {
        Viewer viewer = viewer(player);
        Location spawn = region.getRegionalWarTracker().getWaypointSpawn();
        Location target = waypoint && spawn != null ? spawn : center(region);
        RegionMap map = Bukkit.getServicesManager().load(RegionMap.class);
        if (target.getWorld() == player.getWorld() && map != null && map.navigate(player, target.getBlockX(), target.getBlockZ(), name(viewer, region))) {
            player.closeDialog();
            return;
        }
        tell(player, tr(viewer, "coordinates", name(viewer, region), number(target.getBlockX()), number(target.getBlockZ())));
        if (waypoint) open(player);
        else showRegion(player, region);
    }

    /* Front depots */

    /** Opens the stores and upgrades of a region. Those who can not use them see the region instead. */
    public void showFront(@NotNull Player player, @NotNull WarRegion region) {
        showFront(player, region, upgrades().getFirst());
    }

    private void showFront(Player player, WarRegion region, WarObjectiveUpgrade chosen) {
        Viewer viewer = viewer(player);
        if (!viewer.officer() || !viewer.holds(region)) {
            showRegion(player, region);
            return;
        }
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        Rhea.DialogBuilder page = page(viewer, "war-front", click -> showFront(click, region, chosen));
        regionHead(viewer, page, region);
        ui.put(page, "region_sub", tr(viewer, "tier_" + tracker.getTier().name().toLowerCase(Locale.ROOT)).append(Component.text(" · "))
                .append(tr(viewer, "command")).append(Component.text(": ")).append(commander(viewer, tracker)));
        ui.put(page, "depot_heading", tr(viewer, "order_front"));
        supplies(viewer, page, tracker);
        List<Resource> goods = materiel();
        SupplyDispatcher dispatcher = plugin.getWar().getSupplyDispatcher();
        Component others = Component.empty();
        for (int i = 0; i < goods.size(); i++) {
            Resource good = goods.get(i);
            int stock = tracker.getDepotStock(good);
            if (i >= STOCKS) {
                others = others.append(Component.text(" · ")).append(goodName(viewer, good)).append(Component.text(" " + stock));
                continue;
            }
            page.icon("stock_icon_" + i, FactionGoodsUi.icon(good), stock == 0 ? DIM : WHITE);
            ui.put(page, "stock_" + i, stock == 0 ? number(0).color(DIM) : ui.text(player, stock));
            RheaTip tip = ui.tip(goodName(viewer, good)).icon(FactionGoodsUi.icon(good), COPPER)
                    .value(tr(viewer, "in_depot"), of(stock, tracker.getDepotCapacity()));
            int underway = dispatcher.getInFlight(region, good);
            if (underway > 0) tip.value(tr(viewer, "on_the_way"), number(underway));
            page.hover("stock:" + i, tip);
        }
        ui.put(page, "depot_room", tr(viewer, "room_per_good", number(tracker.getDepotCapacity())).append(others));

        ui.put(page, "upgrades_heading", tr(viewer, "upgrades"));
        List<WarObjectiveUpgrade> upgrades = upgrades();
        for (int slot = 0; slot < upgrades.size(); slot++) {
            WarObjectiveUpgrade upgrade = upgrades.get(slot);
            int i = slot, level = tracker.getUpgradeLevel(upgrade), max = tracker.getMaxUpgradeLevel(upgrade);
            boolean supported = supported(tracker, upgrade);
            boolean selected = upgrade == chosen;
            page.icon("upgrade_icon_" + i, upgradeIcon(upgrade), selected ? COPPER : supported ? WHITE : DIM);
            ui.put(page, "upgrade_name_" + i, upgradeName(viewer, upgrade).color(selected ? COPPER : supported ? TEXT : DIM));
            page.meter("upgrade_level_" + i, pips(level, max, SEA));
            if (selected) page.meter("upgrade_mark_" + i, 1, COPPER);
            page.hover("upgrade:" + i, ui.tip(upgradeName(viewer, upgrade)).icon(upgradeIcon(upgrade), COPPER)
                    .value(tr(viewer, "level"), of(level, max)).text(tr(viewer, "about_" + upgrade.name().toLowerCase(Locale.ROOT))));
            page.action("upgrade:" + i, click -> showFront(click, region, upgrade));
        }
        purchase(viewer, page, region, chosen);
        ui.put(page, "to_map", tr(viewer, "to_map"));
        page.action("go:region", click -> showRegion(click, region));
        ui.put(page, "to_supply", tr(viewer, "to_supply"));
        page.action("go:goods", this::showSupply);
        notice(viewer, page, Component.empty());
        page.show(player);
    }

    /** Upgrades that can be paid for. Those that cost a hidden good are not, whatever the level. */
    public static @NotNull List<WarObjectiveUpgrade> upgrades() {
        WarUpgradeConfig config = Factions.get().getWarUpgradeConfig();
        List<WarObjectiveUpgrade> upgrades = Arrays.stream(WarObjectiveUpgrade.values()).filter(upgrade -> IntStream.rangeClosed(1, config.getMaxLevel(upgrade))
                .noneMatch(level -> config.getCost(upgrade, level).materiel().keySet().stream().anyMatch(Resource::isHidden))).toList();
        return upgrades.isEmpty() ? List.of(WarObjectiveUpgrade.values()) : upgrades;
    }

    private List<Resource> materiel() {
        return plugin.getWarUpgradeConfig().getMaterielResources().stream().filter(good -> !good.isHidden()).toList();
    }

    private static boolean supported(RegionalWarTracker tracker, WarObjectiveUpgrade upgrade) {
        return upgrade != WarObjectiveUpgrade.WAYPOINT || tracker.getTier().supportsWaypoint();
    }

    /** One part of what an upgrade costs. */
    private record Cost(String icon, Component name, int needed, int stock, boolean enough) { }

    private void purchase(Viewer viewer, Rhea.DialogBuilder page, WarRegion region, WarObjectiveUpgrade upgrade) {
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        int level = tracker.getUpgradeLevel(upgrade);
        WarUpgradeConfig.UpgradeCost cost = supported(tracker, upgrade) ? tracker.getModifiedUpgradeCost(viewer.alliance(), upgrade, level + 1) : null;
        ui.put(page, "chosen_name", cost == null ? upgradeName(viewer, upgrade)
                : upgradeName(viewer, upgrade).append(Component.text(" · ")).append(tr(viewer, "level")).append(Component.text(" " + (level + 1))));
        if (cost == null) {
            button(page, "front:buy", "buy", tr(viewer, supported(tracker, upgrade) ? "maxed" : "unavailable"),
                    tr(viewer, supported(tracker, upgrade) ? "maxed" : "too_small"), click -> { });
            return;
        }
        List<Cost> costs = new ArrayList<>();
        cost.materiel().forEach((good, amount) -> costs.add(new Cost(FactionGoodsUi.icon(good), goodName(viewer, good), amount,
                tracker.getDepotStock(good), tracker.getDepotStock(good) >= amount)));
        if (cost.supplies() > 0) costs.add(new Cost("hammer", goodName(viewer, null), cost.supplies(), tracker.getRepairSupplies(),
                tracker.getRepairSupplies() >= cost.supplies()));
        if (cost.herone() > 0) costs.add(new Cost("coins", Component.text("Herone"), cost.herone(), -1,
                viewer.faction().getFAccount().canAfford(cost.herone(), FEconomy.TAX_CURRENCY)));
        RheaTip tip = ui.tip(upgradeName(viewer, upgrade)).icon(upgradeIcon(upgrade), COPPER);
        for (int i = 0; i < costs.size(); i++) {
            Cost part = costs.get(i);
            Component amount = part.stock() < 0 ? number(part.needed()) : Component.text(part.stock() + "/" + part.needed());
            if (i < COSTS) {
                page.icon("cost_icon_" + i, part.icon(), part.enough() ? WHITE : RED);
                ui.put(page, "cost_" + i, amount.color(part.enough() ? TEXT : RED));
            }
            tip.value(part.name(), amount.color(part.enough() ? TEXT : RED));
        }
        Cost missing = costs.stream().filter(part -> !part.enough()).findFirst().orElse(null);
        boolean commands = tracker.getOperatingFaction() == viewer.faction();
        if (!commands) tip.text(tr(viewer, "command_needed").color(RED));
        Component label = !commands ? tr(viewer, "no_command") : missing != null ? tr(viewer, "missing", missing.name()) : tr(viewer, "buy");
        ui.put(page, "buy", commands && missing == null ? label : label.color(DIM));
        page.hover("front:buy", tip);
        if (commands && missing == null) page.action("front:buy", click -> {
            buy(click, viewer(click), region, upgrade, level + 1);
        });
    }

    private void buy(Player player, Viewer viewer, WarRegion region, WarObjectiveUpgrade upgrade, int level) {
        if (!viewer.officer()) {
            tell(player, FMessage.ERROR_NO_PERMISSION.message());
            showFront(player, region, upgrade);
            return;
        }
        RegionalWarTracker tracker = region.getRegionalWarTracker();
        Component name = upgradeName(viewer, upgrade);
        WarUpgradeConfig.UpgradeCost cost = tracker.getModifiedUpgradeCost(viewer.alliance(), upgrade, level);
        tracker.buyUpgrade(viewer.faction(), upgrade, level, player, result -> {
            switch (result) {
                case NOT_OPERATOR -> tell(player, FMessage.ERROR_WAR_OBJECTIVE_NOT_OPERATOR.message(name(viewer, region)));
                case NOT_SUPPORTED -> tell(player, FMessage.ERROR_WAR_OBJECTIVE_UPGRADE_UNSUPPORTED.message(name));
                case MAX_LEVEL -> tell(player, FMessage.ERROR_WAR_OBJECTIVE_UPGRADE_MAXED.message(name));
                case MISSING_DEPOT -> tell(player, FMessage.ERROR_WAR_OBJECTIVE_DEPOT_MISSING.message(String.join(", ", tracker.getMissingDepotCost(cost))));
                case MISSING_HERONE -> tell(player, FMessage.ERROR_FACTION_HAS_NOT_ENOUGH_MONEY.message(String.valueOf(cost.herone())));
                case OUTDATED -> { } // The page shows how it is now
                case SUCCESS -> {
                    region.saveData();
                    tell(player, FMessage.WAR_OBJECTIVE_UPGRADE_BOUGHT.message(name, name(viewer, region)));
                    if (upgrade == WarObjectiveUpgrade.WAYPOINT) FBroadcastUtil.broadcastWar(WarIcon.FLAG, FMessage.WAR_OBJECTIVE_WAYPOINT_ENABLED, region.getName());
                }
            }
            if (player.isOnline()) showFront(player, region, upgrade);
        });
    }

    private Component upgradeName(Viewer viewer, WarObjectiveUpgrade upgrade) {
        return ui.tr(viewer.player(), "upgrade_" + upgrade.name().toLowerCase(Locale.ROOT));
    }

    static String upgradeIcon(WarObjectiveUpgrade upgrade) {
        return switch (upgrade) {
            case POINT_VALUE -> "star";
            case CRYSTAL_CAPACITY -> "mithril";
            case CRYSTAL_RECHARGE -> "up";
            case GATE_STRENGTH -> "building";
            case REPAIR_RATE -> "hammer";
            case OBJECTIVE_GUARDS -> "armor";
            case WAYPOINT -> "right";
        };
    }

    /** Small steps instead of a continuous bar. */
    private static List<Rhea.Span> pips(int filled, int count, TextColor color) {
        List<Rhea.Span> pips = new ArrayList<>();
        for (int i = 0; i < count; i++) pips.add(new Rhea.Span((double) i / count, (i + .82) / count, i < filled ? color : EMPTY));
        return pips;
    }

    /* Supplies */

    /** Repair supplies first (as {@code null}), then the goods upgrades ask for. */
    private List<Resource> goods() {
        List<Resource> goods = new ArrayList<>();
        goods.add(null);
        goods.addAll(materiel());
        return goods;
    }

    private Component goodName(Viewer viewer, @Nullable Resource good) {
        return good == null ? tr(viewer, "supplies_short") : ui.name(viewer.player(), good.displayName());
    }

    private static String goodIcon(@Nullable Resource good) {
        return good == null ? "hammer" : FactionGoodsUi.icon(good);
    }

    private int townStock(Faction faction, @Nullable Resource good) {
        return good == null ? plugin.getWar().getSupplyDispatcher().getRationStock(faction) : faction.getStorage().getResource(good);
    }

    /** Opens what the town sends to the front, for those who decide about it. */
    public void showSupply(@NotNull Player player) {
        showSupplies(player, Pick.TOWN);
    }

    /** Opens the war chest of the alliance, for those who can give to it. */
    public void showChest(@NotNull Player player) {
        showSupplies(player, Pick.CHEST);
    }

    private void showSupplies(Player player, Pick source) {
        Viewer viewer = viewer(player);
        if (!viewer.officer()) {
            open(player);
        } else if (source.chest() && viewer.alliance() != null) {
            showChest(player, viewer, 0, 0);
        } else {
            showSupply(player, viewer, 0);
        }
    }

    /** The way of the goods, and the switch between town and war chest. */
    private void flow(Viewer viewer, Rhea.DialogBuilder page, Pick source, @Nullable WarRegion target, Component load, SupplyDispatcher.Shipment plan) {
        ui.put(page, "switch_town", tr(viewer, "town"));
        page.action("switch:town", this::showSupply);
        ui.put(page, "switch_chest", viewer.alliance() == null ? tr(viewer, "chest").color(DIM) : tr(viewer, "chest"));
        if (viewer.alliance() == null) page.hover("switch:chest", tr(viewer, "no_alliance"));
        else page.action("switch:chest", this::showChest);
        page.icon("from", source.chest() ? "chest" : "home", COPPER);
        page.icon("arrow_0", "right", DIM);
        page.icon("cart", "horses", WHITE);
        ui.put(page, "load_name", load);
        ui.put(page, "load_sub", tr(viewer, "load", number(plan.total()), number(plugin.getLogisticsConfig().getMaxCargoPerCaravan())));
        page.icon("arrow_1", "right", DIM);
        page.icon("to", target == null ? "flag" : "building", target == null ? DIM : target.getAlliance().getColor());
        ui.put(page, "to_name", target == null ? tr(viewer, "no_target").color(DIM) : name(viewer, target));
        if (target != null) ui.put(page, "to_sub", tr(viewer, status(target).key).color(status(target).color));
        List<WarRegion> destinations = plugin.getWar().getSupplyDispatcher().getDestinations(viewer.alliance());
        button(page, "supply:front", "change", tr(viewer, target == null ? "choose_target" : "change_target"),
                source.chest() && !viewer.leader() ? ui.local(viewer.player(), FMessage.WAR_CHEST_NO_SEND_PERMISSION.message())
                        : destinations.isEmpty() ? ui.local(viewer.player(), FMessage.WAR_MUSTER_NO_ROUTE.message()) : null,
                click -> showMap(click, source));
    }

    /** @return why no caravan can leave, null if its way is known */
    private @Nullable Component routeProblem(Viewer viewer, SupplyDispatcher.Shipment plan) {
        return switch (plan.route().status()) {
            case FOUND -> null;
            case SEARCHING -> tr(viewer, "route_searching").color(SOFT);
            case UNAVAILABLE, NONE -> tr(viewer, "route_none").color(RED);
        };
    }

    private void more(Viewer viewer, Rhea.DialogBuilder page, String id, int current, int count, int size, IntConsumer open) {
        int pages = Math.max(1, Math.ceilDiv(count, size));
        if (pages == 1) return;
        ui.put(page, id + "_next", tr(viewer, "more", number(current + 1), number(pages)));
        page.action(id + ":next", click -> open.accept((current + 1) % pages));
    }

    private void showSupply(Player player, Viewer viewer, int listPage) {
        Faction faction = viewer.faction();
        SupplyDispatcher dispatcher = plugin.getWar().getSupplyDispatcher();
        MusterOrder order = faction.getMusterOrder();
        Rhea.DialogBuilder page = page(viewer, "war-supply", click -> {
            Viewer now = viewer(click);
            if (now.officer()) showSupply(click, now, listPage);
            else open(click);
        });
        WarRegion target = dispatcher.getDestination(faction);
        SupplyDispatcher.Shipment plan = dispatcher.planMuster(faction);
        flow(viewer, page, Pick.TOWN, target, nextCaravan(viewer, target, plan), plan);
        ui.put(page, "from_name", Component.text(faction.getName()));
        ui.put(page, "from_sub", tr(viewer, "interval", number(plugin.getLogisticsConfig().getDispatchIntervalMinutes())));
        ui.put(page, "goods_heading", tr(viewer, "share_heading"));
        List<Resource> goods = goods();
        more(viewer, page, "goods", listPage, goods.size(), GOODS, next -> showSupply(player, viewer(player), next));
        List<Integer> shares = plugin.getLogisticsConfig().getShareOptions();
        for (int i = 0; i < GOODS && listPage * GOODS + i < goods.size(); i++) {
            Resource good = goods.get(listPage * GOODS + i);
            int share = good == null ? order.getSuppliesShare() : order.getShare(good), step = shares.indexOf(share);
            boolean sent = share > 0;
            page.icon("good_icon_" + i, goodIcon(good), sent ? WHITE : DIM);
            ui.put(page, "good_name_" + i, goodName(viewer, good).color(sent ? TEXT : DIM));
            ui.put(page, "good_share_" + i, Component.text(share + " %", sent ? COPPER : DIM));
            if (shares.size() > 1) page.meter("good_steps_" + i, pips(Math.max(0, step), shares.size() - 1, COPPER));
            ui.put(page, "good_stock_" + i, tr(viewer, "in_town", ui.text(player, townStock(faction, good))));
            RheaTip tip = ui.tip(goodName(viewer, good)).icon(goodIcon(good), COPPER)
                    .value(tr(viewer, "share"), Component.text(share + " %"))
                    .value(tr(viewer, "town_stock"), ui.text(player, townStock(faction, good)))
                    .value(tr(viewer, "next_caravan"), number(good == null ? plan.supplies() : plan.cargo().getOrDefault(good, 0)));
            if (good == null) for (Resource ration : plugin.getWarUpgradeConfig().getSupplyRations()) {
                tip.value(ui.name(player, ration.displayName()).color(SOFT), ui.text(player, faction.getStorage().getResource(ration)));
            }
            page.hover("good:" + i, tip);
            if (shares.isEmpty()) continue;
            int next = shares.get((step + 1) % shares.size());
            page.action("good:" + i, click -> {
                Viewer now = viewer(click);
                if (!now.officer() || now.faction() != faction) {
                    tell(click, FMessage.WAR_MUSTER_NO_PERMISSION.message());
                    open(click);
                    return;
                }
                if (good == null) order.setSuppliesShare(next);
                else order.setShare(good, next);
                faction.saveData();
                showSupply(click, now, listPage);
            });
        }
        notice(viewer, page, Component.empty());
        ui.put(page, "send", tr(viewer, "send"));
        page.hover("supply:send", cargo(viewer, plan));
        page.action("supply:send", click -> {
            Viewer now = viewer(click);
            if (!now.officer() || now.faction() != faction) {
                tell(click, FMessage.WAR_MUSTER_NO_PERMISSION.message());
                open(click);
                return;
            }
            SupplyDispatcher.Shipment shipment = dispatcher.planMuster(faction);
            tell(click, sendResult(now, dispatcher.sendMusterNow(faction), shipment, FMessage.WAR_MUSTER_NOTHING_TO_SEND));
            showSupply(click, now, listPage);
        });
        page.show(player);
    }

    private RheaTip cargo(Viewer viewer, SupplyDispatcher.Shipment plan) {
        RheaTip tip = ui.tip(tr(viewer, "next_caravan")).icon("horses", COPPER);
        if (plan.supplies() > 0) tip.value(goodName(viewer, null), number(plan.supplies()));
        plan.cargo().forEach((good, amount) -> {
            if (amount > 0) tip.value(goodName(viewer, good), number(amount));
        });
        return plan.total() == 0 ? tip.text(tr(viewer, "no_cargo")) : tip;
    }

    private Component nextCaravan(Viewer viewer, @Nullable WarRegion target, SupplyDispatcher.Shipment plan) {
        if (target == null || !viewer.faction().getMusterOrder().hasCargo()) return tr(viewer, "not_planned").color(DIM);
        Component problem = routeProblem(viewer, plan);
        if (problem != null) return problem;
        if (plan.total() < plugin.getLogisticsConfig().getMinCargoPerCaravan()) return tr(viewer, "too_little").color(RED);
        long minutes = (plugin.getWar().getSupplyDispatcher().getTimeUntilNextDispatch(viewer.faction()) + 59_999) / 60_000;
        return minutes <= 0 ? tr(viewer, "due") : tr(viewer, "in", tr(viewer, "minutes", number(minutes)));
    }

    /** @param shipment what was planned right before it was sent */
    private Component sendResult(Viewer viewer, SupplyDispatcher.Result result, SupplyDispatcher.Shipment shipment, FMessage nothingToSend) {
        return switch (result) {
            case NO_DESTINATION -> FMessage.WAR_MUSTER_NO_DESTINATION.message();
            case NO_ROUTE -> FMessage.WAR_MUSTER_NO_ROUTE.message();
            case ROUTE_SEARCHING -> FMessage.WAR_MUSTER_ROUTE_SEARCHING.message();
            case ROUTE_UNAVAILABLE -> FMessage.WAR_MUSTER_ROUTE_UNAVAILABLE.message();
            case NOTHING_TO_SEND -> nothingToSend.message();
            case SENT -> tr(viewer, "sent", name(viewer, shipment.route().route().end()), number(shipment.total())).color(NamedTextColor.GREEN);
        };
    }

    private void showChest(Player player, Viewer viewer, int listPage, int selected) {
        Alliance alliance = viewer.alliance();
        Faction faction = viewer.faction();
        SupplyDispatcher dispatcher = plugin.getWar().getSupplyDispatcher();
        WarChest chest = alliance.getWarChest();
        Consumer<Player> reopen = click -> {
            Viewer now = viewer(click);
            if (now.officer() && now.alliance() != null) showChest(click, now, listPage, selected);
            else open(click);
        };
        Rhea.DialogBuilder page = page(viewer, "war-chest", reopen);
        WarRegion target = dispatcher.getChestDestination(alliance);
        SupplyDispatcher.Shipment plan = dispatcher.planChest(alliance, target);
        Component problem = target == null ? tr(viewer, "not_planned").color(DIM) : routeProblem(viewer, plan);
        flow(viewer, page, Pick.CHEST, target, problem != null ? problem : plan.total() == 0 ? tr(viewer, "empty").color(DIM) : tr(viewer, "ready").color(SEA), plan);
        ui.put(page, "from_name", tr(viewer, "chest"));
        ui.put(page, "from_sub", alliance.getColoredShortName());
        ui.put(page, "goods_heading", tr(viewer, "contents"));
        List<Resource> goods = goods();
        int chosen = Math.clamp(selected, 0, goods.size() - 1);
        more(viewer, page, "goods", listPage, goods.size(), GOODS, next -> showChest(player, viewer(player), next, next * GOODS));
        for (int i = 0; i < GOODS && listPage * GOODS + i < goods.size(); i++) {
            int index = listPage * GOODS + i, stock = chest.get(goods.get(index));
            Resource good = goods.get(index);
            boolean marked = index == chosen;
            page.icon("good_icon_" + i, goodIcon(good), marked ? COPPER : stock > 0 ? WHITE : DIM);
            ui.put(page, "good_name_" + i, goodName(viewer, good).color(marked ? COPPER : TEXT));
            ui.put(page, "good_amount_" + i, ui.text(player, stock).color(stock > 0 ? TEXT : DIM));
            page.meter("good_bar_" + i, chest.getCapacity() <= 0 ? 0 : (double) stock / chest.getCapacity(), SEA);
            if (marked) page.meter("good_mark_" + i, 1, COPPER);
            page.hover("good:" + i, ui.tip(goodName(viewer, good)).icon(goodIcon(good), COPPER)
                    .value(tr(viewer, "chest"), of(stock, chest.getCapacity()))
                    .value(tr(viewer, "town_stock"), ui.text(player, townStock(faction, good))));
            page.action("good:" + i, click -> {
                Viewer now = viewer(click);
                if (now.officer() && now.alliance() != null) showChest(click, now, listPage, index);
                else open(click);
            });
        }
        Resource good = goods.get(chosen);
        donations(viewer, page, goodName(viewer, good), tr(viewer, "stock", ui.text(player, townStock(faction, good))), townStock(faction, good), (click, amount) -> {
            Viewer now = viewer(click);
            int moved = !now.officer() || now.faction() != faction ? -1 : dispatcher.donate(faction, good, amount);
            if (moved > 0) plugin.getWarCampaign().award(now.member(), TrackEvent.DONATION, moved / 10);
            thank(click, now, moved, FMessage.WAR_CHEST_NOTHING_DONATED, FMessage.WAR_CHEST_DONATED, good);
            reopen.accept(click);
        });
        notice(viewer, page, Component.empty());
        button(page, "supply:send", "send", tr(viewer, "send_caravan"),
                viewer.leader() ? null : ui.local(player, FMessage.WAR_CHEST_NO_SEND_PERMISSION.message()), click -> {
                    Viewer now = viewer(click);
                    if (!now.leader() || now.faction() != faction || now.alliance() != alliance) {
                        tell(click, FMessage.WAR_CHEST_NO_SEND_PERMISSION.message());
                    } else {
                        SupplyDispatcher.Shipment shipment = dispatcher.planChest(alliance, dispatcher.getChestDestination(alliance));
                        tell(click, sendResult(now, dispatcher.sendChest(faction, alliance), shipment, FMessage.WAR_CHEST_EMPTY));
                    }
                    reopen.accept(click);
                });
        if (viewer.leader()) page.hover("supply:send", cargo(viewer, plan));
        page.show(player);
    }

    private interface Donation {
        void give(Player player, int amount);
    }

    private void donations(Viewer viewer, Rhea.DialogBuilder page, Component good, Component note, int stock, Donation donation) {
        ui.put(page, "donate_heading", tr(viewer, "donate", good));
        ui.put(page, "donate_note", note);
        for (int i = 0; i < DONATIONS.length; i++) {
            int amount = DONATIONS[i];
            button(page, "donate:" + i, "donate_" + i, amount < 0 ? tr(viewer, "all") : number(amount),
                    stock <= 0 || stock < amount ? tr(viewer, "stock", number(stock)) : null, click -> donation.give(click, amount < 0 ? Integer.MAX_VALUE : amount));
        }
    }

    /** @param moved how much was given, less than 0 if the player was not allowed to */
    private void thank(Player player, Viewer viewer, int moved, FMessage nothing, FMessage donated, @Nullable Resource good) {
        if (moved < 0) {
            tell(player, FMessage.WAR_CHEST_NO_DONATE_PERMISSION.message());
        } else if (moved == 0) {
            tell(player, nothing.message());
        } else {
            Component message = donated.message(Component.text(viewer.faction().getName()), Component.text(moved), goodName(viewer, good));
            viewer.alliance().notice(WarIcon.CART, message);
            tell(player, message);
        }
    }

    /* Score */

    private void showScore(Player player) {
        Viewer viewer = viewer(player);
        Rhea.DialogBuilder page = page(viewer, viewer.page("war-score"), this::showScore);
        ui.put(page, "rank_heading", tr(viewer, "ranking"));
        ui.put(page, "today_label", tr(viewer, "today"));
        ui.put(page, "total_label", tr(viewer, "total"));
        List<Alliance> ranked = ranked();
        for (int i = 0; i < ranked.size(); i++) {
            rank(viewer, page, i, ranked.get(i), ranked);
            ui.put(page, "rank_today_" + i, Component.text("+" + plugin.getWar().getScore().getTotalScore(ranked.get(i)), SEA));
        }
        plan(viewer, page);
        titles(viewer, page);
        List<WarHistory.Entry> wars = List.copyOf(plugin.getWarHistory().getEntries().descendingSet());
        button(page, "go:history", "history", tr(viewer, "history"), wars.isEmpty() && chronicle(player) == null ? tr(viewer, "no_history") : null, this::showHistory);
        notice(viewer, page, Component.empty());
        page.show(player);
    }

    private void plan(Viewer viewer, Rhea.DialogBuilder page) {
        // The clock times below are those of the server, and a player may sit in another zone
        ui.put(page, "plan_heading", tr(viewer, "timetable_zone", zone(viewer)));
        WarPhase phase = plugin.getCurrentWarPhase();
        List<WarTimetable.Entry> phases = timetable.entries();
        page.icon("plan_icon_0", "clock", COPPER);
        ui.put(page, "plan_name_0", ui.local(viewer.player(), phase.getDisplayName().message()).color(COPPER));
        ui.put(page, "plan_time_0", phases.isEmpty() ? tr(viewer, "now") : tr(viewer, "left", timeLeft(viewer, phases.getFirst())));
        List<WarTimetable.Entry> battles = phases.stream().skip(1).filter(entry -> entry.phase().isInfluencingScoring()).limit(3).toList();
        for (int i = 0; i < battles.size(); i++) {
            WarTimetable.Entry battle = battles.get(i);
            page.icon("plan_icon_" + (i + 1), battle.phase().isOpenCapital() ? "crown" : "weapons", battle.phase().isOpenCapital() ? COPPER : WHITE);
            ui.put(page, "plan_name_" + (i + 1), ui.local(viewer.player(), battle.phase().getDisplayName().message()));
            ui.put(page, "plan_time_" + (i + 1), tr(viewer, "period", day(viewer, battle.start()), clock(battle.start()), clock(battle.end())));
        }
    }

    private Component day(Viewer viewer, ZonedDateTime time) {
        long days = ChronoUnit.DAYS.between(FUtil.getDateTime().toLocalDate(), time.toLocalDate());
        Locale locale = viewer.player().locale().getLanguage().equals("de") ? Locale.GERMAN : Locale.ENGLISH;
        return days == 0 ? tr(viewer, "this_day") : days == 1 ? tr(viewer, "tomorrow") : days < 7 ? Component.text(time.getDayOfWeek().getDisplayName(TextStyle.SHORT_STANDALONE, locale))
                : Component.text(DateTimeFormatter.ofPattern(locale == Locale.GERMAN ? "d.M." : "MMM d", locale).format(time));
    }

    /** The short name of the server's zone as it is today, summer time included. */
    private static Component zone(Viewer viewer) {
        Locale locale = viewer.player().locale().getLanguage().equals("de") ? Locale.GERMAN : Locale.ENGLISH;
        return Component.text(DateTimeFormatter.ofPattern("zzz", locale).format(FUtil.getDateTime()));
    }

    private static Component clock(ZonedDateTime time) {
        return Component.text(DateTimeFormatter.ofPattern("H:mm").format(time));
    }

    private void titles(Viewer viewer, Rhea.DialogBuilder page) {
        ui.put(page, "titles_heading", tr(viewer, "titles"));
        if (viewer.member() == null) return;
        WarCampaign campaign = plugin.getWarCampaign();
        CampaignConfig config = campaign.getConfig();
        for (WarTrack track : WarTrack.values()) {
            int i = track.ordinal(), points = viewer.member().getTrackPoints(track, campaign.getSeason()), next = config.getNextTitlePoints(track, points);
            String title = config.getTitle(track, points), icon = trackIcon(track);
            Component name = ui.name(viewer.player(), Component.translatable("factions.war.track." + track.key()));
            page.icon("title_icon_" + i, icon, title == null ? DIM : COPPER);
            ui.put(page, "title_track_" + i, name);
            ui.put(page, "title_name_" + i, title == null ? tr(viewer, "no_title").color(DIM) : Component.text(title));
            ui.put(page, "title_points_" + i, next < 0 ? tr(viewer, "worth_points", number(points)) : of(points, next));
            page.meter("title_bar_" + i, next <= 0 ? 1 : (double) points / next, SEA);
            RheaTip tip = ui.tip(name).icon(icon, COPPER);
            for (TrackEvent event : TrackEvent.values()) {
                if (event.track() == track) tip.value(tr(viewer, "event_" + event.name().toLowerCase(Locale.ROOT)), Component.text("+" + config.getPoints(event)));
            }
            page.hover("title:" + i, tip);
        }
    }

    static String trackIcon(WarTrack track) {
        return switch (track) {
            case FRONT -> "weapons";
            case LOGISTICS -> "horses";
            case HOMEFRONT -> "home";
            case CRAFT -> "hammer";
        };
    }

    private @Nullable String chronicle(Player player) {
        return plugin.getWarCampaign().getLastChronicle(player.locale().getLanguage().equals("de"));
    }

    private void showHistory(Player player) {
        Viewer viewer = viewer(player);
        List<Component> body = new ArrayList<>();
        String chronicle = chronicle(player);
        if (chronicle != null) {
            body.add(Component.text(chronicle));
        }
        plugin.getWarHistory().getEntries().descendingSet().stream().limit(12).forEach(war -> {
            Component line = Component.text(DateTimeFormatter.ofPattern("d.M.yyyy").format(Instant.ofEpochMilli(war.getEndDate()).atZone(FUtil.ZONE_ID)) + "   ");
            List<Map.Entry<Integer, Double>> scores = war.getAllianceScores().entrySet().stream()
                    .sorted(Map.Entry.<Integer, Double>comparingByValue().reversed()).toList();
            for (int i = 0; i < scores.size(); i++) {
                Alliance alliance = plugin.getAllianceCache().getById(scores.get(i).getKey());
                line = line.append(Component.text(i == 0 ? "" : " · ")).append(alliance == null ? tr(viewer, "unknown") : alliance.getColoredShortName())
                        .append(Component.text(" " + ui.amount(player, scores.get(i).getValue())));
            }
            body.add(line);
        });
        FDialogFactory.showMultiAction(player, tr(viewer, "history"), body, List.of(), this::showHistory);
    }

    /* Alliance */

    private void showAlliance(Player player, int listPage, int selected) {
        Viewer viewer = viewer(player);
        Alliance alliance = viewer.alliance();
        if (alliance == null) {
            open(player);
            return;
        }
        Consumer<Player> reopen = click -> showAlliance(click, listPage, selected);
        Rhea.DialogBuilder page = page(viewer, viewer.page("war-alliance"), reopen);
        WarCampaign campaign = plugin.getWarCampaign();
        CampaignConfig config = campaign.getConfig();
        WarEffort effort = alliance.getWarEffort();
        boolean leading = campaign.isLeading(alliance);
        List<CampaignConfig.Tier> tiers = config.getTiers();
        int tier = campaign.getTier(alliance);
        double progress = effort.getProgressToNext(config, leading);
        ui.put(page, "effort_heading", tr(viewer, "effort"));
        ui.put(page, "effort_next", tier >= tiers.size() ? tr(viewer, "effort_done").color(SEA)
                : tr(viewer, "effort_next", number(percent(progress)), Component.text(tiers.get(tier).name())).color(COPPER));
        int first = Math.clamp(tier - 1, 0, Math.max(0, tiers.size() - STAGES));
        for (int i = 0; i < STAGES && first + i < tiers.size(); i++) {
            int index = first + i;
            CampaignConfig.Tier stage = tiers.get(index);
            boolean reached = index < tier;
            page.icon("stage_icon_" + i, reached ? "check" : index == tier ? "up" : "lock", reached ? SEA : index == tier ? COPPER : DIM);
            ui.put(page, "stage_name_" + i, Component.text(stage.name(), reached || index == tier ? TEXT : DIM));
            ui.put(page, "stage_bonus_" + i, stage.upgradeDiscount() > 0 ? tr(viewer, "bonus_upgrades_short", number(Math.round(stage.upgradeDiscount() * 100)))
                    : tr(viewer, "bonus_chest_short", number(stage.chestCapacity())));
            page.meter("stage_bar_" + i, reached ? 1 : index == tier ? progress : 0, reached ? SEA : COPPER);
            page.hover("stage:" + i, ui.tip(Component.text(stage.name())).icon("flag", COPPER)
                    .value(tr(viewer, "chest"), Component.text("+" + stage.chestCapacity()))
                    .value(tr(viewer, "nodes"), Component.text("+" + Math.round(stage.nodeProduction() * 100) + " %"))
                    .value(tr(viewer, "upgrade_cost"), Component.text("−" + Math.round(stage.upgradeDiscount() * 100) + " %")));
        }

        List<String> goals = List.copyOf(config.getGoals().keySet());
        int chosen = goals.isEmpty() ? 0 : Math.clamp(selected, 0, goals.size() - 1);
        int stageIndex = Math.min(tier, Math.max(0, tiers.size() - 1));
        more(viewer, page, "goals", listPage, goals.size(), GOALS, next -> showAlliance(player, next, next * GOALS));
        for (int i = 0; i < GOALS && listPage * GOALS + i < goals.size(); i++) {
            int index = listPage * GOALS + i;
            Resource good = goalGood(goals.get(index));
            long given = effort.get(goals.get(index)), needed = WarEffort.required(config, config.getGoals().get(goals.get(index)), stageIndex, leading);
            boolean full = given >= needed, marked = viewer.officer() && index == chosen;
            page.icon("goal_icon_" + i, full ? "check" : goodIcon(good), marked ? COPPER : full ? SEA : WHITE);
            ui.put(page, "goal_name_" + i, goodName(viewer, good).color(marked ? COPPER : TEXT));
            ui.put(page, "goal_value_" + i, of(given, needed).color(full ? SEA : TEXT));
            page.meter("goal_bar_" + i, needed <= 0 ? 1 : Math.min(1, (double) given / needed), SEA);
            if (marked) page.meter("goal_mark_" + i, 1, COPPER);
            RheaTip tip = ui.tip(goodName(viewer, good)).icon(goodIcon(good), COPPER).value(tr(viewer, "given"), of(given, needed));
            if (viewer.officer()) {
                tip.value(tr(viewer, "town_stock"), ui.text(player, townStock(viewer.faction(), good)));
                page.action("goal:" + i, click -> showAlliance(click, listPage, index));
            }
            page.hover("goal:" + i, tip);
        }
        if (viewer.officer() && !goals.isEmpty()) {
            Faction faction = viewer.faction();
            String goal = goals.get(chosen);
            Resource good = goalGood(goal);
            int stock = townStock(faction, good), allowed = effort.getTownAllowance(faction.getId(), config.getDailyTownCap());
            donations(viewer, page, goodName(viewer, good), tr(viewer, "allowance", number(allowed), ui.text(player, stock)), Math.min(stock, allowed), (click, amount) -> {
                Viewer now = viewer(click);
                int moved = !now.officer() || now.faction() != faction ? -1 : campaign.donate(faction, now.member(), goal, amount);
                thank(click, now, moved, FMessage.WAR_EFFORT_NOTHING_DONATED, FMessage.WAR_EFFORT_DONATED, good);
                reopen.accept(click);
            });
        } else if (!viewer.officer()) {
            double nodes = 0;
            for (CampaignConfig.Tier stage : tiers.subList(0, Math.min(tier, tiers.size()))) nodes += stage.nodeProduction();
            bonus(viewer, page, 0, "chest", "+" + campaign.getChestCapacityBonus(alliance));
            bonus(viewer, page, 1, "nodes", "+" + Math.round(nodes * 100) + " %");
            bonus(viewer, page, 2, "upgrade_cost", "−" + Math.round(campaign.getUpgradeDiscount(alliance) * 100) + " %");
        }
        realm(viewer, page);
        notice(viewer, page, nodes(viewer, campaign.getHeldNodes(alliance)));
        page.show(player);
    }

    private static @Nullable Resource goalGood(String goal) {
        return goal.equals(CampaignConfig.SUPPLIES) ? null : Resource.getById(goal);
    }

    private void bonus(Viewer viewer, Rhea.DialogBuilder page, int column, String label, String value) {
        ui.put(page, "bonus_label_" + column, tr(viewer, label));
        ui.put(page, "bonus_value_" + column, Component.text(value));
    }

    private Component nodes(Viewer viewer, List<CampaignConfig.NodeType> held) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        held.forEach(node -> counts.merge(node.displayName(), 1, Integer::sum));
        Component list = ui.list(counts.entrySet().stream()
                .<Component>map(node -> Component.text(node.getKey() + (node.getValue() > 1 ? " ×" + node.getValue() : ""))).toList(), 6);
        return tr(viewer, "nodes").color(SOFT).append(Component.text(": ")).append((counts.isEmpty() ? tr(viewer, "none") : list).colorIfAbsent(TEXT));
    }

    private void realm(Viewer viewer, Rhea.DialogBuilder page) {
        EdictService service = plugin.getEdictService();
        Alliance emperor = service.getEmperor();
        ui.put(page, "realm_heading", tr(viewer, "realm"));
        page.icon("realm_icon_0", "crown", emperor == null ? DIM : COPPER);
        ui.put(page, "realm_0", emperor == null ? tr(viewer, "no_emperor").color(DIM) : tr(viewer, "emperor", emperor.getColoredShortName()));
        List<Edict> active = service.getActive();
        for (int i = 0; i < Math.min(2, active.size()); i++) {
            page.icon("realm_icon_" + (i + 1), "scroll", SEA);
            ui.put(page, "realm_" + (i + 1), Component.text(active.get(i).name(german(viewer))));
        }
        if (active.isEmpty()) {
            page.icon("realm_icon_1", "scroll", DIM);
            ui.put(page, "realm_1", tr(viewer, "no_edicts").color(DIM));
        }
        ui.put(page, "realm_button", tr(viewer, "to_edicts"));
        page.action("go:realm", click -> showEdicts(click, 0));
    }

    private static boolean german(Viewer viewer) {
        return viewer.player().locale().getLanguage().equals("de");
    }

    /* Imperial edicts */

    /** Opens the edicts, and the vote on them while it is open. */
    public void showEdicts(@NotNull Player player) {
        showEdicts(player, 0);
    }

    private void showEdicts(Player player, int listPage) {
        Viewer viewer = viewer(player);
        EdictService service = plugin.getEdictService();
        List<Edict> edicts = List.copyOf(plugin.getEdictConfig().getEdicts().values());
        Alliance emperor = service.getEmperor();
        EdictPoll poll = emperor == null || !(emperor.getPolls().get(EdictPoll.NAME) instanceof EdictPoll open) || !open.isOpen() ? null : open;
        int last = Math.max(0, (edicts.size() - 1) / EDICTS), current = Math.clamp(listPage, 0, last);
        Rhea.DialogBuilder page = page(viewer, viewer.page("war-edicts"), click -> showEdicts(click, current));
        page.icon("throne", "crown", emperor == null ? DIM : COPPER);
        ui.put(page, "throne_name", emperor == null ? tr(viewer, "no_emperor") : tr(viewer, "emperor", emperor.getColoredShortName()));
        ui.put(page, "throne_poll", poll == null ? tr(viewer, "no_poll").color(SOFT) : tr(viewer, "poll",
                number(Math.max(0, Math.ceilDiv(poll.getCloseTime() - System.currentTimeMillis(), 3_600_000L))), number(plugin.getEdictConfig().getEdictsPerReign())).color(COPPER));
        for (int i = 0; i < EDICTS && current * EDICTS + i < edicts.size(); i++) edict(viewer, page, i, edicts.get(current * EDICTS + i), poll, current);
        if (last > 0) {
            ui.put(page, "page_number", Component.text((current + 1) + " / " + (last + 1)));
            button(page, "page:prev", "page_prev", Component.text("‹"), current == 0 ? tr(viewer, "first_page") : null, click -> showEdicts(click, current - 1));
            button(page, "page:next", "page_next", Component.text("›"), current == last ? tr(viewer, "last_page") : null, click -> showEdicts(click, current + 1));
        }
        long revenge = Math.round(service.getRevengeDiscount(viewer.alliance()) * 100);
        notice(viewer, page, revenge > 0 ? tr(viewer, "revenge", number(revenge)) : Component.empty());
        page.show(player);
    }

    private void edict(Viewer viewer, Rhea.DialogBuilder page, int slot, Edict edict, @Nullable EdictPoll poll, int listPage) {
        boolean active = plugin.getEdictService().isActive(edict.id());
        Component target = tr(viewer, "target_" + edict.target().name().toLowerCase(Locale.ROOT));
        page.icon("edict_icon_" + slot, edictIcon(edict.effect()), active ? SEA : COPPER);
        ui.put(page, "edict_name_" + slot, Component.text(edict.name(german(viewer))));
        ui.put(page, "edict_effect_" + slot, effect(viewer, edict));
        ui.put(page, "edict_target_" + slot, target);
        page.hover("edict:" + slot, ui.tip(Component.text(edict.name(german(viewer)))).icon("scroll", COPPER)
                .text(Component.text(edict.description(german(viewer)))).value(tr(viewer, "applies_to"), target));
        boolean open = poll != null && !edict.always();
        if (active) ui.put(page, "edict_state_" + slot, tr(viewer, "in_force").color(SEA));
        else if (open) ui.put(page, "edict_state_" + slot, tr(viewer, "votes", number(poll.getVotes(edict.id()))));
        if (!open || viewer.member() == null || !poll.canParticipate(viewer.member())) return;
        boolean voted = poll.getEntries().stream().anyMatch(entry -> entry.getSubject().equals(edict.id()) && entry.containsVote(viewer.member().getUniqueId()));
        ui.put(page, "vote_" + slot, tr(viewer, voted ? "unvote" : "vote").color(COPPER));
        page.action("vote:" + slot, click -> {
            FPlayer voter = plugin.getFPlayerCache().getByPlayer(click);
            if (voter == null || !poll.isOpen() || !poll.canParticipate(voter)) {
                tell(click, FMessage.WAR_EDICT_VOTE_NOT_ALLOWED.message());
            } else {
                tell(click, (poll.toggleVote(voter, edict.id()) ? FMessage.WAR_EDICT_VOTE_SET : FMessage.WAR_EDICT_VOTE_REMOVED).message(edict.name(german(viewer))));
            }
            showEdicts(click, listPage);
        });
    }

    private Component effect(Viewer viewer, Edict edict) {
        String value = edict.effect().isPercent() ? (edict.value() >= 0 ? "+" : "−") + Math.abs(Math.round(edict.value() * 100)) + " %"
                : String.valueOf(Math.round(edict.value()));
        return tr(viewer, "effect_" + edict.effect().name().toLowerCase(Locale.ROOT), Component.text(value));
    }

    static String edictIcon(EdictEffect effect) {
        return switch (effect) {
            case PRODUCTION -> "grain";
            case REGION_TAX -> "coins";
            case UPGRADE_COST -> "hammer";
            case CAPTURE_SCORE -> "weapons";
            case PORTAL_TOLL -> "right";
            case COSMETIC -> "star";
        };
    }
}

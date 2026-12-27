package de.erethon.factions.region.living;

import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.economy.gui.FactionEconomyUi;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.recruitment.BoardPlaces.Board;
import de.erethon.factions.region.LazyChunk;
import de.erethon.factions.region.PvERegion;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionMap;
import de.erethon.factions.region.living.Contract.Task;
import de.erethon.rhea.Rhea;
import de.erethon.rhea.RheaTip;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static de.erethon.factions.region.living.LivingRegions.text;

/** The window with contracts, wanted leaders and the state of the regions. */
public final class LivingUi {

    static final int PER_PAGE = 6;
    private static final int REWARDS = 4;
    private static final int TRAITS = 3;
    private static final TextColor GOLD = TextColor.color(0xF0C878);
    private static final TextColor SOFT = TextColor.color(0xB9C2C2);
    private static final TextColor DIM = TextColor.color(0x7F8B8D);
    private static final TextColor DONE = Threat.CALM.color();
    private static final TextColor CHOSEN = TextColor.color(0xC8323A);
    private static final TextColor TRACK = TextColor.color(0x0B0F11);
    /** Items of other plugins get random values each time, so the window keeps the first one it saw. */
    private static final Map<String, ItemStack> ITEMS = new HashMap<>();

    private LivingUi() {
    }

    private static @Nullable LivingRegions living() {
        return Factions.get().getLivingRegions();
    }

    private static @Nullable Alliance alliance(Player player) {
        FPlayer fPlayer = Factions.get().getFPlayerCache().getByPlayer(player);
        return fPlayer == null ? null : fPlayer.getAlliance();
    }

    private static @Nullable Region region(int id) {
        return Factions.get().getRegionManager().getRegionById(id);
    }

    private static Component tr(Player player, String key, Component... args) {
        return FDialogFactory.localize(player, Component.translatable("factions.rhea.living_" + key, args));
    }

    private static Component local(Player player, Component value) {
        return FDialogFactory.localize(player, value);
    }

    // Contracts

    /** @param board the one the player stands at, or null anywhere else */
    public static void showContracts(@NotNull Player player, @Nullable Board board) {
        showContracts(player, board, null, 0);
    }

    private static void showContracts(Player player, @Nullable Board board, @Nullable String chosen, int wantedPage) {
        LivingRegions living = living();
        if (living == null) return;
        Contracts contracts = living.contracts();
        List<Contract> all = contracts.of(player);
        if (all.isEmpty()) {
            showEmpty(player, board, "living-contracts-empty", "scroll", alliance(player) == null ? "no_alliance" : "no_contracts", clicker -> showContracts(clicker, board, null, 0));
            return;
        }
        Contract contract = all.stream().filter(other -> other.id().equals(chosen)).findFirst()
                .orElseGet(() -> all.stream().filter(other -> !contracts.isDone(player, other)).findFirst().orElse(all.getFirst()));
        int shown = clampPage(wantedPage, all.size());
        boolean done = contracts.isDone(player, contract);
        boolean carrying = contracts.isCarrying(player, contract);
        boolean take = !done && contract.task() == Task.DELIVER && !carrying && board != null && !board.id().equals(contract.board());
        // Letters only lead somewhere once they have been picked up.
        Location place = contracts.destination(contract);
        boolean way = !done && !take && (contract.task() != Task.DELIVER || carrying) && place != null && place.getWorld().equals(player.getWorld());

        Rhea.DialogBuilder page = page(player, take || way ? "living-contracts" : "living-contracts-closed", board,
                clicker -> showContracts(clicker, board, contract.id(), shown));
        for (int i = 0; i < PER_PAGE && shown * PER_PAGE + i < all.size(); i++) row(player, page, i, all.get(shown * PER_PAGE + i), contract, board, shown);
        pager(player, page, shown, all.size(), (clicker, next) -> showContracts(clicker, board, contract.id(), next));
        long finished = all.stream().filter(other -> contracts.isDone(player, other)).count();
        page.slot("done_text", tr(player, "done_count", Component.text(finished), Component.text(all.size())));
        page.meter("done_bar", track((double) finished / all.size(), DONE));

        Region region = region(contract.region());
        page.icon("task_icon", icon(contract.task()), done ? DIM : NamedTextColor.WHITE);
        page.slot("contract_name", Component.text(contract.name().in(player.locale())));
        page.slot("contract_task", local(player, contract.task().displayName()).append(Component.text(region == null ? "" : "  ·  " + region.getName(true), SOFT)));
        page.slot("reason", Component.text(contract.reason().in(player.locale())));
        if (region != null) {
            Threat threat = living.threat(region);
            page.icon("threat_icon", "flame", threat.color());
            page.slot("threat_value", percent(living.threatValue(region)));
            page.slot("threat_label", local(player, threat.displayName()));
            page.meter("threat_bar", track(living.threatValue(region) / Threat.MAXIMUM, threat.color()));
            page.hover("tile:threat", regionTip(player, living, region));
        }
        page.icon("way_icon", "pin", SOFT);
        page.slot("way_value", Component.text(distance(player, place)));
        page.slot("way_label", tr(player, "way_label"));
        if (place != null) page.hover("tile:way", RheaTip.of(tr(player, "way_label")).icon("pin", GOLD).value(tr(player, "place"), Component.text(place.getBlockX() + ", " + place.getBlockZ())));
        page.icon("group_icon", contract.solo() && contract.players() <= 1 ? "user" : "users", SOFT);
        page.slot("group_value", tr(player, contract.players() > 1 ? "group" : contract.solo() ? "solo" : "any", Component.text(contract.players())));
        page.slot("group_label", tr(player, "players"));
        page.icon("time_icon", "clock", SOFT);
        page.slot("time_value", tr(player, "minutes", Component.text(contract.minutes())));
        page.slot("time_label", tr(player, "time"));
        rewards(player, page, contracts.reward(player, contract));

        if (take) {
            page.slot("do", tr(player, "take"));
            page.action("contract:do", clicker -> {
                contracts.takeLetters(clicker, contract);
                showContracts(clicker, board, contract.id(), shown);
            });
        } else if (way) {
            page.slot("do", tr(player, "way"));
            page.action("contract:do", clicker -> {
                // The team may have moved the place since the window was opened.
                Location target = contracts.destination(contract);
                if (target != null) lead(clicker, target, contract.name().in(clicker.locale()));
            });
        } else {
            page.icon("state_icon", done ? "check" : contract.task() == Task.DELIVER ? "mail" : "alert", done ? DONE : GOLD);
            page.slot("state", tr(player, done ? "done" : contract.task() == Task.DELIVER && !carrying ? "fetch" : "elsewhere"));
        }
        page.show(player);
    }

    private static void row(Player player, Rhea.DialogBuilder page, int i, Contract contract, Contract chosen, @Nullable Board board, int shown) {
        LivingRegions living = living();
        boolean done = living.contracts().isDone(player, contract);
        Region region = region(contract.region());
        page.icon("row_icon_" + i, icon(contract.task()), done ? DIM : NamedTextColor.WHITE);
        page.slot("row_name_" + i, Component.text(contract.name().in(player.locale()), done ? DIM : NamedTextColor.WHITE));
        if (region != null) page.slot("row_region_" + i, Component.text(region.getName(true), done ? DIM : living.threat(region).color()));
        if (done) page.icon("row_state_" + i, "check", DONE);
        else {
            page.slot("row_far_" + i, Component.text(distance(player, living.contracts().destination(contract))));
            if (contract.players() > 1) page.icon("row_state_" + i, "users", SOFT);
        }
        if (contract.id().equals(chosen.id())) page.meter("row_mark_" + i, 1, CHOSEN);
        page.action("contract:" + i, clicker -> showContracts(clicker, board, contract.id(), shown));
    }

    private static void rewards(Player player, Rhea.DialogBuilder page, Contracts.Reward reward) {
        page.slot("reward_heading", tr(player, "reward"));
        int next = 0;
        if (reward.xp() > 0) reward(page, next++, "xp", "+" + reward.xp(), tr(player, "xp"));
        if (reward.supplies() > 0) reward(page, next++, "recover", "+" + reward.supplies(), tr(player, "supplies"));
        for (var entry : reward.items().entrySet()) {
            ItemStack item = next < REWARDS ? ITEMS.computeIfAbsent(entry.getKey(), Contracts::item) : null;
            if (item != null) reward(page, next++, "gift", entry.getValue() + "×", itemName(player, entry.getKey(), item));
        }
    }

    private static void reward(Rhea.DialogBuilder page, int i, String icon, String value, Component label) {
        page.icon("reward_icon_" + i, icon, GOLD);
        page.slot("reward_value_" + i, Component.text(value));
        page.slot("reward_label_" + i, label);
    }

    /** The window has to know the letters of a name. Only the client can translate those of Minecraft, unless something registers them. */
    private static Component itemName(Player player, String id, ItemStack item) {
        Component name = local(player, item.effectiveName());
        if (name instanceof TranslatableComponent) {
            Component known = tr(player, "item_" + item.getType().getKey().getKey());
            name = known instanceof TranslatableComponent ? name : known;
        }
        Component readable = FactionEconomyUi.printable(name);
        return id.startsWith("minecraft:") || !id.contains(":") ? readable.hoverEvent(item.asHoverEvent()) : readable;
    }

    // Leaders

    private static void showWanted(Player player, @Nullable Board board, int wantedPage) {
        LivingRegions living = living();
        if (living == null) return;
        List<Leader> leaders = living.leaders().stream().filter(leader -> region(leader.region()) != null)
                .sorted(Comparator.comparing((Leader leader) -> region(leader.region()).getAlliance() != alliance(player)).thenComparingInt(Leader::id)).toList();
        if (leaders.isEmpty()) {
            showEmpty(player, board, "living-wanted-empty", "skull", "no_leaders", clicker -> showWanted(clicker, board, 0));
            return;
        }
        int shown = clampPage(wantedPage, leaders.size());
        Rhea.DialogBuilder page = page(player, "living-wanted", board, clicker -> showWanted(clicker, board, shown));
        for (int i = 0; i < PER_PAGE; i++) {
            int index = shown * PER_PAGE + i;
            if (index < leaders.size()) poster(player, page, i, living, leaders.get(index));
            else page.icon("poster_icon_" + i, "skull", TextColor.color(0x3A464A));
        }
        pager(player, page, shown, leaders.size(), (clicker, next) -> showWanted(clicker, board, next));
        page.show(player);
    }

    private static void poster(Player player, Rhea.DialogBuilder page, int i, LivingRegions living, Leader leader) {
        Region region = region(leader.region());
        Threat threat = living.threat(region);
        Location hideout = hideout(living, leader);
        long days = Math.max(1, living.day() - leader.since() + 1);
        page.icon("poster_icon_" + i, "skull", threat.color());
        page.slot("poster_name_" + i, Component.text(leader.fullName(player.locale())));
        page.slot("poster_theme_" + i, enemies(player, living.config().themes().get(leader.theme()), region));
        page.icon("poster_pin_" + i, "pin", color(region));
        page.slot("poster_region_" + i, Component.text(region.getName(true)));
        page.slot("poster_far_" + i, Component.text(distance(player, hideout)));
        RheaTip tip = RheaTip.of(Component.text(leader.fullName(player.locale()))).icon("skull", threat.color());
        for (int j = 0; j < Math.min(TRAITS, leader.traits().size()); j++) {
            LeaderTrait trait = leader.traits().get(j);
            page.icon("trait_icon_" + i + "_" + j, icon(trait), NamedTextColor.WHITE);
            page.slot("trait_name_" + i + "_" + j, tr(player, "trait_" + trait.id()));
            tip.text(local(player, trait.displayName()));
        }
        fact(player, page, tip, i, "days", "calendar", days);
        fact(player, page, tip, i, "moves", "flag", leader.moves() + 1);
        fact(player, page, tip, i, "held", "shield", leader.held());
        page.hover("leader:" + i, tip);
        if (hideout != null) page.action("leader:" + i, clicker -> lead(clicker, hideout, leader.fullName(clicker.locale())));
    }

    private static void fact(Player player, Rhea.DialogBuilder page, RheaTip tip, int i, String fact, String icon, long value) {
        page.icon(fact + "_icon_" + i, icon, SOFT);
        page.slot(fact + "_" + i, Component.text(value));
        tip.value(tr(player, fact), Component.text(value));
    }

    // Regions

    private static void showRegions(Player player, @Nullable Board board, int wantedPage) {
        LivingRegions living = living();
        if (living == null) return;
        Alliance own = alliance(player);
        List<Region> regions = living.activeRegions().stream()
                .sorted(Comparator.comparing((Region region) -> region.getAlliance() != own).thenComparing(Comparator.comparingDouble(living::threatValue).reversed())).toList();
        if (regions.isEmpty()) {
            showEmpty(player, board, "living-regions-empty", "map", "no_regions", clicker -> showRegions(clicker, board, 0));
            return;
        }
        int shown = clampPage(wantedPage, regions.size());
        Rhea.DialogBuilder page = page(player, "living-regions", board, clicker -> showRegions(clicker, board, shown));
        for (int i = 0; i < PER_PAGE && shown * PER_PAGE + i < regions.size(); i++) card(player, page, i, living, regions.get(shown * PER_PAGE + i), own);
        pager(player, page, shown, regions.size(), (clicker, next) -> showRegions(clicker, board, next));
        page.show(player);
    }

    private static void card(Player player, Rhea.DialogBuilder page, int i, LivingRegions living, Region region, @Nullable Alliance own) {
        Threat threat = living.threat(region);
        double value = living.threatValue(region);
        page.icon("region_flag_" + i, "flag", color(region));
        page.slot("region_name_" + i, Component.text(region.getName(true)));
        page.slot("region_sub_" + i, enemies(player, living.theme(region), region));
        page.slot("region_threat_" + i, local(player, threat.displayName()).append(Component.text(" ")).append(percent(value).color(threat.color())));
        page.slot("region_standing_" + i, local(player, standing(living, region, own)));
        page.meter("region_bar_" + i, track(value / Threat.MAXIMUM, threat.color()));
        Leader leader = living.leaderIn(region.getId());
        if (leader != null) {
            page.icon("region_skull_" + i, "skull", Threat.OCCUPIED.color());
            page.slot("region_leader_" + i, Component.text(leader.fullName(player.locale())));
        }
        long open = openContracts(player, living, region);
        if (open > 0) {
            page.icon("region_scroll_" + i, "scroll", GOLD);
            page.slot("region_open_" + i, Component.text(open));
        }
        Location target = target(player, living, region);
        page.slot("region_far_" + i, Component.text(distance(player, target)));
        page.hover("region:" + i, regionTip(player, living, region));
        if (target != null) page.action("region:" + i, clicker -> lead(clicker, target, region.getName(true)));
    }

    /** How many contracts a player still has to do in a region. */
    public static long openContracts(@NotNull Player player, @NotNull LivingRegions living, @NotNull Region region) {
        return living.contracts().of(player).stream().filter(contract -> contract.region() == region.getId() && !living.contracts().isDone(player, contract)).count();
    }

    public static @NotNull Component standing(@NotNull LivingRegions living, @NotNull Region region, @Nullable Alliance alliance) {
        Influence.Standing standing = region instanceof PvERegion pve ? living.standing(pve, alliance) : Influence.Standing.STRANGER;
        return text("standing." + standing.name().toLowerCase(Locale.ROOT));
    }

    private static RheaTip regionTip(Player player, LivingRegions living, Region region) {
        Threat threat = living.threat(region);
        double value = living.threatValue(region);
        RheaTip tip = RheaTip.of(Component.text(region.getName(true))).icon("flame", threat.color());
        tip.value(tr(player, "threat"), local(player, threat.displayName()));
        tip.meter(value / Threat.MAXIMUM, threat.color());
        Theme theme = living.theme(region);
        if (theme != null) tip.value(tr(player, "enemies"), Component.text(theme.name().in(player.locale())));
        if (region instanceof PvERegion pve) {
            pve.getAllAllianceInfluences().entrySet().stream().sorted(Map.Entry.<Alliance, Double>comparingByValue().reversed())
                    .forEach(share -> tip.value(Component.text(share.getKey().getName().replace('_', ' '), share.getKey().getColor()), percent(share.getValue())));
        }
        return tip;
    }

    // What the pages share

    private static Rhea.DialogBuilder page(Player player, String id, @Nullable Board board, java.util.function.Consumer<Player> refresh) {
        Alliance alliance = alliance(player);
        Component subtitle = alliance == null ? Component.empty() : Component.text(alliance.getName().replace('_', ' '));
        return FactionEconomyUi.get().livingPage(player, id, subtitle, refresh)
                .action("go:contracts", clicker -> showContracts(clicker, board, null, 0))
                .action("go:wanted", clicker -> showWanted(clicker, board, 0))
                .action("go:regions", clicker -> showRegions(clicker, board, 0));
    }

    private static void showEmpty(Player player, @Nullable Board board, String id, String icon, String label, java.util.function.Consumer<Player> refresh) {
        page(player, id, board, refresh).icon("empty_icon", icon, DIM).slot("empty_text", tr(player, label)).show(player);
    }

    static int clampPage(int page, int size) {
        return Math.clamp(page, 0, Math.max(0, (size - 1) / PER_PAGE));
    }

    private static void pager(Player player, Rhea.DialogBuilder page, int shown, int size, java.util.function.BiConsumer<Player, Integer> open) {
        int last = clampPage(Integer.MAX_VALUE, size);
        if (last == 0) return;
        page.slot("page_number", Component.text(shown + 1 + "/" + (last + 1)));
        if (shown > 0) page.slot("page_prev", Component.text("‹")).action("page:prev", clicker -> open.accept(clicker, shown - 1));
        if (shown < last) page.slot("page_next", Component.text("›")).action("page:next", clicker -> open.accept(clicker, shown + 1));
    }

    private static List<Rhea.Span> track(double fraction, TextColor color) {
        return List.of(new Rhea.Span(0, 1, TRACK), new Rhea.Span(0, Math.clamp(fraction, 0, 1), color));
    }

    private static Component percent(double value) {
        return Component.text(Math.round(value) + " %");
    }

    private static TextColor color(Region region) {
        return region.getAlliance() == null ? SOFT : region.getAlliance().getColor();
    }

    private static Component enemies(Player player, @Nullable Theme theme, Region region) {
        List<String> parts = new ArrayList<>();
        if (theme != null) parts.add(theme.name().in(player.locale()));
        if (region instanceof PvERegion pve && pve.getLowerLevelBound() > 0 && pve.getUpperLevelBound() > 0) {
            parts.add("Level " + pve.getLowerLevelBound() + "–" + pve.getUpperLevelBound());
        }
        return Component.text(String.join("  ·  ", parts));
    }

    static @NotNull String icon(@NotNull Task task) {
        return switch (task) {
            case HUNT -> "swords";
            case ESCORT -> "escort";
            case RESCUE -> "rescue";
            case SCOUT -> "eye";
            case REPAIR -> "hammer";
            case RECOVER -> "recover";
            case DEFEND -> "shield";
            case DELIVER -> "mail";
        };
    }

    static @NotNull String icon(@NotNull LeaderTrait trait) {
        return switch (trait) {
            case ARMORED -> "shield";
            case BRUTAL -> "axe";
            case SWIFT -> "wind";
            case CALLS_ARCHERS -> "bow";
            case FLEES_ONCE -> "run";
        };
    }

    private static String distance(Player player, @Nullable Location place) {
        if (place == null || !player.getWorld().equals(place.getWorld())) return "–";
        double blocks = Math.hypot(place.getX() - player.getX(), place.getZ() - player.getZ());
        return NumberFormat.getIntegerInstance(player.locale()).format(Math.round(blocks)) + " m";
    }

    // The way

    private static @Nullable Location hideout(LivingRegions living, @Nullable Leader leader) {
        SiteStore.Site site = leader == null ? null : living.hideout(leader);
        World world = site == null ? null : Bukkit.getWorld(site.world());
        return world == null ? null : new Location(world, site.x(), site.y(), site.z());
    }

    /** Where there is something to do in a region: an open contract, else the leader, else its middle. */
    private static @Nullable Location target(Player player, LivingRegions living, Region region) {
        Location contract = living.contracts().of(player).stream()
                .filter(other -> other.region() == region.getId() && other.task() != Task.DELIVER && !living.contracts().isDone(player, other))
                .map(living.contracts()::destination).filter(place -> place != null && place.getWorld().equals(player.getWorld()))
                .min(Comparator.comparingDouble(place -> place.distanceSquared(player.getLocation()))).orElse(null);
        if (contract != null) return contract;
        Location hideout = hideout(living, living.leaderIn(region.getId()));
        return hideout != null ? hideout : middle(region);
    }

    /** The chunk of the region that is closest to its middle, so that the way does not end next to it. */
    private static @Nullable Location middle(Region region) {
        double x = region.getChunks().stream().mapToInt(LazyChunk::getX).average().orElse(0);
        double z = region.getChunks().stream().mapToInt(LazyChunk::getZ).average().orElse(0);
        return region.getChunks().stream().min(Comparator.comparingDouble(chunk -> Math.hypot(chunk.getX() - x, chunk.getZ() - z)))
                .map(chunk -> new Location(region.getWorld(), chunk.getX() * 16 + 8, 64, chunk.getZ() * 16 + 8)).orElse(null);
    }

    private static void lead(Player player, Location place, String name) {
        RegionMap map = Bukkit.getServicesManager().load(RegionMap.class);
        if (place.getWorld().equals(player.getWorld()) && map != null && map.navigate(player, place.getBlockX(), place.getBlockZ(), Component.text(name))) {
            player.closeDialog();
            return;
        }
        LivingRegions.tell(List.of(player), "contract.noWay", Component.text(place.getBlockX() + ", " + place.getBlockZ()));
    }
}

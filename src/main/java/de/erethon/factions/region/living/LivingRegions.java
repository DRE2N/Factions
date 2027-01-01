package de.erethon.factions.region.living;

import de.erethon.aergia.Aergia;
import de.erethon.aergia.scoreboard.ScoreboardLines;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.CapitalRegion;
import de.erethon.factions.region.PvERegion;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionCache;
import de.erethon.factions.region.RegionMode;
import de.erethon.factions.region.RoadMap;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.region.living.SiteStore.Site;
import de.erethon.factions.region.living.SiteStore.Status;
import de.erethon.factions.util.FLogger;
import de.erethon.factions.util.FUtil;
import de.erethon.factions.war.entities.caravans.CaravanRoute;
import de.erethon.factions.war.landsturm.Mercenaries;
import de.erethon.questsxl.QuestsXL;
import de.erethon.questsxl.event.QEventRunEndEvent;
import de.erethon.questsxl.livingworld.incident.IncidentManager;
import de.erethon.questsxl.livingworld.incident.IncidentManager.OfferedSite;
import de.erethon.questsxl.livingworld.incident.IncidentManager.RegionalRecipe;
import de.erethon.questsxl.livingworld.incident.RegionalRules;
import de.erethon.questsxl.location.NamedLocation;
import de.erethon.questsxl.player.QPlayer;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Keeps the regions that nobody can claim in motion: enemies take them over bit by bit, leaders move between them, and
 * players of all alliances push them back. It starts the incidents of QuestsXL at places in the regions.
 */
public final class LivingRegions implements Listener {

    private static final int INCIDENT_TICKS = 100;
    private static final int STATE_TICKS = 1200;
    private static final double CALM_DOWN_PER_HOUR = 2;
    private static final int SITE_DISTANCE = 72;
    private static final int[] RINGS = {7, 12, 18, 26, 36, 46};
    private static final int RING_POINTS = 8;
    /** Of this many points next to each other, the most open one is used. */
    private static final int POINT_CHOICES = 4;
    private static final int UNKNOWN_CLUTTER = 1000;
    private static final int MAX_SLOPE = 6;
    private static final long FAILED_START_MILLIS = 30_000;

    /** What is going on in a region. */
    static final class State {
        private double threat;
        private String theme;
        private boolean active;
    }

    private record Running(int region, int site, @NotNull RegionalRecipe recipe, int leader) {
    }

    private final Factions plugin;
    private final File stateFile;
    private final SiteStore sites;
    private final Contracts contracts;
    private final Map<Integer, State> states = new TreeMap<>();
    private final Map<Integer, Leader> leaders = new TreeMap<>();
    private final Map<String, Running> running = new LinkedHashMap<>();
    private final Map<Integer, Long> siteReadyAt = new HashMap<>();
    private final Map<Integer, Long> siteUsedAt = new HashMap<>();
    /** Places where a leader was fought last and won. Something else gets its turn there first. */
    private final Set<Integer> leaderHeld = new HashSet<>();
    private final Random random = new Random();
    private final List<BukkitTask> tasks = new ArrayList<>();
    private LivingConfig config;
    private long day;
    private int minutes;
    private int nextLeader = 1;
    private int finaleLeader;
    private boolean scanning;
    private ScoreboardLines sidebar;

    public LivingRegions(@NotNull Factions plugin, @NotNull LivingConfig config) {
        this.plugin = plugin;
        this.config = config;
        File folder = new File(plugin.getDataFolder(), "living");
        folder.mkdirs();
        this.stateFile = new File(folder, "state.yml");
        this.sites = new SiteStore(new File(folder, "sites.yml"));
        this.contracts = new Contracts(this, new File(folder, "contracts.yml"));
        load();
    }

    public void start() {
        tasks.add(Bukkit.getScheduler().runTaskTimer(plugin, this::startIncidents, INCIDENT_TICKS, INCIDENT_TICKS));
        tasks.add(Bukkit.getScheduler().runTaskTimer(plugin, this::minute, 200, STATE_TICKS));
        contracts.boards().start();
        if (Bukkit.getPluginManager().isPluginEnabled("Aergia")) {
            sidebar = new LivingSidebar(this);
            Aergia.inst().getEScoreboard().addScores(sidebar);
        }
    }

    public void shutdown() {
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        contracts.boards().shutdown();
        if (sidebar != null && Bukkit.getPluginManager().isPluginEnabled("Aergia")) Aergia.inst().getEScoreboard().removeScores(sidebar);
        sidebar = null;
        save();
    }

    public void apply(@NotNull LivingConfig config) {
        this.config = config;
        for (State state : states.values()) {
            if (state.theme != null && !config.themes().containsKey(state.theme)) state.theme = null;
        }
        leaders.values().removeIf(leader -> !config.themes().containsKey(leader.theme()));
    }

    public @NotNull LivingConfig config() {
        return config;
    }

    public @NotNull SiteStore sites() {
        return sites;
    }

    public @NotNull Contracts contracts() {
        return contracts;
    }

    @NotNull Factions plugin() {
        return plugin;
    }

    long day() {
        return day;
    }

    // State of the regions

    public boolean isActive(@Nullable Region region) {
        State state = region == null || !config.enabled() ? null : states.get(region.getId());
        // Whoever owns land does not share it with the enemies of the region
        return state != null && state.active && !region.isOwned();
    }

    public double threatValue(@NotNull Region region) {
        State state = states.get(region.getId());
        return state == null ? 0 : state.threat;
    }

    public @NotNull Threat threat(@NotNull Region region) {
        return Threat.of(threatValue(region));
    }

    public @Nullable Theme theme(@NotNull Region region) {
        State state = states.get(region.getId());
        return state == null || state.theme == null ? null : config.themes().get(state.theme);
    }

    public @NotNull List<Region> activeRegions() {
        if (!config.enabled()) return List.of();
        return states.entrySet().stream().filter(entry -> entry.getValue().active).map(entry -> plugin.getRegionManager().getRegionById(entry.getKey()))
                .filter(region -> region != null && !region.isOwned()).toList();
    }

    public @NotNull Collection<Leader> leaders() {
        return leaders.values();
    }

    public @Nullable Leader leaderIn(int region) {
        return leaders.values().stream().filter(leader -> leader.region() == region).findFirst().orElse(null);
    }

    public @NotNull Influence.Standing standing(@NotNull PvERegion region, @Nullable Alliance alliance) {
        return Influence.standing(region.getAllAllianceInfluences(), alliance, config.influence());
    }

    /** How much of the natural spawns in a region should be its enemies, from 0 to 1. */
    public double enemyShare(@NotNull Region region) {
        if (!isActive(region)) return 0;
        return switch (threat(region)) {
            case CALM -> 0;
            case UNEASY -> 0.2;
            case THREATENED -> 0.45;
            case OCCUPIED -> 0.75;
        };
    }

    /** A mob of the enemies in a region, for natural spawns. */
    public @Nullable String enemy(@NotNull Region region) {
        Theme theme = theme(region);
        if (theme == null) return null;
        return random.nextInt(3) == 0 ? theme.archer(random) : theme.enemy(random);
    }

    public void setThreat(@NotNull Region region, double value) {
        state(region).threat = Math.clamp(value, 0, Threat.MAXIMUM);
    }

    private void changeThreat(@NotNull Region region, double amount) {
        if (isActive(region)) setThreat(region, threatValue(region) + amount);
    }

    private State state(Region region) {
        State state = states.computeIfAbsent(region.getId(), id -> new State());
        if (state.theme == null) state.theme = config.themeFor(middleLevel(region), region.getId() * 31L + day / 14).id();
        return state;
    }

    private static int middleLevel(Region region) {
        return region instanceof PvERegion pve && pve.getLowerLevelBound() > 0 ? (pve.getLowerLevelBound() + Math.max(pve.getLowerLevelBound(), pve.getUpperLevelBound())) / 2 : 1;
    }

    /** Whether a region can take part at all. Where players fight each other, and where factions can settle, nothing happens. */
    public static boolean isSuitable(@Nullable Region region) {
        return region instanceof PvERegion pve && pve.getMode() == RegionMode.PVE && pve.getAlliance() != null && pve.getLowerLevelBound() > 0;
    }

    // Time

    private void minute() {
        if (!config.enabled()) return;
        leaveUnsuitable();
        long today = LocalDate.now(FUtil.ZONE_ID).toEpochDay();
        if (day != today) {
            boolean first = day == 0;
            day = today;
            newDay(first);
        } else if (states.values().stream().noneMatch(state -> state.active) && sites.all().stream().anyMatch(site -> site.status() == Status.ACCEPTED)) {
            newDay(true);
        } else if (contracts.isBlank()) {
            contracts.write();
            save();
        }
        contracts.updateHotspot();
        // Nothing gets worse while nobody could do anything about it.
        if (!Bukkit.getOnlinePlayers().isEmpty()) passMinute();
        if (++minutes % 60 == 0) settleInfluence();
        if (minutes % 5 == 0) save();
    }

    /** A region can become land for factions during the day. Its leader and its contracts go then, as nobody could reach them anymore. */
    private void leaveUnsuitable() {
        boolean left = false;
        for (Map.Entry<Integer, State> entry : states.entrySet()) {
            Region region = entry.getValue().active ? plugin.getRegionManager().getRegionById(entry.getKey()) : null;
            if (region == null || isSuitable(region)) continue;
            entry.getValue().active = false;
            Leader leader = leaderIn(region.getId());
            if (leader != null) leaders.remove(leader.id());
            contracts.regionGone(region.getId());
            left = true;
        }
        if (!left) return;
        contracts.boards().update();
        save();
    }

    private void passMinute() {
        LivingConfig.ThreatRules rules = config.threat();
        for (Region region : activeRegions()) {
            long occupied = region.getAdjacentRegions().stream().filter(other -> isActive(other) && threat(other) == Threat.OCCUPIED).count();
            double rise = rules.risePerHour() + occupied * rules.occupiedNeighbour() + (leaderIn(region.getId()) == null ? 0 : rules.leader());
            changeThreat(region, rise / 60);
        }
        states.values().forEach(state -> {
            if (!state.active) state.threat = Math.max(0, state.threat - CALM_DOWN_PER_HOUR / 60);
        });
    }

    private void settleInfluence() {
        for (RegionCache cache : plugin.getRegionManager()) {
            for (Region region : cache) {
                if (region instanceof PvERegion pve && pve.getAlliance() != null) {
                    Influence.settle(pve.getAllAllianceInfluences(), pve.getAlliance(), config.influence().homeShare(), config.influence().driftPerDay() / 24);
                }
            }
        }
    }

    /** Picks the active regions, moves the leaders and writes new contracts. */
    public void newDay(boolean first) {
        chooseRegions(first);
        moveLeaders();
        for (Region region : activeRegions()) {
            if (threat(region).ordinal() >= Threat.THREATENED.ordinal()) tryNewLeader(region);
        }
        if (!first) paySupplies();
        contracts.write();
        save();
    }

    private void chooseRegions(boolean first) {
        Map<Alliance, List<PvERegion>> candidates = new LinkedHashMap<>();
        for (RegionCache cache : plugin.getRegionManager()) {
            for (Region region : cache) {
                if (isSuitable(region) && !sites.accepted(region.getId()).isEmpty()) candidates.computeIfAbsent(region.getAlliance(), alliance -> new ArrayList<>()).add((PvERegion) region);
            }
        }
        int target = config.active().target(Bukkit.getOnlinePlayers().size());
        Set<Integer> chosen = new HashSet<>();
        Random luck = new Random(day * 7919);
        for (List<PvERegion> regions : candidates.values()) {
            Map<PvERegion, Double> scores = new LinkedHashMap<>();
            for (PvERegion region : regions) {
                State state = states.get(region.getId());
                double score = luck.nextDouble() * 1.5 + threatValue(region) / 50 + (state != null && state.active ? 1 : 0) + (leaderIn(region.getId()) != null ? 3 : 0);
                if (region.getAdjacentRegions().stream().anyMatch(WarRegion.class::isInstance)) score += 1;
                if (region.getAdjacentRegions().stream().anyMatch(other -> other.isOwned() || other instanceof CapitalRegion)) score += 1.5;
                scores.put(region, score);
            }
            Map<LivingConfig.Band, Integer> bands = new HashMap<>();
            for (int i = 0; i < target && !scores.isEmpty(); i++) {
                PvERegion best = scores.entrySet().stream().max(Comparator.comparingDouble(entry -> entry.getValue()
                        - 1.5 * bands.getOrDefault(config.contracts().band(middleLevel(entry.getKey())), 0))).orElseThrow().getKey();
                scores.remove(best);
                bands.merge(config.contracts().band(middleLevel(best)), 1, Integer::sum);
                chosen.add(best.getId());
            }
        }
        for (int id : chosen) {
            Region region = plugin.getRegionManager().getRegionById(id);
            State state = state(region);
            if (!state.active) {
                state.active = true;
                // The very first day should have something to do already.
                state.threat = Math.max(state.threat, first ? 20 + luck.nextInt(45) : 15 + luck.nextInt(20));
            }
        }
        states.forEach((id, state) -> {
            if (!chosen.contains(id)) state.active = false;
        });
        states.values().removeIf(state -> !state.active && state.threat <= 0);
    }

    /** An alliance that dominates a region of another one gets something out of it. */
    private void paySupplies() {
        int supplies = config.influence().dominantSupplies();
        if (supplies <= 0) return;
        for (Alliance alliance : plugin.getAllianceCache()) {
            long regions = states.keySet().stream().map(plugin.getRegionManager()::getRegionById)
                    .filter(region -> region instanceof PvERegion pve && pve.getAlliance() != alliance && standing(pve, alliance) == Influence.Standing.DOMINANT).count();
            if (regions > 0 && alliance.getWarChest().add(null, (int) (supplies * regions)) > 0) alliance.saveData();
        }
    }

    // Leaders

    /** The place where a leader can always be found, or null if there is none in the region. */
    public @Nullable Site hideout(@NotNull Leader leader) {
        List<Site> places = sites.accepted(leader.region());
        return places.isEmpty() ? null : places.get(Math.floorMod(leader.id() * 31 + leader.moves(), places.size()));
    }

    private boolean isHideout(@Nullable Leader leader, Site site) {
        Site hideout = leader == null ? null : hideout(leader);
        return hideout != null && hideout.id() == site.id();
    }

    boolean isLeaderRecipe(@NotNull String id) {
        return recipes().stream().anyMatch(recipe -> recipe.rules().leader() && recipe.id().equals(id));
    }

    public @Nullable Leader tryNewLeader(@NotNull Region region) {
        if (leaderIn(region.getId()) != null || random.nextDouble() >= config.leaders().chance()) return null;
        long here = leaders.values().stream().map(leader -> plugin.getRegionManager().getRegionById(leader.region()))
                .filter(other -> other != null && other.getAlliance() == region.getAlliance()).count();
        return here >= config.leaders().maximumPerAlliance() ? null : newLeader(region);
    }

    public @NotNull Leader newLeader(@NotNull Region region) {
        Leader old = leaderIn(region.getId());
        if (old != null) leaders.remove(old.id());
        state(region);
        Theme theme = java.util.Objects.requireNonNull(theme(region));
        Set<String> used = new HashSet<>(leaders.values().stream().map(Leader::name).toList());
        Leader leader = Leader.create(nextLeader++, theme, region.getId(), day, random);
        for (int i = 0; i < 10 && used.contains(leader.name()); i++) leader = Leader.create(leader.id(), theme, region.getId(), day, random);
        leaders.put(leader.id(), leader);
        // Whatever happened there before is no reason to wait for someone new.
        Site hideout = hideout(leader);
        if (hideout != null) {
            siteReadyAt.remove(hideout.id());
            leaderHeld.remove(hideout.id());
        }
        return leader;
    }

    private void moveLeaders() {
        for (Leader leader : List.copyOf(leaders.values())) {
            Region region = plugin.getRegionManager().getRegionById(leader.region());
            if (region == null) {
                leaders.remove(leader.id());
                continue;
            }
            if (day - leader.arrived() < config.leaders().moveDays()) continue;
            if (leader.moves() >= config.leaders().finaleAfterMoves()) {
                // One who came this far stays and has to be driven out.
                tryFinale(leader, region);
                continue;
            }
            List<Region> free = activeRegions().stream().filter(other -> other != region && leaderIn(other.getId()) == null).toList();
            List<Region> near = free.stream().filter(other -> other.isAdjacentRegion(region)).toList();
            List<Region> same = free.stream().filter(other -> other.getAlliance() == region.getAlliance()).toList();
            List<Region> options = !near.isEmpty() ? near : !same.isEmpty() ? same : free;
            if (options.isEmpty()) continue;
            Region next = options.get(random.nextInt(options.size()));
            leader.moveTo(next.getId(), day);
            // The followers come along.
            State state = state(next);
            state.theme = leader.theme();
            changeThreat(next, 15);
        }
    }

    private void tryFinale(Leader leader, Region region) {
        String event = config.leaders().finaleEvent();
        if (event.isBlank() || finaleLeader != 0 || threat(region) != Threat.OCCUPIED || Bukkit.getOnlinePlayers().isEmpty()) return;
        if (QuestsXL.get().getEventManager().chains().startScheduled(event)) finaleLeader = leader.id();
        else FLogger.WAR.log("The event " + event + " of the leader " + leader.name() + " could not start.");
    }

    private void defeat(Leader leader, Region region) {
        leaders.remove(leader.id());
        changeThreat(region, -config.threat().leaderDefeated());
        contracts.leaderGone(region.getId());
    }

    // Incidents

    private static IncidentManager incidents() {
        return QuestsXL.get().getEventManager().getIncidentManager();
    }

    @NotNull List<RegionalRecipe> recipes() {
        return incidents().regionalRecipes();
    }

    private void startIncidents() {
        if (!config.enabled()) return;
        long now = System.currentTimeMillis();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!canTakePart(player)) continue;
            Region region = plugin.getRegionManager().getRegionByLocation(player.getLocation());
            if (!isActive(region) || !isSuitable(region)) continue;
            Site site = nearest(player.getLocation(), region, config.incidents().radius());
            if (site == null || running.values().stream().anyMatch(other -> other.site() == site.id())
                    || running.values().stream().filter(other -> other.region() == region.getId()).count() >= config.incidents().perRegion()) continue;
            if (siteReadyAt.getOrDefault(site.id(), 0L) > now) continue;
            contracts.join(player, site.id());
            if (contracts.opensIn(site.id()) > 0) continue;
            Contract contract = contracts.openAt(player, site.id());
            RegionalRecipe recipe = null;
            if (isHideout(leaderIn(region.getId()), site) && (contract == null || !leaderHeld.contains(site.id()))) recipe = leaderRecipe(player, region, site);
            if (recipe == null && contract != null) {
                recipe = recipes().stream().filter(other -> other.id().equals(contract.recipe())).findFirst().orElse(null);
                if (recipe != null && recipe.rules().leader() && leaderIn(region.getId()) == null) recipe = null;
            }
            boolean rested = now - siteUsedAt.getOrDefault(site.id(), 0L) >= TimeUnit.MINUTES.toMillis(config.incidents().cooldownMinutes());
            if (recipe == null && rested && random.nextDouble() < config.incidents().chance()) recipe = choose(player, region, site);
            if (recipe != null) start(recipe, region, site);
        }
    }

    /** The fight against the leader of a region. */
    private @Nullable RegionalRecipe leaderRecipe(Player player, Region region, Site site) {
        Theme theme = theme(region);
        if (theme == null) return null;
        boolean foreign = plugin.getFPlayerCache().getByPlayer(player).getAlliance() != region.getAlliance();
        int players = nearby(site, config.incidents().radius()).size();
        return recipes().stream().filter(recipe -> recipe.rules().leader() && recipe.rules().group().players() <= players && fitsSite(recipe, site)
                && recipe.rules().fits(threat(region).ordinal(), foreign, theme.id(), true)).findFirst().orElse(null);
    }

    /** Something for a place. Leaders are not part of it, since they wait at their own. */
    private @Nullable RegionalRecipe choose(Player player, Region region, Site site) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        Theme theme = theme(region);
        if (theme == null || fPlayer.getAlliance() == null) return null;
        boolean foreign = fPlayer.getAlliance() != region.getAlliance();
        int players = nearby(site, config.incidents().radius()).size();
        List<RegionalRecipe> fitting = recipes().stream().filter(recipe -> recipe.rules().group().players() <= players && fitsSite(recipe, site)
                && recipe.rules().fits(threat(region).ordinal(), foreign, theme.id(), false)).toList();
        int total = fitting.stream().mapToInt(recipe -> recipe.rules().weight()).sum();
        if (total <= 0) return null;
        int pick = random.nextInt(total);
        for (RegionalRecipe recipe : fitting) {
            pick -= recipe.rules().weight();
            if (pick < 0) return recipe;
        }
        return null;
    }

    static boolean fitsSite(@NotNull RegionalRecipe recipe, @NotNull Site site) {
        return tags(site).containsAll(recipe.centerTags());
    }

    private static Set<String> tags(Site site) {
        return Set.of("site", site.kind().name().toLowerCase(Locale.ROOT));
    }

    /** Whether this player can start something and be asked to fight. */
    private static boolean canTakePart(Player player) {
        if (!isPlaying(player)) return false;
        QPlayer character = QuestsXL.get().getDatabaseManager().getCurrentPlayer(player);
        return character != null && character.isDataLoaded() && !character.isClosed();
    }

    static boolean isPlaying(@NotNull Player player) {
        return player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE;
    }

    boolean isBusy(int site) {
        return running.values().stream().anyMatch(run -> run.site() == site);
    }

    /** How long nothing starts at a place, in milliseconds. */
    long restOf(int site) {
        return Math.max(0, siteReadyAt.getOrDefault(site, 0L) - System.currentTimeMillis());
    }

    public @Nullable Site nearest(@NotNull Location location, @NotNull Region region, int radius) {
        return sites.accepted(region.getId()).stream().filter(site -> site.world().equals(location.getWorld().getName()) && distance(site, location) <= radius)
                .min(Comparator.comparingDouble(site -> distance(site, location))).orElse(null);
    }

    private static double distance(Site site, Location location) {
        return Math.hypot(site.x() + 0.5 - location.getX(), site.z() + 0.5 - location.getZ());
    }

    private static List<Player> nearby(Site site, int radius) {
        World world = Bukkit.getWorld(site.world());
        return world == null ? List.of() : world.getPlayers().stream().filter(player -> distance(site, player.getLocation()) <= radius && canTakePart(player)).toList();
    }

    /** Starts a recipe at a place. Returns whether it worked. */
    public boolean start(@NotNull RegionalRecipe recipe, @NotNull Region region, @NotNull Site site) {
        World world = Bukkit.getWorld(site.world());
        Theme theme = theme(region);
        if (world == null || theme == null || !world.isChunkLoaded(site.x() >> 4, site.z() >> 4)) return false;
        long now = System.currentTimeMillis();
        SiteFinder.Terrain terrain = new RegionTerrain.Live(world);
        if (!SiteFinder.isUsable(terrain, site.x(), site.z())) {
            // The map changed or someone built here. The team has another look at it.
            sites.replace(site.with(Status.PROPOSED));
            sites.save();
            plugin.getLogger().info("Site " + site.id() + " in " + region.getName() + " does not fit any more and needs a review.");
            return false;
        }
        Site grounded = site.at(terrain.height(site.x(), site.z()));
        if (grounded.y() != site.y()) sites.replace(grounded);
        Leader leader = leaderIn(region.getId());
        String event = null;
        try {
            event = incidents().startRegional(recipe.id(), places(world, region, grounded), centerId(grounded), variables(recipe, region, grounded, theme, leader));
        } catch (RuntimeException e) {
            plugin.getLogger().warning("The incident " + recipe.id() + " could not start at site " + site.id() + " in " + region.getName() + ": " + e.getMessage());
        }
        if (event == null) {
            siteReadyAt.put(site.id(), now + FAILED_START_MILLIS);
            return false;
        }
        running.put(event, new Running(region.getId(), site.id(), recipe, recipe.rules().leader() && leader != null ? leader.id() : 0));
        siteUsedAt.put(site.id(), now);
        leaderHeld.remove(site.id());
        return true;
    }

    private static String centerId(Site site) {
        return "living." + site.id();
    }

    /** The site itself and the places around it where someone can stand, each also as the block below. */
    private List<OfferedSite> places(World world, Region region, Site site) {
        List<OfferedSite> places = new ArrayList<>();
        places.add(new OfferedSite(place(centerId(site), site.world(), site.x(), site.y() + 1, site.z()), tags(site)));
        for (int radius : RINGS) {
            double turn = random.nextDouble() * Math.PI;
            for (int point = 0; point < RING_POINTS; point++) {
                Block best = null;
                int least = Integer.MAX_VALUE;
                for (int choice = 0; choice < POINT_CHOICES; choice++) {
                    double angle = turn + 2 * Math.PI * (point + choice / (double) POINT_CHOICES) / RING_POINTS;
                    Block ground = ground(world, region, site, site.x() + (int) Math.round(Math.cos(angle) * radius), site.z() + (int) Math.round(Math.sin(angle) * radius));
                    int clutter = ground == null ? Integer.MAX_VALUE : clutter(ground);
                    if (clutter >= least) continue;
                    best = ground;
                    least = clutter;
                }
                if (best == null) continue;
                String id = centerId(site) + "." + radius + "." + point;
                places.add(new OfferedSite(place(id, site.world(), best.getX(), best.getY() + 1, best.getZ()), Set.of("spot")));
                places.add(new OfferedSite(place(id + ".ground", site.world(), best.getX(), best.getY(), best.getZ()), Set.of("ground")));
            }
        }
        return places;
    }

    /** The block to stand on, or null if nobody can. */
    private @Nullable Block ground(World world, Region region, Site site, int x, int z) {
        if (!world.isChunkLoaded(x >> 4, z >> 4)) return null;
        Block block = world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        if (!block.isSolid() || Math.abs(block.getY() - site.y()) > MAX_SLOPE || !block.getRelative(0, 1, 0).isPassable() || !block.getRelative(0, 2, 0).isPassable()
                || block.getRelative(0, 1, 0).isLiquid() || plugin.getRegionManager().getRegionByLocation(block.getLocation()) != region) return null;
        return block;
    }

    /** How badly something that stands here can be seen: slopes, plants and leaves around it. */
    private static int clutter(Block ground) {
        int clutter = 0;
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                if (!ground.getWorld().isChunkLoaded(ground.getX() + x >> 4, ground.getZ() + z >> 4)) return UNKNOWN_CLUTTER;
                int slope = Math.abs(ground.getWorld().getHighestBlockYAt(ground.getX() + x, ground.getZ() + z, HeightMap.MOTION_BLOCKING_NO_LEAVES) - ground.getY());
                clutter += Math.min(slope, 4) * 3;
                if (!ground.getRelative(x, 1, z).isEmpty()) clutter++;
                if (!ground.getRelative(x, 2, z).isEmpty()) clutter += 2;
            }
        }
        return ground.getWorld().getHighestBlockYAt(ground.getX(), ground.getZ(), HeightMap.MOTION_BLOCKING) > ground.getY() ? clutter + 6 : clutter;
    }

    private static NamedLocation place(String id, String world, int x, int y, int z) {
        return new NamedLocation(id, world, x + 0.5, y, z + 0.5, 0, 0, "", "", 0);
    }

    private Map<String, String> variables(RegionalRecipe recipe, Region region, Site site, Theme theme, @Nullable Leader leader) {
        List<Player> near = nearby(site, config.incidents().radius() * 3 / 2);
        int players = Math.max(recipe.rules().group().players(), Math.max(1, near.size()));
        int lower = region instanceof PvERegion pve ? Math.max(1, pve.getLowerLevelBound()) : 1;
        int upper = region instanceof PvERegion pve ? Math.max(lower, pve.getUpperLevelBound()) : lower;
        int level = Math.clamp((int) Math.round(near.stream().mapToInt(Mercenaries::level).map(own -> region instanceof PvERegion pve ? pve.fightingLevel(own) : own).average().orElse(lower)), lower, upper);
        double health = 1 + 0.5 * (players - 1);
        double damage = 1;
        double speed = 1;
        if (leader != null) {
            for (LeaderTrait trait : leader.traits()) {
                health *= trait.health();
                damage *= trait.damage();
                speed *= trait.speed();
            }
        }
        Map<String, String> variables = texts(region, theme, leader);
        variables.put("enemy", theme.enemy(random));
        variables.put("archer", theme.archer(random));
        variables.put("leader", leader == null ? Theme.pick(theme.leaders(), random) : leader.mob());
        variables.put("leader_health", decimal(health));
        variables.put("leader_damage", decimal(damage));
        variables.put("leader_speed", decimal(speed));
        variables.put("leader_traits", leader == null ? "none" : String.join(",", leader.traits().stream().map(LeaderTrait::id).toList()));
        variables.put("friend", Theme.pick(config.friends().isEmpty() ? theme.enemies() : config.friends(), random));
        variables.put("level", String.valueOf(level));
        variables.put("count", String.valueOf(Math.clamp(2 + players, 3, 8)));
        variables.put("few", String.valueOf(Math.clamp(1 + players / 2, 1, 4)));
        return variables;
    }

    private static String decimal(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    /** The variables that names and descriptions use. */
    static @NotNull Map<String, String> texts(@NotNull Region region, @NotNull Theme theme, @Nullable Leader leader) {
        Map<String, String> texts = new HashMap<>();
        // These separate the languages of a text.
        texts.put("region", region.getName(true).replaceAll("[;=]", " "));
        texts.put("theme_en", theme.name().en());
        texts.put("theme_de", theme.name().de());
        texts.put("leader_name", leader == null ? theme.name().en() : leader.name());
        texts.put("leader_name_en", leader == null ? theme.name().en() : leader.fullName(Locale.ENGLISH));
        texts.put("leader_name_de", leader == null ? theme.name().de() : leader.fullName(Locale.GERMAN));
        return texts;
    }

    @EventHandler
    public void onEnd(QEventRunEndEvent event) {
        if (finaleLeader != 0 && event.getContent().equals(config.leaders().finaleEvent())) {
            Leader leader = leaders.get(finaleLeader);
            finaleLeader = 0;
            Region region = leader == null ? null : plugin.getRegionManager().getRegionById(leader.region());
            if (region != null && event.getOutcome().equals("completed")) defeat(leader, region);
            return;
        }
        Running run = running.remove(event.getEvent().getId());
        Region region = run == null ? null : plugin.getRegionManager().getRegionById(run.region());
        if (region == null) return;
        long now = System.currentTimeMillis();
        boolean tried = !event.getParticipants().isEmpty();
        // Nobody has to wait for something that ended before anyone took part.
        siteReadyAt.put(run.site(), now + (tried ? TimeUnit.MINUTES.toMillis(config.incidents().contractCooldownMinutes()) : FAILED_START_MILLIS));
        siteUsedAt.put(run.site(), now);
        switch (event.getOutcome()) {
            case "completed" -> completed(event, run, region);
            case "failed", "timed_out" -> {
                if (!tried) return;
                changeThreat(region, config.threat().failed());
                Leader leader = leaderIn(region.getId());
                if (run.leader() != 0) leaderHeld.add(run.site());
                if (leader != null) leader.hold();
                else if (isActive(region) && tryNewLeader(region) != null) tell(present(event), "leader.appeared", Component.text(leaderIn(region.getId()).name()), Component.text(region.getName(true)));
            }
            default -> { }
        }
    }

    private void completed(QEventRunEndEvent event, Running run, Region region) {
        Threat before = threat(region);
        changeThreat(region, -config.threat().completed());
        List<Player> players = new ArrayList<>();
        Map<Alliance, Integer> alliances = new HashMap<>();
        for (UUID character : event.getParticipants()) {
            QPlayer online = QuestsXL.get().getDatabaseManager().getLoadedCharacter(character);
            Player player = online == null ? null : online.getPlayer();
            if (player == null || !player.isOnline()) continue;
            players.add(player);
            Alliance alliance = plugin.getFPlayerCache().getByPlayer(player).getAlliance();
            if (alliance != null) alliances.merge(alliance, 1, Integer::sum);
        }
        if (region instanceof PvERegion pve) {
            LivingConfig.InfluenceRules rules = config.influence();
            alliances.forEach((alliance, count) -> Influence.add(pve.getAllAllianceInfluences(), alliance, Math.min(rules.maximumPerIncident(), count * rules.perPlayer())));
        }
        contracts.completed(players, region, run.site(), Contract.Task.valueOf(run.recipe().rules().task().name()));
        Leader leader = run.leader() == 0 ? null : leaders.get(run.leader());
        if (leader != null) {
            defeat(leader, region);
            for (Player player : region.getWorld().getPlayers()) {
                tell(List.of(player), "leader.defeated", Component.text(leader.fullName(player.locale())), Component.text(region.getName(true)));
            }
        }
        Threat after = threat(region);
        if (after != before) tell(players, "threat.fell", Component.text(region.getName(true)), after.displayName());
    }

    private static List<Player> present(QEventRunEndEvent event) {
        return event.getPresent().stream().map(QuestsXL.get().getDatabaseManager()::getLoadedCharacter).filter(java.util.Objects::nonNull).map(QPlayer::getPlayer)
                .filter(player -> player != null && player.isOnline()).toList();
    }

    void contractDone(@NotNull Region region) {
        changeThreat(region, -config.threat().contract());
    }

    static void tell(@NotNull Collection<? extends Player> players, @NotNull String key, @NotNull Component... args) {
        for (Player player : players) player.sendMessage(FDialogFactory.localize(player, text(key, args)));
    }

    static @NotNull Component text(@NotNull String key, @NotNull Component... args) {
        return Component.translatable("factions.living." + key, args);
    }

    // What else happens on the map

    /** When an alliance loses a region at the front, the enemies behind it get bolder. */
    public void onRegionLost(@NotNull Region lost, @Nullable Alliance loser) {
        if (loser == null) return;
        for (Region region : lost.getAdjacentRegions()) {
            if (region.getAlliance() == loser) changeThreat(region, config.threat().lostBattle());
        }
    }

    /** Lowers the threat along the way of a caravan, and tells which part of its load the occupied regions cost. */
    public double onCaravanArrived(@NotNull CaravanRoute route) {
        Set<Region> passed = new LinkedHashSet<>();
        World world = route.start().getWorld();
        for (RoadMap.Point point : route.nodes()) {
            Region region = plugin.getRegionManager().getRegionByLocation(new Location(world, point.x(), 64, point.z()));
            if (isActive(region)) passed.add(region);
        }
        long occupied = passed.stream().filter(region -> threat(region) == Threat.OCCUPIED).count();
        passed.forEach(region -> changeThreat(region, -config.threat().caravanArrived()));
        return 1 - Math.pow(1 - config.threat().caravanLoss(), occupied);
    }

    // Finding sites

    /** Looks for new places in some regions, one after the other. Returns how many were found. */
    public @NotNull CompletableFuture<Integer> scan(@NotNull List<Region> regions) {
        if (scanning) return CompletableFuture.failedFuture(new IllegalStateException("A scan is still running."));
        scanning = true;
        CompletableFuture<Integer> done = new CompletableFuture<>();
        scan(new ArrayList<>(regions), 0, done);
        return done.whenComplete((found, error) -> {
            scanning = false;
            sites.save();
        });
    }

    private void scan(List<Region> left, int found, CompletableFuture<Integer> done) {
        if (left.isEmpty()) {
            done.complete(found);
            return;
        }
        Region region = left.removeFirst();
        RegionTerrain.read(plugin, region)
                .thenCompose(terrain -> {
                    // Rejected places stay blocked, so that they are not proposed again.
                    List<int[]> taken = sites.of(region.getId()).stream().filter(site -> site.status() != Status.PROPOSED).map(site -> new int[]{site.x(), site.z()}).toList();
                    int amount = config.incidents().sitesPerRegion() - sites.accepted(region.getId()).size();
                    return CompletableFuture.supplyAsync(() -> terrain.isEmpty() || amount <= 0 ? List.<SiteFinder.Found>of()
                            : SiteFinder.find(terrain, terrain.minX(), terrain.minZ(), terrain.maxX(), terrain.maxZ(), amount, SITE_DISTANCE, taken));
                })
                .whenComplete((places, error) -> {
                    if (!plugin.isEnabled()) return;
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (error != null) {
                            done.completeExceptionally(error);
                            return;
                        }
                        sites.dropProposals(region.getId());
                        for (SiteFinder.Found place : places) {
                            sites.add(region.getId(), region.getWorld().getName(), place.x(), place.y(), place.z(), place.kind(), Status.PROPOSED);
                        }
                        scan(left, found + places.size(), done);
                    });
                });
    }

    // Saving

    private void load() {
        YamlConfiguration saved = YamlConfiguration.loadConfiguration(stateFile);
        day = saved.getLong("day");
        nextLeader = Math.max(1, saved.getInt("nextLeader", 1));
        ConfigurationSection regions = saved.getConfigurationSection("regions");
        if (regions != null) {
            for (String key : regions.getKeys(false)) {
                State state = new State();
                state.threat = Math.clamp(regions.getDouble(key + ".threat"), 0, Threat.MAXIMUM);
                state.theme = regions.getString(key + ".theme");
                state.active = regions.getBoolean(key + ".active");
                states.put(Integer.parseInt(key), state);
            }
        }
        ConfigurationSection saves = saved.getConfigurationSection("leaders");
        if (saves != null) {
            for (String key : saves.getKeys(false)) {
                Leader leader = Leader.load(java.util.Objects.requireNonNull(saves.getConfigurationSection(key)));
                leaders.put(leader.id(), leader);
            }
        }
        apply(config);
    }

    public void save() {
        YamlConfiguration saved = new YamlConfiguration();
        saved.set("day", day);
        saved.set("nextLeader", nextLeader);
        states.forEach((id, state) -> {
            saved.set("regions." + id + ".threat", state.threat);
            saved.set("regions." + id + ".theme", state.theme);
            saved.set("regions." + id + ".active", state.active);
        });
        leaders.forEach((id, leader) -> leader.save(saved.createSection("leaders." + id)));
        plugin.getDatabaseManager().saveFile(stateFile, saved);
        contracts.save();
    }
}

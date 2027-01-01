package de.erethon.factions.economy.project;

import de.erethon.factions.Factions;
import de.erethon.factions.building.BuildSite;
import de.erethon.factions.economy.contract.TownContracts;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.util.FLogger;
import de.erethon.factions.war.campaign.TrackEvent;
import de.erethon.hecate.Hecate;
import de.erethon.hecate.data.HCharacter;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Keeps the projects of all towns and runs the services they end in. Everything here runs on the main thread. */
public final class TownProjects {

    private static final int TICKS = 20;
    private static final int DISPLAY_SECONDS = 5;
    private static final int SAVE_SECONDS = 60;
    private static final double DISPLAY_HEIGHT = 2.6;
    private static final NamespacedKey SPEED = NamespacedKey.fromString("factions:town-project-speed");

    private record Boost(double strength, long until) {
    }

    private final Factions plugin;
    private final Map<UUID, TownProject> projects = new HashMap<>();
    /** Towns whose goods are being posted. */
    private final Set<Integer> starting = new HashSet<>();
    private final Set<UUID> unsaved = new HashSet<>();
    private final Map<UUID, Boost> boosts = new HashMap<>();
    private final Map<UUID, TextDisplay> displays = new HashMap<>();
    private final BukkitTask task;
    private int seconds;

    public TownProjects(@NotNull Factions plugin) {
        this.plugin = plugin;
        for (String state : plugin.getDatabaseManager().loadTownProjects()) {
            try {
                TownProject project = TownProject.load(state);
                if (!plugin.getFactionCache().isUnreadable(project.faction())) projects.put(project.id(), project);
            } catch (Exception e) {
                FLogger.ERROR.log("Could not read a town project: " + e);
            }
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, TICKS, TICKS);
    }

    public void shutdown() {
        task.cancel();
        saveChanged();
        displays.values().forEach(TextDisplay::remove);
        displays.clear();
        for (UUID uuid : boosts.keySet()) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) slowDown(player);
        }
    }

    static @NotNull Component text(@NotNull String key, @NotNull Component... args) {
        return Component.translatable("factions.townProject." + key, args);
    }

    public @NotNull ProjectRules rules() {
        return plugin.getEconomyRules().projects();
    }

    public @Nullable TownProject get(@NotNull UUID id) {
        return projects.get(id);
    }

    public @Nullable TownProject of(@NotNull Faction faction) {
        return projects.values().stream().filter(project -> project.faction() == faction.getId()).findFirst().orElse(null);
    }

    public @Nullable Faction faction(@NotNull TownProject project) {
        return plugin.getFactionCache().getById(project.faction());
    }

    /** Projects of the player's own alliance that still need goods, and the services of all towns. */
    public @NotNull List<TownProject> visibleTo(@NotNull Player player) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        return projects.values().stream().filter(project -> {
            Faction faction = faction(project);
            return faction != null && (project.service() != null || fPlayer != null && fPlayer.getAlliance() == faction.getAlliance());
        }).sorted(Comparator.comparing((TownProject project) -> project.service() != null).thenComparingLong(TownProject::ends)).toList();
    }

    public boolean mayManage(@NotNull Player player, @NotNull Faction faction) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        return fPlayer != null && fPlayer.getFaction() == faction && faction.isPrivileged(fPlayer);
    }

    // Starting

    /** Why a player cannot start a project where they stand, or null if they can. */
    public @Nullable Component problem(@NotNull Player player) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        Faction faction = fPlayer == null ? null : fPlayer.getFaction();
        if (!rules().enabled() || !plugin.getEconomyRules().townContracts().enabled() || !plugin.hasEconomyProvider()) return text("problem.disabled");
        if (faction == null || faction.getAlliance() == null || !faction.isPrivileged(fPlayer)) return text("problem.officers");
        if (of(faction) != null || starting.contains(faction.getId())) return text("problem.running");
        return building(player, faction) == null ? text("problem.building") : null;
    }

    private static @Nullable BuildSite building(Player player, Faction faction) {
        return faction.getFactionBuildings().stream().filter(site -> site.isFinished() && site.getCorner().getWorld().equals(player.getWorld())
                && site.isInBuildSite(player.getLocation())).findFirst().orElse(null);
    }

    /** What is wrong with the goods or the reward, or null. */
    public @Nullable Component problem(@NotNull Map<Resource, Integer> goods, long reward) {
        int units = goods.values().stream().mapToInt(Integer::intValue).sum();
        if (units < rules().minimumUnits()) return text("problem.units", Component.text(rules().minimumUnits()));
        long most = plugin.getEconomyRules().townContracts().maximumReward(units);
        return reward < goods.size() || reward > most ? text("problem.reward", Component.text(goods.size()), Component.text(most)) : null;
    }

    public void start(@NotNull Player player, @NotNull String title, @NotNull String purpose, @NotNull List<String> options, @NotNull Map<Resource, Integer> goods, long reward,
                      @NotNull Consumer<TownProject> done) {
        Component problem = problem(player);
        if (problem == null) problem = problem(goods, reward);
        if (problem == null && (options.size() != 2 || !rules().services().keySet().containsAll(options))) problem = text("problem.disabled");
        if (problem != null) {
            player.sendMessage(problem);
            return;
        }
        Faction faction = plugin.getFPlayerCache().getByPlayer(player).getFaction();
        Location at = player.getLocation();
        TownProject.Place place = new TownProject.Place(at.getWorld().getName(), at.getX(), at.getY(), at.getZ(), building(player, faction).getUuid());
        TownProject project = new TownProject(UUID.randomUUID(), faction.getId(), title, purpose, place, options, goods,
                System.currentTimeMillis() + TimeUnit.DAYS.toMillis(rules().days()));
        starting.add(faction.getId());
        projects.put(project.id(), project);
        save(project);
        post(player, faction, project, new ArrayList<>(share(goods, reward).entrySet()), done);
    }

    /** Posts the goods one after the other, as each of them takes its share out of the treasury. */
    private void post(Player player, Faction faction, TownProject project, List<Map.Entry<Resource, Long>> left, Consumer<TownProject> done) {
        if (left.isEmpty()) {
            starting.remove(faction.getId());
            faction.getAlliance().sendMessage(text("started", Component.text(faction.getName()), Component.text(project.title())));
            done.accept(project);
            return;
        }
        Map.Entry<Resource, Long> next = left.removeFirst();
        plugin.getTownContracts().postForProject(player, faction, next.getKey(), project.needed(next.getKey()), next.getValue(), project.ends(), project.id(), posted -> {
            if (posted && projects.containsKey(project.id())) {
                post(player, faction, project, left, done);
                return;
            }
            starting.remove(faction.getId());
            fail(project);
            player.sendMessage(text("notStarted"));
        });
    }

    /** Splits a reward by units. Each of the goods gets at least 1, and all together get exactly the reward. */
    static @NotNull Map<Resource, Long> share(@NotNull Map<Resource, Integer> goods, long reward) {
        Map<Resource, Long> shares = new EnumMap<>(Resource.class);
        long units = goods.values().stream().mapToLong(Integer::longValue).sum();
        long spare = reward - goods.size();
        long left = spare;
        Resource most = null;
        for (Map.Entry<Resource, Integer> entry : goods.entrySet()) {
            long part = spare * entry.getValue() / units;
            shares.put(entry.getKey(), 1 + part);
            left -= part;
            if (most == null || entry.getValue() > goods.get(most)) most = entry.getKey();
        }
        if (most != null) shares.merge(most, left, Long::sum);
        return shares;
    }

    // While it runs

    /** @return whether the goods went into the project. If not, it ended while they were being paid for. */
    public boolean delivered(@NotNull UUID id, @NotNull UUID player, @NotNull String name, @NotNull Resource resource, int units) {
        TownProject project = projects.get(id);
        if (project == null || project.service() != null || !project.goods().contains(resource)) return false;
        project.deliver(player, name, resource, units);
        if (project.isComplete()) complete(project);
        save(project);
        updateDisplay(project);
        return true;
    }

    private void complete(TownProject project) {
        project.begin(System.currentTimeMillis() + TimeUnit.DAYS.toMillis(rules().serviceDays()));
        List<UUID> helpers = project.helpers(rules().minimumShare());
        for (UUID helper : helpers) plugin.getWarCampaign().award(plugin.getFPlayerCache().getByUniqueId(helper), TrackEvent.PROJECT);
        Faction faction = faction(project);
        if (faction == null || faction.getAlliance() == null) return;
        faction.getAlliance().sendMessage(text("complete", Component.text(project.title()), Component.text(faction.getName()), serviceName(project.service())));
    }

    /** The name of a service in the language of whoever reads it. */
    static @NotNull Component serviceName(@NotNull ProjectRules.Service service, @NotNull Player reader) {
        return Component.text(service.name(reader.locale()));
    }

    private Component serviceName(@Nullable String id) {
        ProjectRules.Service service = id == null ? null : rules().services().get(id);
        return Component.text(service == null ? "?" : service.de().equals(service.en()) ? service.en() : service.de() + " / " + service.en());
    }

    public boolean vote(@NotNull Player player, @NotNull UUID id, @NotNull String option) {
        TownProject project = projects.get(id);
        if (project == null || !project.vote(player.getUniqueId(), option)) return false;
        save(project);
        return true;
    }

    public void cancel(@NotNull Player player, @NotNull UUID id) {
        TownProject project = projects.get(id);
        Faction faction = project == null ? null : faction(project);
        if (faction == null || project.service() != null || starting.contains(faction.getId()) || !mayManage(player, faction)) return;
        fail(project);
        faction.sendMessage(text("cancelled", Component.text(project.title())));
    }

    /** The goods go into the storage of the town and the rest of the reward into its treasury. */
    private void fail(TownProject project) {
        remove(project);
        plugin.getTownContracts().closeProject(project.id());
        Faction faction = faction(project);
        if (faction == null) return;
        for (Resource resource : project.goods()) {
            if (project.delivered(resource) > 0) faction.getStorage().addResource(resource, project.delivered(resource));
        }
    }

    private void remove(TownProject project) {
        projects.remove(project.id());
        unsaved.remove(project.id());
        plugin.getDatabaseManager().deleteTownProject(project.id());
        TextDisplay display = displays.remove(project.id());
        if (display != null) display.remove();
    }

    private void save(TownProject project) {
        unsaved.remove(project.id());
        plugin.getDatabaseManager().saveTownProject(project.id(), project.save());
    }

    private void saveChanged() {
        for (UUID id : List.copyOf(unsaved)) save(projects.get(id));
    }

    private void tick() {
        seconds++;
        long now = System.currentTimeMillis();
        for (TownProject project : List.copyOf(projects.values())) {
            Faction faction = faction(project);
            if (faction == null || now >= project.ends()) {
                end(project, faction);
                continue;
            }
            if (project.service() != null) serve(project, now);
            if (seconds % DISPLAY_SECONDS == 0) updateDisplay(project);
        }
        boosts.entrySet().removeIf(entry -> !keepBoost(entry.getKey(), entry.getValue(), now));
        if (seconds % SAVE_SECONDS == 0) saveChanged();
    }

    private void end(TownProject project, @Nullable Faction faction) {
        if (project.service() != null) {
            remove(project);
            if (faction != null) faction.sendMessage(text("ended", Component.text(project.title()), Component.text(project.visitors())));
            return;
        }
        fail(project);
        if (faction != null) faction.sendMessage(text("failed", Component.text(project.title())));
    }

    // Services

    private void serve(TownProject project, long now) {
        ProjectRules.Service service = rules().services().get(project.service());
        World world = Bukkit.getWorld(project.place().world());
        if (service == null || world == null) return;
        Location place = new Location(world, project.place().x(), project.place().y(), project.place().z());
        for (Player player : world.getPlayers()) {
            if (player.isDead() || player.getGameMode() == GameMode.SPECTATOR || player.getLocation().distanceSquared(place) > service.radius() * service.radius()) continue;
            if (project.visit(player.getUniqueId())) unsaved.add(project.id());
            switch (service.effect()) {
                case FOOD -> {
                    if (player.getFoodLevel() < 20) player.setFoodLevel(player.getFoodLevel() + 1);
                }
                case HEAL -> {
                    if (!isFighting(player)) player.heal(player.getAttribute(Attribute.MAX_HEALTH).getValue() * service.strength() / 100);
                }
                case SPEED -> boosts.put(player.getUniqueId(), new Boost(service.strength() / 100, now + Math.max(2000, TimeUnit.MINUTES.toMillis(service.minutes()))));
            }
        }
    }

    private static boolean isFighting(Player player) {
        HCharacter character = Hecate.getInstance().getDatabaseManager().getCurrentCharacter(player);
        return character != null && character.isInCastMode();
    }

    /** @return false once the boost is over */
    private boolean keepBoost(UUID uuid, Boost boost, long now) {
        Player player = Bukkit.getPlayer(uuid);
        if (player == null) return now < boost.until();
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        if (now >= boost.until()) {
            slowDown(player);
            return false;
        }
        AttributeInstance speed = player.getAttribute(Attribute.MOVEMENT_SPEED);
        if (speed == null) return true;
        // Everyone is equally fast in a war zone.
        if (fPlayer != null && fPlayer.getCurrentRegion() instanceof WarRegion) {
            slowDown(player);
            return true;
        }
        AttributeModifier current = speed.getModifier(SPEED);
        if (current != null && current.getAmount() == boost.strength()) return true;
        if (current != null) speed.removeModifier(SPEED);
        speed.addTransientModifier(new AttributeModifier(SPEED, boost.strength(), AttributeModifier.Operation.ADD_SCALAR, EquipmentSlotGroup.ANY));
        return true;
    }

    private static void slowDown(Player player) {
        AttributeInstance speed = player.getAttribute(Attribute.MOVEMENT_SPEED);
        if (speed != null) speed.removeModifier(SPEED);
    }

    // The sign at the place

    private void updateDisplay(TownProject project) {
        TownProject.Place place = project.place();
        World world = Bukkit.getWorld(place.world());
        if (world == null || !world.isChunkLoaded((int) Math.floor(place.x()) >> 4, (int) Math.floor(place.z()) >> 4)) return;
        TextDisplay display = displays.get(project.id());
        if (display == null || !display.isValid()) {
            display = world.spawn(new Location(world, place.x(), place.y() + DISPLAY_HEIGHT, place.z()), TextDisplay.class, entity -> {
                entity.setPersistent(false);
                entity.setBillboard(Display.Billboard.VERTICAL);
                entity.setLineWidth(240);
            });
            displays.put(project.id(), display);
        }
        Component text = Component.text(project.title(), NamedTextColor.GOLD, TextDecoration.BOLD);
        Component lines = Component.empty();
        if (project.service() != null) {
            lines = lines.append(Component.newline()).append(serviceName(project.service()).color(NamedTextColor.GREEN));
        } else {
            for (Resource resource : project.goods()) {
                lines = lines.append(Component.newline()).append(resource.displayName())
                        .append(Component.text(": " + project.delivered(resource) + "/" + project.needed(resource)));
            }
        }
        display.text(Component.empty().append(text).append(lines));
    }
}

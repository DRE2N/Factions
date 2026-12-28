package de.erethon.factions.region.living;

import de.erethon.aergia.player.EPlayer;
import de.erethon.aergia.scoreboard.ScoreboardComponent;
import de.erethon.aergia.scoreboard.ScoreboardLines;
import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.living.SiteStore.Site;
import de.erethon.questsxl.QuestsXL;
import de.erethon.questsxl.livingworld.ContentGuide;
import de.erethon.questsxl.player.QPlayer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Tells players in an active region what they can do there and where. Once something runs, its objectives take over. */
final class LivingSidebar implements ScoreboardLines {

    private static final int PRIORITY = 10;
    private static final TextColor ARROW = TextColor.color(0xF0C878);
    private static final TextColor QUIET = TextColor.color(0xA8ADA9);
    private static final TextColor LEADER = TextColor.color(0xE0685F);

    private final LivingRegions living;

    LivingSidebar(@NotNull LivingRegions living) {
        this.living = living;
    }

    /** Something to do at a place. */
    private record Goal(@NotNull Component name, @NotNull Component kind, @NotNull Location place, int site) {
        private double distance(Player player) {
            return Math.hypot(place.getX() - player.getLocation().getX(), place.getZ() - player.getLocation().getZ());
        }
    }

    @Override
    public @NotNull List<ScoreboardComponent> getLines(@NotNull EPlayer ePlayer) {
        Player player = ePlayer.getPlayer();
        if (player == null || !living.config().enabled()) return List.of();
        Region region = living.plugin().getRegionManager().getRegionByLocation(player.getLocation());
        if (!living.isActive(region)) return List.of();
        QPlayer character = QuestsXL.get().getDatabaseManager().getCurrentPlayer(player);
        if (character == null || character.getTrackedEvent() != null) return List.of();

        List<Component> lines = new ArrayList<>();
        lines.add(text(player, "sidebar.region", Component.text(region.getName(true)), living.threat(region).displayName()));
        List<Goal> goals = goals(player, region);
        for (Goal goal : goals) {
            double distance = goal.distance(player);
            lines.add(Component.text(ContentGuide.getDirectionalMarker(player, goal.place()) + " ", ARROW).append(goal.name())
                    .append(Component.text(" " + meters(distance), QUIET)));
            lines.add(Component.text("   ").append(distance <= living.config().incidents().radius() ? here(player, goal) : goal.kind()));
        }
        if (goals.isEmpty()) lines.add(text(player, "sidebar.contracts"));
        return lines.stream().map(line -> ScoreboardComponent.of(viewer -> line)).toList();
    }

    /** The leader of the region and the closest open contract in it. */
    private List<Goal> goals(Player player, Region region) {
        List<Goal> goals = new ArrayList<>();
        Leader leader = living.leaderIn(region.getId());
        Site hideout = leader == null ? null : living.hideout(leader);
        World world = hideout == null ? null : Bukkit.getWorld(hideout.world());
        if (world != null && world.equals(player.getWorld())) {
            goals.add(new Goal(Component.text(leader.fullName(player.locale()), LEADER), text(player, "sidebar.leader"),
                    new Location(world, hideout.x() + 0.5, hideout.y(), hideout.z() + 0.5), hideout.id()));
        }
        List<Goal> contracts = new ArrayList<>();
        for (Contract contract : living.contracts().of(player)) {
            if (contract.region() != region.getId() || contract.task() == Contract.Task.DELIVER || living.contracts().isDone(player, contract)
                    || !living.contracts().isInReach(player, contract) || !goals.isEmpty() && living.isLeaderRecipe(contract.recipe())) continue;
            Location place = living.contracts().destination(contract);
            if (place == null || !place.getWorld().equals(player.getWorld())) continue;
            contracts.add(new Goal(Component.text(contract.name().in(player.locale()), NamedTextColor.WHITE),
                    FDialogFactory.localize(player, contract.task().displayName()), place.add(0.5, 0, 0.5), contract.site()));
        }
        contracts.stream().min(Comparator.comparingDouble(goal -> goal.distance(player))).ifPresent(goals::add);
        return goals;
    }

    /** Why nothing happens although the player is there, or what it is. */
    private Component here(Player player, Goal goal) {
        if (!LivingRegions.isPlaying(player)) return text(player, "sidebar.mode");
        long opens = living.contracts().opensIn(goal.site());
        if (opens > 0) return text(player, "sidebar.opens", Component.text(opens));
        long rest = living.restOf(goal.site());
        return rest <= 0 ? goal.kind() : text(player, "sidebar.rest", Component.text((rest + 59_999) / 60_000));
    }

    private static Component text(Player player, String key, Component... args) {
        return FDialogFactory.localize(player, LivingRegions.text(key, args));
    }

    static @NotNull String meters(double blocks) {
        return blocks < 1000 ? Math.round(blocks) + " m" : String.format(Locale.ROOT, "%.1f km", blocks / 1000);
    }

    @Override
    public int getPriority() {
        return PRIORITY;
    }
}

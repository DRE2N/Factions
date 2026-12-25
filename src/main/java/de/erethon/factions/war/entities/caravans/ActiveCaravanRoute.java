package de.erethon.factions.war.entities.caravans;

import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.region.RoadMap;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Predicate;

public final class ActiveCaravanRoute {

    /** Nodes to go back at most to appear on a road. */
    private static final int STEPS_BACK = 6;

    private CaravanRoute route;
    private int currentNodeIndex;
    /** Blocks since the current node. */
    private double travelled;
    private final int supplies;
    private final Map<Resource, Integer> cargo;
    private final int senderFactionId;

    public ActiveCaravanRoute(@NotNull CaravanRoute route, int supplies, @NotNull Map<Resource, Integer> cargo, int senderFactionId) {
        this(route, 0, supplies, cargo, senderFactionId);
    }

    ActiveCaravanRoute(@NotNull CaravanRoute route, int currentNodeIndex, int supplies, @NotNull Map<Resource, Integer> cargo, int senderFactionId) {
        this.route = route;
        this.currentNodeIndex = currentNodeIndex;
        this.supplies = supplies;
        Map<Resource, Integer> copy = new EnumMap<>(Resource.class);
        cargo.forEach((resource, amount) -> {
            if (amount != null && amount > 0) {
                copy.put(resource, amount);
            }
        });
        this.cargo = Collections.unmodifiableMap(copy);
        this.senderFactionId = senderFactionId;
    }

    public @NotNull CaravanRoute route() {
        return route;
    }

    /** Lets a caravan leave that had no way yet. */
    void depart(@NotNull CaravanRoute route) {
        this.route = route;
        currentNodeIndex = 0;
    }

    /** @return false if the caravan still waits for its way */
    public boolean hasWay() {
        return !route.nodes().isEmpty();
    }

    public @NotNull RoadMap.Point currentNode() {
        return route.nodes().get(currentNodeIndex);
    }

    public @NotNull RoadMap.Point nextNode() {
        return isAtEnd() ? currentNode() : route.nodes().get(currentNodeIndex + 1);
    }

    public int currentNodeIndex() {
        return currentNodeIndex;
    }

    public void advance() {
        if (!isAtEnd()) {
            currentNodeIndex++;
        }
    }

    /**
     * Moves along the way without being in the world.
     *
     * @param stop whether to go no further than this node for now
     */
    void travel(double blocks, @NotNull Predicate<RoadMap.Point> stop) {
        travelled += blocks;
        while (!isAtEnd()) {
            RoadMap.Point from = currentNode(), to = nextNode();
            double distance = Math.hypot(to.x() - from.x(), to.z() - from.z());
            if (travelled < distance) {
                return;
            }
            travelled -= distance;
            advance();
            if (stop.test(to)) {
                travelled = 0;
                return;
            }
        }
    }

    /** @return where the caravan is between its nodes */
    @NotNull RoadMap.Point place() {
        RoadMap.Point from = currentNode(), to = nextNode();
        double distance = Math.hypot(to.x() - from.x(), to.z() - from.z());
        double along = distance == 0 ? 0 : Math.min(1, travelled / distance);
        return new RoadMap.Point((int) Math.round(from.x() + (to.x() - from.x()) * along), (int) Math.round(from.z() + (to.z() - from.z()) * along));
    }

    /**
     * Gets ready to appear in the world. A caravan that is not on a road goes back to where it left one, if that is close.
     *
     * @param usable whether the caravan could appear at this node
     */
    void appear(@NotNull Predicate<RoadMap.Point> usable) {
        travelled = 0;
        for (int i = currentNodeIndex; i >= Math.max(0, currentNodeIndex - STEPS_BACK); i--) {
            RoadMap.Point node = route.nodes().get(i);
            if (node.road() && usable.test(node)) {
                currentNodeIndex = i;
                return;
            }
        }
    }

    public boolean isAtEnd() {
        return currentNodeIndex >= route.nodes().size() - 1;
    }

    public int supplies() {
        return supplies;
    }

    /**
     * @return materiel carried to the destination's front depot
     */
    public Map<Resource, Integer> cargo() {
        return cargo;
    }

    /**
     * @return the id of the faction that dispatched this caravan, or -1 for admin caravans
     */
    public int senderFactionId() {
        return senderFactionId;
    }

    @Override
    public String toString() {
        return "ActiveCaravanRoute[" +
                "from=" + route.start().getName() + ", " +
                "to=" + route.end().getName() + ", " +
                "node=" + currentNodeIndex + "/" + route.nodes().size() + ", " +
                "supplies=" + supplies + ", " +
                "cargo=" + cargo + ']';
    }

}

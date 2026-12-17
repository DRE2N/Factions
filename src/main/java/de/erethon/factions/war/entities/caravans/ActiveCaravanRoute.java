package de.erethon.factions.war.entities.caravans;

import de.erethon.factions.economy.resource.Resource;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

public final class ActiveCaravanRoute {
    private final CaravanRoute route;
    private int currentNodeIndex;
    private final int supplies;
    private final Map<Resource, Integer> cargo;
    private final int senderFactionId;

    public ActiveCaravanRoute(CaravanRoute route, CaravanRouteNode currentNode, int supplies) {
        this(route, currentNode, supplies, Map.of(), -1);
    }

    public ActiveCaravanRoute(CaravanRoute route, CaravanRouteNode currentNode, int supplies, Map<Resource, Integer> cargo, int senderFactionId) {
        this.route = route;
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

    public CaravanRoute route() {
        return route;
    }

    public CaravanRouteNode currentNode() {
        return route.nodes()[currentNodeIndex];
    }

    public CaravanRouteNode nextNode() {
        if (isAtEnd()) {
            return currentNode();
        }
        return route.nodes()[currentNodeIndex + 1];
    }

    public int currentNodeIndex() {
        return currentNodeIndex;
    }

    public void advance() {
        if (!isAtEnd()) {
            currentNodeIndex++;
        }
    }

    public boolean isAtEnd() {
        return currentNodeIndex == route.nodes().length - 1;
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
                "route=" + route + ", " +
                "currentNode=" + currentNodeIndex + ", " +
                "supplies=" + supplies + ", " +
                "cargo=" + cargo + ']';
    }

}

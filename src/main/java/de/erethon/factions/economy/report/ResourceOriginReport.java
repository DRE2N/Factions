package de.erethon.factions.economy.report;

import org.jetbrains.annotations.NotNull;

import java.util.Map;

/**
 * Where the production of one good came from.
 *
 * @param sites   what each building made, by the ID of its site and before any factor
 * @param nodes   what the resource nodes of the alliance added
 * @param added   what modifiers of the good itself added or took away
 * @param factors what all of it was multiplied by
 */
public record ResourceOriginReport(@NotNull Map<String, Double> sites, double nodes, double added, @NotNull Factors factors) {

    /**
     * @param town    policies, the town charter's general bonus and buildings
     * @param charter the town charter's bonus for this good
     * @param edicts  edicts of the emperor
     * @param upkeep  below one if the town could not pay for its land
     */
    public record Factors(double town, double charter, double edicts, double upkeep) {
        public double total() {
            return town * charter * edicts * upkeep;
        }
    }

    public double base() {
        return sites.values().stream().mapToDouble(Double::doubleValue).sum() + nodes;
    }
}

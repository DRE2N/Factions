package de.erethon.factions.region.living;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/** Picks the contracts of a day out of everything that could be one. */
final class ContractPlanner {

    record Offer(@NotNull Contract contract, double weight) {
    }

    private ContractPlanner() {
    }

    /** Keeps to the numbers of the rules where the offers allow it, and mixes tasks, regions and levels. The same seed gives the same contracts. */
    static @NotNull List<Contract> plan(@NotNull List<Offer> offers, @NotNull LivingConfig.ContractRules rules, long seed) {
        Random random = new Random(seed);
        int amount = rules.home() + rules.foreign();
        int[] sides = {rules.home(), rules.foreign()};
        int[] groups = {rules.solo(), Math.max(0, amount - rules.solo() - rules.group()), rules.group()};
        Map<Contract.Task, Integer> tasks = new HashMap<>();
        Map<Integer, Integer> regions = new HashMap<>();
        Map<LivingConfig.Band, Integer> levels = new HashMap<>();
        Set<Integer> sites = new HashSet<>();
        List<Offer> left = new ArrayList<>(offers);
        Map<Offer, Double> luck = new HashMap<>();
        left.forEach(offer -> luck.put(offer, 0.5 + random.nextDouble()));
        List<Contract> chosen = new ArrayList<>();
        while (chosen.size() < amount) {
            Offer best = null;
            double bestScore = -1;
            for (Offer offer : left) {
                Contract contract = offer.contract();
                if (contract.task() != Contract.Task.DELIVER && sites.contains(contract.site())) continue;
                double score = offer.weight() * luck.get(offer);
                if (sides[contract.foreign() ? 1 : 0] <= 0) score *= 0.01;
                if (groups[group(contract)] <= 0) score *= 0.05;
                score /= 1 + 3 * tasks.getOrDefault(contract.task(), 0);
                score /= 1 + regions.getOrDefault(contract.region(), 0);
                if (contract.minLevel() > 0) {
                    LivingConfig.Band band = rules.band(contract.minLevel());
                    // Everyone can do the lowest ones, but beginners nothing else.
                    score /= 1 + (band == rules.bands().getFirst() ? 1 : 3) * levels.getOrDefault(band, 0);
                }
                if (score > bestScore) {
                    best = offer;
                    bestScore = score;
                }
            }
            if (best == null) break;
            left.remove(best);
            Contract contract = best.contract();
            chosen.add(contract);
            sides[contract.foreign() ? 1 : 0]--;
            groups[group(contract)]--;
            tasks.merge(contract.task(), 1, Integer::sum);
            regions.merge(contract.region(), 1, Integer::sum);
            if (contract.minLevel() > 0) levels.merge(rules.band(contract.minLevel()), 1, Integer::sum);
            if (contract.task() != Contract.Task.DELIVER) sites.add(contract.site());
        }
        return chosen;
    }

    private static int group(Contract contract) {
        return contract.players() > 1 ? 2 : contract.solo() ? 0 : 1;
    }
}

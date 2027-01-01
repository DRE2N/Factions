package de.erethon.factions.economy;

import de.erethon.bedrock.chat.MessageUtil;
import de.erethon.factions.Factions;
import de.erethon.factions.building.Building;
import de.erethon.factions.building.BuildSite;
import de.erethon.factions.building.BuildingEffect;
import de.erethon.factions.building.attributes.FactionAttribute;
import de.erethon.factions.building.attributes.FactionAttributeModifier;
import de.erethon.factions.building.attributes.FactionResourceAttribute;
import de.erethon.factions.building.effects.ResourceChainEffect;
import de.erethon.factions.economy.population.HappinessModifier;
import de.erethon.factions.economy.population.PopulationLevel;
import de.erethon.factions.economy.population.PopulationNeeds;
import de.erethon.factions.economy.population.entities.Revolutionary;
import de.erethon.factions.economy.report.BuildingUnlockReport;
import de.erethon.factions.economy.report.EconomyCycleReport;
import de.erethon.factions.economy.report.PopulationLevelReport;
import de.erethon.factions.economy.report.ProductionChainReport;
import de.erethon.factions.economy.report.ResourceFlowReport;
import de.erethon.factions.economy.report.ResourceOriginReport;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.economy.resource.ResourceCategory;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.region.LazyChunk;
import de.erethon.factions.util.FLogger;
import net.kyori.adventure.text.Component;
import org.bukkit.World;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

/**
 * Handles the economy for a faction by processing resource production,
 * consumption by the population, calculation of overall satisfaction,
 * generation of tax revenue, and the leveling up/down of population and faction.
 * <p>
 * The economy cycle is executed in several steps:
 * <ol>
 *   <li>Buildings are processed to adjust resource production.</li>
 *   <li>Resources are produced.</li>
 *   <li>Each population level consumes new and stored resources based on its defined needs, generating a satisfaction ratio (0.0–1.0) per resource.</li>
 *   <li>What is left of the production is added to the faction's storage, up to its limit.</li>
 *   <li>The overall satisfaction for each population level is computed as a weighted average (using the weights defined in the population level).</li>
 *   <li>Tax revenue is then generated per citizen, scaled by the satisfaction value.</li>
 *   <li>Population levels are adjusted (leveled up or down) based on satisfaction and housing constraints.</li>
 *   <li>The faction's level is updated if it meets the criteria.</li>
 *   <li>If unrest builds up (from unhappy citizens), a revolt is spawned in the faction's core region.</li>
 * </ol>
 * </p>
 *
 * @author Malfrador
 */
public class FEconomy {

    private final static double MONEY_PER_CITIZEN = 10.0;
    private static final double VARIETY_BONUS_FACTOR = 0.01; // Bonus per distinct resource
    private static final double POPULATION_GROWTH_HAPPINESS_THRESHOLD = 0.75;
    private static final double POPULATION_GROWTH_HAPPINESS_EPSILON = 0.005;
    private static final double POPULATION_GROWTH_RATE = 0.10;
    private static final double MAX_PERCENTAGE_TO_LEVEL_DOWN = 0.1; // Percentage of citizens that can level down in one cycle
    private static final double DEMOTION_EVENT_BASE_PENALTY_PER_CITIZEN = 0.1; // Base penalty for leveling down
    private static final double HAPPINESS_THRESHOLD_FOR_UNREST_DECAY = 0.6; // How high happiness needs to be to decay unrest
    private static final double BASE_UNREST_DECAY_RATE = 0.05; // Base decay rate
    private static final double ADDITIONAL_DECAY_BONUS_AT_MAX_HAPPINESS = 0.08; // Bonus decay rate at max happiness
    private static final double MAX_UNREST_FOR_PENALTY_CALC = 50.0; // Unrest beyond this value doesn't increase the penalty
    private static final double MAX_HAPPINESS_PENALTY_FROM_UNREST = 0.25; // Max happiness reduction (e.g., -0.25 happiness)
    private static final double UNREST_PENALTY_EFFECTIVENESS_THRESHOLD = 1.0;
    private static final double MAX_UNREST_LEVEL = 30.0;
    private static final double CALM_BELOW = 0.05; // Shown as 0.0 to players, so it has to count as none
    public static final double REVOLT_THRESHOLD = 25.0; // Unrest level at which a revolt is triggered
    public static final long REVOLT_RETRY_MILLIS = 5 * 60_000L; // How long a town is left alone after a revolt found no place to start
    public final static double UNREST_SPAWN_MULTIPLIER = 1.2; // How many revolutionaries spawn per unrest point
    private static final int REVOLT_HOTSPOT_RADIUS = 1;
    private static final int MAX_REVOLT_EPICENTER_RETRIES = 10;
    public final static double UNREST_REDUCTION_FOR_REVOLUTIONARY_DEATH = 1.0;

    public final static String TAX_CURRENCY = "herone"; // The currency used for faction taxes

    private final Faction faction;
    private final FStorage storage;
    private final Set<HappinessModifier> happinessModifiers = new HashSet<>();

    /**
     * Stores the per-resource satisfaction ratios (0.0 to 1.0) for each population level.
     * This is calculated during resource consumption.
     */
    private final Map<PopulationLevel, Map<Resource, Double>> resourceSatisfaction = new HashMap<>();
    /**
     * Stores the last consumption values for each population level. This is mostly for user feedback.
     */
    private final Map<PopulationLevel, Map<Resource, Double>> lastConsumption = new HashMap<>();
    /**
     * Stores the last production values for each resource. This is mostly for user feedback.
     */
    private final Map<Resource, Double> lastProduction = new HashMap<>();
    private EconomyCycleReport lastReport = new EconomyCycleReport();
    private final EconomyHistory history = new EconomyHistory();
    private EconomyCycleReport currentReport = new EconomyCycleReport();
    private double lastUpkeepCost = 0;
    private double lastUpkeepFactor = 1;
    private boolean lastUpkeepPaid = true;
    /** What each building made at this payday, by the ID of its site. */
    private final Map<Resource, Map<String, Double>> currentSiteProduction = new EnumMap<>(Resource.class);
    private final Map<Resource, Double> currentNodes = new EnumMap<>(Resource.class);
    private final Map<Resource, Double> currentRawProduction = new EnumMap<>(Resource.class);
    private final Map<Resource, Double> currentAcceptedProduction = new EnumMap<>(Resource.class);
    private final Map<Resource, Double> currentLostProduction = new EnumMap<>(Resource.class);
    private final Map<PopulationLevel, Map<Resource, Double>> currentRequiredConsumption = new EnumMap<>(PopulationLevel.class);
    private final Map<PopulationLevel, Double> currentBaseSatisfaction = new EnumMap<>(PopulationLevel.class);
    private final Map<PopulationLevel, Double> currentVarietyBonus = new EnumMap<>(PopulationLevel.class);
    private final Map<PopulationLevel, Double> currentModifierBonus = new EnumMap<>(PopulationLevel.class);
    private final Map<PopulationLevel, Double> currentTargetHappiness = new EnumMap<>(PopulationLevel.class);
    private final Map<PopulationLevel, Double> currentTaxRevenue = new EnumMap<>(PopulationLevel.class);
    private final Map<PopulationLevel, Integer> currentPromotions = new EnumMap<>(PopulationLevel.class);
    private final Map<PopulationLevel, Integer> currentDemotions = new EnumMap<>(PopulationLevel.class);
    private final Map<PopulationLevel, List<String>> currentLevelUpBlockers = new EnumMap<>(PopulationLevel.class);
    private final Map<PopulationLevel, List<String>> currentLevelDownRisks = new EnumMap<>(PopulationLevel.class);

    /**
     * Constructs the economy system for a given faction.
     *
     * @param faction The faction for which the economy is managed.
     * @param storage The storage system that tracks available resources.
     */
    public FEconomy(Faction faction, FStorage storage) {
        this.faction = faction;
        this.storage = storage;
    }

    /** Adds the raw goods of the resource nodes the town's alliance holds in war regions. */
    private void addResourceNodeProduction() {
        Factions plugin = Factions.get();
        if (plugin == null || plugin.getWarCampaign() == null) {
            return;
        }
        for (Map.Entry<Resource, Integer> entry : plugin.getWarCampaign().getNodeProduction(faction).entrySet()) {
            FactionResourceAttribute attribute = faction.getOrCreateAttribute(entry.getKey().name(), FactionResourceAttribute.class,
                    () -> new FactionResourceAttribute(entry.getKey(), 0.0));
            attribute.setBaseValue(attribute.getBaseValue() + entry.getValue());
            currentNodes.merge(entry.getKey(), entry.getValue().doubleValue(), Double::sum);
            FLogger.ECONOMY.detail("[" + faction.getName() + "] Resource nodes add " + entry.getValue() + " " + entry.getKey().getId());
        }
    }

    /**
     * The payday of the faction. Buildings work and goods are produced only once their upkeep is really paid, so this can take a few ticks.
     *
     * @param then what follows after everything is done
     */
    public void doEconomyCalculations(@NotNull Runnable then) {
        faction.setUnrestLevel(sanitizeUnrest(faction.getUnrestLevel()));
        resetCycleState();
        // Reset all modifiers for the resources. Buildings will add their own modifiers in the payday cycle.
        for (Map.Entry<String, FactionAttribute> entry : faction.getAttributes().entrySet()) {
            if (entry.getValue() instanceof FactionResourceAttribute attribute) {
                attribute.setBaseValue(0.0);
                Set<FactionAttributeModifier> toRemove = new HashSet<>();
                for (FactionAttributeModifier modifier : attribute.getModifiers()) {
                    if (modifier.isPaydayPersistent()) {
                        continue;
                    }
                    toRemove.add(modifier);
                }
                toRemove.forEach(attribute::removeModifier);
            }
        }

        // Pre-payday building effects
        for (BuildSite site : faction.getFactionBuildings()) {
            site.onPrePayday();
        }
        List<CompletableFuture<?>> upkeep = new ArrayList<>();
        for (BuildSite site : faction.getFactionBuildings()) {
            upkeep.addAll(site.payUpkeep());
        }
        after(CompletableFuture.allOf(upkeep.toArray(CompletableFuture[]::new)), ignored -> {
            doBuildingStuff();
            addResourceNodeProduction();
            Factions.get().getTownCharters().sync(faction);
            payTerritoryUpkeep(factor -> {
                lastUpkeepFactor = factor;
                produceAndConsume();
                then.run();
            });
        });
    }

    /** Goes on once the economy has answered, unless the faction is gone by then. */
    private void after(CompletableFuture<?> booking, Consumer<@Nullable Throwable> next) {
        Factions plugin = Factions.get();
        plugin.getPayments().after(booking, error -> {
            if (plugin.getFactionCache().getById(faction.getId()) == faction) {
                next.accept(error);
            }
        });
    }

    private void produceAndConsume() {
        CycleGoods goods = new CycleGoods();
        // Produce resources from buildings. We do this via modifiers so that we can have production chains
        for (Map.Entry<String, FactionAttribute> entry : faction.getAttributes().entrySet()) {
            if (entry.getValue() instanceof FactionResourceAttribute attribute) {
                Resource resource = attribute.getResource();
                ResourceOriginReport.Factors factors = getProductionFactors(resource);
                double unscaled = attribute.apply().getValue();
                double amount = unscaled * factors.total();
                Map<String, Double> sites = Map.copyOf(currentSiteProduction.getOrDefault(resource, Map.of()));
                if (unscaled != 0 || !sites.isEmpty()) {
                    currentReport.origins().put(resource, new ResourceOriginReport(sites, currentNodes.getOrDefault(resource, 0.0),
                            unscaled - attribute.getBaseValue(), factors));
                }
                currentRawProduction.put(resource, amount);
                goods.produce(resource, amount);
            }
        }

        // The population uses the new goods first, so that a full storage stays full
        calculatePopulationConsumption(goods);
        storeProduction(goods);
        calculatePopulationHappiness();
        calculateTaxRevenue();
        calculatePopulationLevels();
        calculateFactionLevel();
        evaluateHousingUpgradeReadiness();
        buildCycleReport();
        lastReport = currentReport;
        history.capture(lastReport);
        faction.saveData();
    }

    /** Puts what the population left over into the storage. Whatever does not fit is lost. */
    private void storeProduction(CycleGoods goods) {
        for (Map.Entry<Resource, Double> entry : currentRawProduction.entrySet()) {
            Resource resource = entry.getKey();
            double amount = entry.getValue();
            int before = storage.getResource(resource);
            storage.addResource(resource, goods.left(resource));
            double accepted = goods.used(resource) + storage.getResource(resource) - before;
            double lost = Math.max(0, amount - accepted);
            lastProduction.put(resource, accepted);
            currentAcceptedProduction.put(resource, accepted);
            currentLostProduction.put(resource, lost);
            FLogger.ECONOMY.detail("[" + faction.getName() + "] Produced " + amount + " of " + resource.name() + " (accepted " + accepted + ", lost " + lost + ")");
        }
    }

    /**
     * Charges herone for land beyond the free regions.
     *
     * @param then gets the production factor for this cycle: 1 when paid or free, otherwise reduced by the configured penalty
     */
    private void payTerritoryUpkeep(DoubleConsumer then) {
        EconomyRules.Upkeep upkeep = Factions.get().getEconomyRules().upkeep();
        EconomyRules.Disbanding disbanding = Factions.get().getEconomyRules().disbanding();
        double cost = Math.round(upkeep.cost(faction.getRegions().size()) * Math.max(0, faction.getAttributeValue("upkeep_rate", 1.0)));
        long inactive = disbanding.enabled() ? faction.getInactiveMillis() : 0;
        boolean abandoned = disbanding.enabled() && inactive >= disbanding.inactiveMillis();
        if (abandoned) {
            cost = Math.round(Math.max(cost, disbanding.minimumUpkeep()) * disbanding.escalation(inactive));
        }
        lastUpkeepCost = cost;
        lastUpkeepPaid = true;
        if (cost <= 0) {
            then.accept(1.0);
            return;
        }
        double price = cost;
        CompletableFuture<Boolean> payment = faction.getFAccount().withdraw(price, TAX_CURRENCY, "Territory upkeep for " + faction.getName(), null);
        after(payment, error -> {
            if (error == null && payment.join()) {
                FLogger.ECONOMY.detail("[" + faction.getName() + "] Paid " + price + " territory upkeep.");
                then.accept(1.0);
                return;
            }
            lastUpkeepPaid = false;
            // Nobody loses their town because the economy does not work
            if (abandoned && (error == null || !faction.getFAccount().canAfford(price, TAX_CURRENCY))) {
                FLogger.ECONOMY.log("[" + faction.getName() + "] Inactive for " + inactive / 86_400_000L + " days and cannot pay upkeep; disbanding.");
                disbandSoon();
                then.accept(0);
                return;
            }
            FLogger.ECONOMY.log("[" + faction.getName() + "] Could not pay " + price + " territory upkeep; production reduced.");
            then.accept(1.0 - upkeep.unpaidProductionPenalty());
        });
    }

    private void disbandSoon() {
        if (!Factions.get().isEnabled()) {
            return; // The server stops, so with the next payday
        }
        org.bukkit.Bukkit.getScheduler().runTask(Factions.get(), () -> {
            if (Factions.get().getFactionCache().getById(faction.getId()) != null) {
                faction.disband(de.erethon.factions.event.FactionDisbandEvent.Reason.INACTIVE);
            }
        });
    }

    /** What everything the town makes of a good is multiplied by. */
    public @NotNull ResourceOriginReport.Factors getProductionFactors(@NotNull Resource resource) {
        return new ResourceOriginReport.Factors(faction.getAttributeValue("production_rate", 1.0),
                Factions.get().getTownCharters().productionFactor(faction, resource),
                de.erethon.factions.war.edict.EdictService.factor(de.erethon.factions.war.edict.EdictEffect.PRODUCTION, faction.getAlliance()),
                lastUpkeepFactor);
    }

    public double getLastUpkeepCost() {
        return lastUpkeepCost;
    }

    public boolean isLastUpkeepPaid() {
        return lastUpkeepPaid;
    }

    private void resetCycleState() {
        lastProduction.clear();
        lastConsumption.clear();
        resourceSatisfaction.clear();
        currentReport = new EconomyCycleReport();
        currentReport.unrestBefore(faction.getUnrestLevel());
        currentSiteProduction.clear();
        currentNodes.clear();
        currentRawProduction.clear();
        currentAcceptedProduction.clear();
        currentLostProduction.clear();
        currentRequiredConsumption.clear();
        currentBaseSatisfaction.clear();
        currentVarietyBonus.clear();
        currentModifierBonus.clear();
        currentTargetHappiness.clear();
        currentTaxRevenue.clear();
        currentPromotions.clear();
        currentDemotions.clear();
        currentLevelUpBlockers.clear();
        currentLevelDownRisks.clear();
        for (PopulationLevel level : PopulationLevel.values()) {
            currentLevelUpBlockers.put(level, new ArrayList<>());
            currentLevelDownRisks.put(level, new ArrayList<>());
            currentPromotions.put(level, 0);
            currentDemotions.put(level, 0);
        }
    }

    /**
     * Processes the payday effects of each building.
     * This allows buildings to affect production and other economy-related parameters.
     */
    private void doBuildingStuff() {
        for (BuildSite site : faction.getFactionBuildings()) {
            Map<Resource, Double> before = productionSoFar();
            site.onPayday();
            productionSoFar().forEach((resource, amount) -> {
                double made = amount - before.getOrDefault(resource, 0.0);
                if (made != 0) currentSiteProduction.computeIfAbsent(resource, ignored -> new HashMap<>()).put(site.getUUIDString(), made);
            });
        }
    }

    private Map<Resource, Double> productionSoFar() {
        Map<Resource, Double> result = new EnumMap<>(Resource.class);
        for (FactionAttribute attribute : faction.getAttributes().values()) {
            if (attribute instanceof FactionResourceAttribute goods) result.merge(goods.getResource(), goods.getBaseValue(), Double::sum);
        }
        return result;
    }

    /**
     * Calculates resource consumption for each population level.
     * <p>
     * For every population level:
     * <ul>
     *   <li>Compute the required amount of each resource (consumption per citizen * number of citizens).</li>
     *   <li>Determine the satisfaction ratio as (available / required), clamped to 1.0.</li>
     *   <li>Consume the resources (up to the required amount) and log the consumption.</li>
     *   <li>Store the satisfaction ratios for later use in happiness and tax calculations.</li>
     * </ul>
     * </p>
     */
    private void calculatePopulationConsumption(CycleGoods goods) {
        ToIntFunction<Resource> stock = resource -> storage.getResource(resource) + goods.left(resource);
        for (PopulationLevel level : PopulationLevel.values()) {
            int currentPop = faction.getPopulation(level);
            Map<Resource, Double> satisfactionMap = new HashMap<>();
            Map<Resource, Double> requiredMap = new HashMap<>();
            for (Resource resource : level.getResources()) {
                double consumptionPerPop = level.getResourceConsumption(resource).consumptionPerPop();
                double required = consumptionPerPop * currentPop;
                double available = PopulationNeeds.available(resource, stock);
                double satisfaction = (required > 0) ? Math.min(1.0, available / required) : 1.0;
                satisfactionMap.put(resource, satisfaction);
                requiredMap.put(resource, required);
                // Consume resource up to the required amount
                for (var entry : PopulationNeeds.consumption(resource, (int) required, stock).entrySet()) {
                    storage.removeResource(entry.getKey(), goods.use(entry.getKey(), entry.getValue()));
                    lastConsumption.computeIfAbsent(level, k -> new HashMap<>()).merge(entry.getKey(),
                            entry.getValue().doubleValue(), Double::sum);
                }
                FLogger.ECONOMY.detail("[" + faction.getName() + "] Consumed " + Math.min(available, required)
                        + " of " + resource.name() + " for " + currentPop + " " + level.name()
                        + " population. Satisfaction: " + satisfaction + " Available: " + available + " / Required: " + required);
            }
            resourceSatisfaction.put(level, satisfactionMap);
            currentRequiredConsumption.put(level, requiredMap);
        }
    }

    /**
     * Calculates and updates the overall happiness of each population level within the faction.
     * <p>
     * The happiness value is determined using the following factors:
     * <ul>
     *     <li><b>Base Satisfaction:</b> A weighted average of resource satisfaction ratios,
     *         where each required resource contributes based on its importance.</li>
     *     <li><b>Additional Modifiers:</b> Effects from external happiness modifiers
     *         (e.g., buildings, events, faction-wide effects).</li>
     *     <li><b>Variety Bonus:</b> A satisfaction boost based on how many distinct resources
     *         from each {@link ResourceCategory} are provided. The bonus is calculated as:
     *         <pre>
     *             variety_bonus = (distinct_resources / min_variety) * VARIETY_BONUS_FACTOR
     *         </pre>
     *         where min_variety is the minimum number of distinct resources required for full variety.</li>
     * </ul>
     */
    private void calculatePopulationHappiness() {
        for (PopulationLevel level : PopulationLevel.values()) {
            if (faction.getPopulation(level) == 0) {
                faction.setHappiness(level, 0.0); // Just so there is always a value here
                resourceSatisfaction.put(level, new HashMap<>());
                continue;
            }
            Map<Resource, Double> satisfactionMap = resourceSatisfaction.getOrDefault(level, new HashMap<>());
            double weightedSum = 0;
            double totalWeight = 0;
            for (Resource resource : level.getResources()) {
                double weight = level.getSatisfactionWeight(resource);
                double resSat = satisfactionMap.getOrDefault(resource, 0.0);
                weightedSum += weight * resSat;
                totalWeight += weight;
            }
            // Will be between 0.0 and 1.0
            double baseSatisfaction = (totalWeight > 0) ? weightedSum / totalWeight : 1.0;
            if (Double.isNaN(baseSatisfaction)) {
                FLogger.WARN.log(String.format("[%s] Base satisfaction for %s is NaN. Defaulting to 0.", faction.getName(), level.name()));
                baseSatisfaction = 0.0;
            }

            double additionalModifiers = 0;
            for (HappinessModifier modifier : happinessModifiers) {
                additionalModifiers += modifier.getModifier(level);
            }
            double totalVarietyBonus = calculateVarietyBonus(level, satisfactionMap);
            if (Double.isNaN(totalVarietyBonus)) {
                FLogger.WARN.log(String.format("[%s] Variety bonus for %s is NaN. Defaulting to 0.", faction.getName(), level.name()));
                totalVarietyBonus = 0.0;
            }
            double rawHappiness = baseSatisfaction + additionalModifiers + totalVarietyBonus;

            double currentFactionUnrest = faction.getUnrestLevel();
            if (currentFactionUnrest > UNREST_PENALTY_EFFECTIVENESS_THRESHOLD) {
                double effectiveUnrest = Math.min(currentFactionUnrest, MAX_UNREST_FOR_PENALTY_CALC) - UNREST_PENALTY_EFFECTIVENESS_THRESHOLD;
                double effectiveRange = MAX_UNREST_FOR_PENALTY_CALC - UNREST_PENALTY_EFFECTIVENESS_THRESHOLD;

                double unrestFactor = 0.0;
                if (effectiveRange > 0) {
                    unrestFactor = Math.max(0.0, effectiveUnrest / effectiveRange);
                } else if (effectiveUnrest > 0) { // If threshold == max, any unrest above threshold gives full penalty
                    unrestFactor = 1.0;
                }

                double unrestHappinessPenalty = unrestFactor * MAX_HAPPINESS_PENALTY_FROM_UNREST;

                if (!Double.isNaN(rawHappiness)) {
                    rawHappiness -= unrestHappinessPenalty;
                }

                if (unrestHappinessPenalty > 0) {
                    FLogger.ECONOMY.detail(String.format("[%s] Applied unrest happiness penalty of %.3f to %s (Faction Unrest: %.2f)",
                            faction.getName(), unrestHappinessPenalty, level.name(), currentFactionUnrest));
                }
            }

            double finalHappiness = Math.max(0.0, Math.min(1.0, rawHappiness));
            currentBaseSatisfaction.put(level, baseSatisfaction);
            currentVarietyBonus.put(level, totalVarietyBonus);
            currentModifierBonus.put(level, additionalModifiers);
            currentTargetHappiness.put(level, finalHappiness);

            double currentHappiness = faction.getHappiness(level);
            double newHappiness = currentHappiness + (finalHappiness - currentHappiness) * 0.25; // Slow change so it doesn't spike too much
            faction.setHappiness(level, newHappiness);
            FLogger.ECONOMY.detail(String.format("[%s] Happiness for %s: Base=%.2f, Modifiers=%.2f, VarietyBonus=%.2f -> Raw=%.2f -> Final=%.2f",
                    faction.getName(),
                    level.name(),
                    baseSatisfaction,
                    additionalModifiers,
                    totalVarietyBonus,
                    rawHappiness,
                    finalHappiness));
        }
    }

    /**
     * Calculates and collects tax revenue based on population happiness.
     * <p>
     * Revenue is based on the final, clamped happiness value for each population level,
     * which incorporates base resource satisfaction, variety bonuses, and all other
     * multiplicative happiness modifiers.
     * </p>
     * <pre>
     *     revenue = population * MONEY_PER_CITIZEN * final_happiness
     * </pre>
     */
    private void calculateTaxRevenue() {
        double totalTaxRevenue = 0.0;
        for (PopulationLevel level : PopulationLevel.values()) {
            int population = faction.getPopulation(level);
            double happinessForTax = faction.getHappiness(level);
            if (Double.isNaN(happinessForTax)) {
                FLogger.WARN.log(String.format("[%s] Happiness for tax calculation for %s is NaN. Tax revenue for this level will be 0.", faction.getName(), level.name()));
                happinessForTax = 0.0;
            }

            double revenue = population * MONEY_PER_CITIZEN * happinessForTax * Math.max(0, faction.getAttributeValue("tax_income", 1.0));
            totalTaxRevenue += revenue;
            currentTaxRevenue.put(level, revenue);
            if (Double.isNaN(totalTaxRevenue)) {
                FLogger.WARN.log(String.format("[%s] Total tax revenue became NaN. Setting to 0.", faction.getName()));
                totalTaxRevenue = 0.0;
            }


            FLogger.ECONOMY.detail(String.format("[%s] Taxation: Population level %s: Pop=%d, Happiness=%.3f -> Tax Revenue=%.2f",
                    faction.getName(),
                    level.name(),
                    population,
                    happinessForTax,
                    revenue));
        }
        faction.getFAccount().deposit(Math.round(totalTaxRevenue), TAX_CURRENCY, "Tax revenue for " + faction.getName(), null);
        currentReport.totalTaxRevenue(totalTaxRevenue);
        FLogger.ECONOMY.detail(String.format("[%s] Collected %.2f money in taxes.",
                faction.getName(),
                totalTaxRevenue));
    }

    private double calculateVarietyBonus(PopulationLevel level, Map<Resource, Double> satisfactionMap) {
        double totalVarietyBonus = 0.0;
        for (ResourceCategory category : ResourceCategory.values()) {
            Set<Resource> categoryResources = category.getResources();
            Set<Resource> levelCategoryResources = level.getResources().stream()
                    .filter(categoryResources::contains)
                    .collect(Collectors.toSet());
            if (!levelCategoryResources.isEmpty()) {
                long varietyCount = levelCategoryResources.stream()
                        .filter(res -> satisfactionMap.getOrDefault(res, 0.0) > 0)
                        .count();
                double minVarietyForLevel = level.getMinimumVariety();
                double varietyRatio = 0.0;
                if (minVarietyForLevel > 0) { // Only calculate a ratio if a minimum is defined
                    varietyRatio = Math.min(1.0, (double) varietyCount / minVarietyForLevel);
                }
                double categoryBonus = varietyRatio * VARIETY_BONUS_FACTOR;
                totalVarietyBonus += categoryBonus;
            }
        }
        return totalVarietyBonus;
    }

    /**
     * Adjusts the population levels based on satisfaction and resource availability.
     * <p>
     * For each population level:
     * <ul>
     *   <li>If resource availability and housing allow, citizens can level up to the next population level.</li>
     *   <li>If overall happiness is very low, citizens may level down to the previous level.</li>
     *   <li>The unrest value is adjusted accordingly (reducing unrest when leveling up, increasing when leveling down).</li>
     * </ul>
     * After processing, if total unrest is positive, a revolt may be triggered.
     * </p>
     */
    private void calculatePopulationLevels() {
        double startingUnrest = sanitizeUnrest(faction.getUnrestLevel());
        double unrestDelta = 0.0;
        growPopulationIntoAvailableHousing();
        for (PopulationLevel level : PopulationLevel.values()) {
            int initialPopAtThisLevel = faction.getPopulation(level);
            if (initialPopAtThisLevel == 0) {
                continue;
            }

            PopulationLevel nextLevel = level.above();
            PopulationLevel previousLevel = level.below();

            // --- Attempt to Level Up Population ---
            if (nextLevel != level) {
                int currentPopTryingToLevelUp = faction.getPopulation(level);

                if (currentPopTryingToLevelUp > 0) {
                    boolean canPotentiallyLevelUp = true;

                    // 1. Check Housing Capacity in the Next Level
                    FactionAttribute housingAttr = faction.getAttributes().get("housing_" + nextLevel.name().toLowerCase());
                    int housingStockNextLevel = (housingAttr != null) ? (int) housingAttr.getValue() : 0;
                    int popInNextLevel = faction.getPopulation(nextLevel);
                    int housingCapacityInNextLevel = Math.max(0, housingStockNextLevel - popInNextLevel);

                    if (housingCapacityInNextLevel == 0) {
                        canPotentiallyLevelUp = false;
                        addLevelUpBlocker(level, "housing");
                        FLogger.ECONOMY.detail("[" + faction.getName() + "] No housing capacity in " + nextLevel.name() + " for " + level.name() + " to level up. Needed for pop > " + popInNextLevel + ", available stock: " + housingStockNextLevel);
                    }

                    // 2. Check General Faction/Level Prerequisites
                    if (canPotentiallyLevelUp && !nextLevel.canLevelUp(storage)) {
                        canPotentiallyLevelUp = false;
                        addLevelUpBlocker(level, "prerequisites");
                        FLogger.ECONOMY.detail("[" + faction.getName() + "] Level " + level.name() + " does not meet target-level criteria to level up into " + nextLevel.name() + ".");
                    }

                    // 3. Determine Resource-Based Support Capacity for the Next Level
                    int popSupportedByNextLevelResources = Integer.MAX_VALUE; // Assume infinite if no resource needs
                    if (canPotentiallyLevelUp) {
                        if (nextLevel.getResources().isEmpty()) {
                            // If next level has no specific resource requirements for population, it's not a limiter.
                            FLogger.ECONOMY.detail("[" + faction.getName() + "] Next level " + nextLevel.name() + " has no resource requirements to sustain population.");
                        } else {
                            for (Resource resource : nextLevel.getResources()) {
                                var consumptionInfo = nextLevel.getResourceConsumption(resource);
                                if (consumptionInfo == null) {
                                    FLogger.WARN.log("[" + faction.getName() + "] Missing resource consumption info for " + resource.name() + " at level " + nextLevel.name());
                                    canPotentiallyLevelUp = false;
                                    break;
                                }
                                double minimumInStorageToLevelUp = consumptionInfo.minimumInStorageToLevelUp();

                                // Check 1: Absolute minimum amount of this resource required in storage
                                if (PopulationNeeds.available(resource, storage::getResource) < minimumInStorageToLevelUp) {
                                    canPotentiallyLevelUp = false;
                                    addLevelUpBlocker(level, "resource:" + resource.getId());
                                    FLogger.ECONOMY.detail("[" + faction.getName() + "] Cannot level up to " + nextLevel.name() + ": Insufficient " + resource.name() + " (need " + minimumInStorageToLevelUp + ", have " + storage.getResource(resource) + ").");
                                    break; // Stop checking other resources if one critical minimum is not met
                                }

                                // Check 2: How many new pops can be sustained by this resource's consumption rate
                                double consumptionPerPop = consumptionInfo.consumptionPerPop();
                                if (consumptionPerPop > 0) {
                                    double trulyAvailableForConsumption = Math.max(0, PopulationNeeds.available(resource, storage::getResource) - minimumInStorageToLevelUp);
                                    double popThisResourceCanSupport = Math.floor(trulyAvailableForConsumption / consumptionPerPop);
                                    popSupportedByNextLevelResources = (int) Math.min(popSupportedByNextLevelResources, popThisResourceCanSupport);
                                }
                            }
                        }
                    }

                    if (canPotentiallyLevelUp && popSupportedByNextLevelResources == 0 && !nextLevel.getResources().isEmpty()) {
                        // This means minimums were met, but current stock vs consumption supports 0 new pops.
                        addLevelUpBlocker(level, "sustain_resources");
                        FLogger.ECONOMY.detail("[" + faction.getName() + "] Resources for " + nextLevel.name() + " meet minimums, but cannot sustain any new population based on current stock and consumption rates.");
                        canPotentiallyLevelUp = false; // Cannot sustain anyone new
                    }


                    // 4. Calculate Final Number to Level Up
                    if (canPotentiallyLevelUp) {
                        int numToLevelUp = currentPopTryingToLevelUp; // Start with max available from current level
                        numToLevelUp = Math.min(numToLevelUp, housingCapacityInNextLevel); // Limited by housing
                        if (!nextLevel.getResources().isEmpty() || popSupportedByNextLevelResources != Integer.MAX_VALUE) {
                            // Calculate how many *additional* people the resources can support at the next level
                            int additionalResourceSupportedCapacity = Math.max(0, popSupportedByNextLevelResources - popInNextLevel);
                            numToLevelUp = Math.min(numToLevelUp, additionalResourceSupportedCapacity);
                        }
                        numToLevelUp = Math.max(0, numToLevelUp); // Ensure it's not negative

                        if (numToLevelUp > 0) {
                            faction.getPopulation().put(level, currentPopTryingToLevelUp - numToLevelUp);
                            faction.getPopulation().put(nextLevel, popInNextLevel + numToLevelUp);
                            currentPromotions.put(level, currentPromotions.getOrDefault(level, 0) + numToLevelUp);

                            double unrestImpactFromTierChange = numToLevelUp * (nextLevel.getUnrestMultiplier() - level.getUnrestMultiplier());
                            unrestDelta += unrestImpactFromTierChange;

                            FLogger.ECONOMY.detail(String.format("[%s] Leveled up %d from %s (remaining: %d) to %s (total: %d). Unrest change: %.2f",
                                    faction.getName(), numToLevelUp,
                                    level.name(), faction.getPopulation(level),
                                    nextLevel.name(), faction.getPopulation(nextLevel),
                                    unrestImpactFromTierChange));
                        } else {
                            FLogger.ECONOMY.detail("[" + faction.getName() + "] Conditions evaluated for " + level.name() + " to level up to " + nextLevel.name() + ", but calculated numToLevelUp is 0. (PopToTry: " + currentPopTryingToLevelUp + ", HousingCap: " + housingCapacityInNextLevel + ", ResSupported: " + (popSupportedByNextLevelResources == Integer.MAX_VALUE ? "N/A" : popSupportedByNextLevelResources) + ")");
                        }
                    }
                }
            }

            // --- Attempt to Level Down Population  ---
            int currentPopForLevelDown = faction.getPopulation(level); // Re-fetch current pop at this level, as it might have decreased due to level-ups
            if (previousLevel != level && currentPopForLevelDown > 0) {
                double happiness = faction.getHappiness(level);
                boolean needsToLevelDown = false;
                int popToLevelDown = 0;

                double levelDownThreshold = 0.15;
                if (happiness < levelDownThreshold && Factions.get().getEconomyRules().offlineSafe()) {
                    // Unmet needs only cost tax and promotions; citizens stay where they are.
                    addLevelDownRisk(level, "low_happiness");
                } else if (happiness < levelDownThreshold) {
                    needsToLevelDown = true;
                    addLevelDownRisk(level, "low_happiness");
                    double severity = (levelDownThreshold - happiness) / levelDownThreshold; // Ranges from 0 (basically fine) to 1 (at 0 happiness)

                    popToLevelDown = (int) Math.ceil(currentPopForLevelDown * severity * MAX_PERCENTAGE_TO_LEVEL_DOWN);

                    popToLevelDown = Math.max(1, popToLevelDown); // Ensure at least one levels down if trigger met and pop > 0
                    popToLevelDown = Math.min(popToLevelDown, currentPopForLevelDown);
                }

                if (needsToLevelDown && popToLevelDown > 0) {
                    faction.getPopulation().put(level, currentPopForLevelDown - popToLevelDown);
                    faction.getPopulation().put(previousLevel, faction.getPopulation(previousLevel) + popToLevelDown);
                    currentDemotions.put(level, currentDemotions.getOrDefault(level, 0) + popToLevelDown);

                    double unrestImpactFromTierChange = popToLevelDown * (previousLevel.getUnrestMultiplier() - level.getUnrestMultiplier());
                    double demotionEventPenalty = popToLevelDown * DEMOTION_EVENT_BASE_PENALTY_PER_CITIZEN;

                    double totalUnrestChangeFromDemotion = unrestImpactFromTierChange + demotionEventPenalty;
                    unrestDelta += totalUnrestChangeFromDemotion;

                    FLogger.ECONOMY.detail(String.format("[%s] Leveled down %d from %s (remaining: %d) to %s (total: %d) due to low happiness (%.2f). Unrest change: +%.2f (TierShift: %.2f, EventPenalty: %.2f)",
                            faction.getName(), popToLevelDown,
                            level.name(), faction.getPopulation(level),
                            previousLevel.name(), faction.getPopulation(previousLevel),
                            happiness, totalUnrestChangeFromDemotion, unrestImpactFromTierChange, demotionEventPenalty));
                }
            }
        }

        double totalUnrest = startingUnrest + (unrestDelta * faction.getAttributeValue("unrest_multiplier", 1.0));
        totalUnrest = sanitizeUnrest(totalUnrest);
        faction.setUnrestLevel(totalUnrest);

        // Decay after calculating the new unrest level
        applyUnrestDecay();
        totalUnrest = faction.getUnrestLevel();
        currentReport.unrestAfter(totalUnrest);

        // Spawn Revolt if unrest is significant
        boolean anyoneHome = faction.audiences().iterator().hasNext();
        if (totalUnrest > REVOLT_THRESHOLD && Factions.get().getEconomyRules().offlineSafe() && !anyoneHome) {
            FLogger.ECONOMY.detail(String.format("[%s] Unrest %.2f is above the revolt threshold, but no member is online.", faction.getName(), totalUnrest));
        } else if (totalUnrest > REVOLT_THRESHOLD) {
            int revoltAttempts = Math.min(100, (int) Math.ceil(Math.min(totalUnrest, MAX_UNREST_LEVEL) * UNREST_SPAWN_MULTIPLIER));
            if (revoltAttempts > 0) {
                FLogger.ECONOMY.detail(String.format("[%s] High unrest (%.2f), attempting to spawn revolt with %d attempts.",
                        faction.getName(),
                        totalUnrest,
                        revoltAttempts));
                spawnRevolt(faction, revoltAttempts);
            }
        } else if (totalUnrest > 0) {
            FLogger.ECONOMY.detail(String.format("[%s] Current unrest level is %.2f (below revolt threshold of %.2f).",
                    faction.getName(),
                    totalUnrest,
                    REVOLT_THRESHOLD));
        }
    }

    /**
     * Applies decay to the faction's unrest level if average happiness is high enough.
     * Unrest decays by a percentage of its current value, influenced by overall happiness.
     */
    private void applyUnrestDecay() {
        double currentUnrest = sanitizeUnrest(faction.getUnrestLevel());
        if (currentUnrest <= 0) {
            faction.setUnrestLevel(0);
            return;
        }

        double totalHappinessSum = 0;
        int populatedLevelsCount = 0;
        for (PopulationLevel pLevel : PopulationLevel.values()) {
            if (faction.getPopulation(pLevel) > 0) {
                totalHappinessSum += faction.getHappiness(pLevel);
                populatedLevelsCount++;
            }
        }

        if (populatedLevelsCount == 0) {
            return;
        }
        double averageHappiness = totalHappinessSum / populatedLevelsCount;

        if (averageHappiness > HAPPINESS_THRESHOLD_FOR_UNREST_DECAY) {
            // If threshold is 0.6, averageHappiness 0.8 -> happinessEffectiveness is (0.8-0.6)/(1.0-0.6) = 0.2/0.4 = 0.5
            double happinessEffectiveness = (averageHappiness - HAPPINESS_THRESHOLD_FOR_UNREST_DECAY) / (1.0 - HAPPINESS_THRESHOLD_FOR_UNREST_DECAY);
            happinessEffectiveness = Math.max(0, Math.min(1.0, happinessEffectiveness)); // Clamp between 0 and 1

            double decayRate = BASE_UNREST_DECAY_RATE + (ADDITIONAL_DECAY_BONUS_AT_MAX_HAPPINESS * happinessEffectiveness);

            decayRate *= faction.getAttributeValue("unrest_decay_modifier", 1.0);

            double newUnrest = sanitizeUnrest(decayUnrest(currentUnrest, decayRate));

            if (newUnrest < currentUnrest) {
                faction.setUnrestLevel(newUnrest);
                FLogger.ECONOMY.detail(String.format("[%s] Unrest decayed by %.2f due to happiness (Avg: %.2f). New unrest: %.2f",
                        faction.getName(),
                        (currentUnrest - newUnrest),
                        averageHappiness,
                        newUnrest));
            }
        } else {
            faction.setUnrestLevel(currentUnrest);
            FLogger.ECONOMY.detail(String.format("[%s] Unrest did not decay. Average happiness (%.2f) is below threshold (%.2f).",
                    faction.getName(), averageHappiness, HAPPINESS_THRESHOLD_FOR_UNREST_DECAY));
        }
    }

    /** Shrinks unrest by a share of itself. Without the cutoff it would never reach zero, and any unrest blocks building. */
    static double decayUnrest(double unrest, double rate) {
        double left = unrest - unrest * rate;
        return left < CALM_BELOW ? 0 : left;
    }

    private double sanitizeUnrest(double unrest) {
        if (Double.isNaN(unrest) || Double.isInfinite(unrest)) {
            return MAX_UNREST_LEVEL;
        }
        return Math.max(0.0, Math.min(MAX_UNREST_LEVEL, unrest));
    }

    /**
     * Adjusts the faction's level based on whether it meets the population and building requirements
     * for higher levels.
     */
    private void calculateFactionLevel() {
        FactionLevel previous = faction.getLevel();
        FactionLevel reached = previous;
        for (FactionLevel level : FactionLevel.values()) {
            if (level.hasRequiredPopulationToLevelUpToThis(faction) && level.hasRequiredBuildingsToLevelUpToThis(faction)) {
                reached = level;
            }
        }
        if (reached == previous) {
            return;
        }
        faction.setLevel(reached);
        FLogger.ECONOMY.log("[" + faction.getName() + "] Changed level from " + previous.name() + " to " + reached.name());
        faction.announceLevel(reached.ordinal() > previous.ordinal());
    }

    private void evaluateHousingUpgradeReadiness() {
        List<BuildSite> readyCandidates = new ArrayList<>();
        for (BuildSite site : faction.getFactionBuildings()) {
            if (!site.isActive() || !site.isFinished() || site.isUpgradeReady() || site.isUpgradeInProgress() || site.getUpgradeConfig() == null) {
                continue;
            }
            if (site.getHousingEffect() == null) {
                continue;
            }
            Building target = Factions.get().getBuildingManager().getById(site.getUpgradeConfig().targetBuildingId());
            var targetHousing = target == null ? null : site.getConfiguredHousingEffect(target);
            if (targetHousing == null) {
                site.resetUpgradeSatisfiedPaydays();
                continue;
            }
            PopulationLevel sourceLevel = site.getHousingEffect().getLevel();
            if (sourceLevel.canLevelUp(storage)) {
                site.markUpgradeSatisfiedPayday();
                if (site.getUpgradeSatisfiedPaydays() >= site.getUpgradeRequiredSatisfiedPaydays()) {
                    readyCandidates.add(site);
                }
            } else {
                site.resetUpgradeSatisfiedPaydays();
            }
        }
        if (readyCandidates.isEmpty()) {
            return;
        }
        Collections.shuffle(readyCandidates, new Random());
        BuildSite selected = readyCandidates.get(0);
        selected.markUpgradeReady();
        FLogger.ECONOMY.detail("[" + faction.getName() + "] Housing upgrade ready at " + selected.getBuilding().getId() + " build site " + selected.getUUIDString());
    }

    /**
     * Adds or replaces a happiness modifier that influences overall satisfaction.
     *
     * @param modifier The happiness modifier to add or replace.
     */
    public void addOrReplaceHappinessModifier(HappinessModifier modifier) {
        happinessModifiers.removeIf(m -> m.name().equals(modifier.name()));
        happinessModifiers.add(modifier);
    }

    /**
     * Removes a happiness modifier by its name.
     *
     * @param name The name of the modifier to remove.
     */
    public void removeHappinessModifier(String name) {
        happinessModifiers.removeIf(m -> m.name().equals(name));
    }

    /**
     * Removes a given happiness modifier.
     *
     * @param modifier The modifier to remove.
     */
    public void removeHappinessModifier(HappinessModifier modifier) {
        happinessModifiers.remove(modifier);
    }

    private void growPopulationIntoAvailableHousing() {
        for (PopulationLevel level : PopulationLevel.values()) {
            int population = faction.getPopulation(level);
            int housing = (int) faction.getAttributeValue("housing_" + level.name().toLowerCase(), 0);
            int availableHousing = housing - population;
            if (availableHousing <= 0) {
                continue;
            }
            double happiness = faction.getHappiness(level);
            if (population > 0 && happiness + POPULATION_GROWTH_HAPPINESS_EPSILON < POPULATION_GROWTH_HAPPINESS_THRESHOLD) {
                FLogger.ECONOMY.detail(String.format("[%s] %s population did not grow: happiness %.2f below %.2f.",
                        faction.getName(), level.name(), happiness, POPULATION_GROWTH_HAPPINESS_THRESHOLD));
                continue;
            }
            if (!hasCurrentLevelNeedsForGrowth(level)) {
                FLogger.ECONOMY.detail("[" + faction.getName() + "] " + level.name() + " population did not grow: current needs are not satisfied.");
                continue;
            }
            int baseline = Math.max(10, population);
            int growth = Math.max(1, (int) Math.ceil(baseline * POPULATION_GROWTH_RATE));
            growth = Math.min(growth, availableHousing);
            faction.getPopulation().put(level, population + growth);
            FLogger.ECONOMY.detail("[" + faction.getName() + "] Grew " + level.name() + " population by " + growth + " into available housing (" + (population + growth) + "/" + housing + ").");
        }
    }

    /** Whoever lived in homes that are gone leaves, unless there is room elsewhere in town. */
    public void homesLost(@NotNull PopulationLevel level, int homes) {
        int housing = (int) faction.getAttributeValue("housing_" + level.name().toLowerCase(), 0);
        int homeless = Math.min(homes, faction.getPopulation(level) - housing);
        if (homeless > 0) {
            faction.getPopulation().put(level, faction.getPopulation(level) - homeless);
            FLogger.ECONOMY.detail("[" + faction.getName() + "] " + homeless + " " + level.name() + " left with their homes.");
        }
    }

    private boolean hasCurrentLevelNeedsForGrowth(@NotNull PopulationLevel level) {
        for (Resource resource : level.getResources()) {
            if (resourceSatisfaction.getOrDefault(level, Map.of()).getOrDefault(resource, 0.0) < 1.0) {
                return false;
            }
        }
        return true;
    }

    private void addLevelUpBlocker(@NotNull PopulationLevel level, @NotNull String blocker) {
        currentLevelUpBlockers.computeIfAbsent(level, ignored -> new ArrayList<>());
        if (!currentLevelUpBlockers.get(level).contains(blocker)) {
            currentLevelUpBlockers.get(level).add(blocker);
        }
    }

    private void addLevelDownRisk(@NotNull PopulationLevel level, @NotNull String risk) {
        currentLevelDownRisks.computeIfAbsent(level, ignored -> new ArrayList<>());
        if (!currentLevelDownRisks.get(level).contains(risk)) {
            currentLevelDownRisks.get(level).add(risk);
        }
    }

    private void buildCycleReport() {
        Map<Resource, Double> buildingConsumption = new EnumMap<>(Resource.class);
        for (BuildSite site : faction.getFactionBuildings()) {
            Map<Resource, Integer> inputs = new EnumMap<>(Resource.class);
            Map<Resource, Integer> outputs = new EnumMap<>(Resource.class);
            for (BuildingEffect effect : site.getEffects()) {
                if (effect instanceof ResourceChainEffect chainEffect) {
                    chainEffect.getConsumedResources().forEach((resource, amount) -> inputs.merge(resource, amount, Integer::sum));
                    chainEffect.getProducedResources().forEach((resource, amount) -> outputs.merge(resource, amount, Integer::sum));
                    if (site.isActive()) {
                        chainEffect.getUsedResources().forEach((resource, amount) -> buildingConsumption.merge(resource, (double) amount, Double::sum));
                    }
                }
            }
            if (!inputs.isEmpty() || !outputs.isEmpty()) {
                currentReport.productionChains().add(new ProductionChainReport(
                        site.getUUIDString(),
                        site.getBuilding().getId(),
                        site.isActive() && site.hasResourceInputsAvailable(),
                        Map.copyOf(inputs),
                        Map.copyOf(outputs)
                ));
            }
        }
        for (Resource resource : Resource.values()) {
            double consumed = getLastTotalConsumption(resource) + buildingConsumption.getOrDefault(resource, 0.0);
            double accepted = currentAcceptedProduction.getOrDefault(resource, 0.0);
            double raw = currentRawProduction.getOrDefault(resource, 0.0);
            double lost = currentLostProduction.getOrDefault(resource, 0.0);
            currentReport.resources().put(resource, new ResourceFlowReport(
                    resource,
                    storage.getResource(resource),
                    storage.getResourceLimit(resource),
                    raw,
                    accepted,
                    lost,
                    consumed,
                    accepted - consumed,
                    storage.isFull(resource)
            ));
        }

        for (PopulationLevel level : PopulationLevel.values()) {
            int housing = (int) faction.getAttributeValue("housing_" + level.name().toLowerCase(), 0);
            currentReport.population().put(level, new PopulationLevelReport(
                    level,
                    faction.getPopulation(level),
                    housing,
                    faction.getHappiness(level),
                    currentTargetHappiness.getOrDefault(level, 0.0),
                    currentBaseSatisfaction.getOrDefault(level, 0.0),
                    currentVarietyBonus.getOrDefault(level, 0.0),
                    currentModifierBonus.getOrDefault(level, 0.0),
                    currentTaxRevenue.getOrDefault(level, 0.0),
                    currentPromotions.getOrDefault(level, 0),
                    currentDemotions.getOrDefault(level, 0),
                    Map.copyOf(currentRequiredConsumption.getOrDefault(level, Map.of())),
                    Map.copyOf(lastConsumption.getOrDefault(level, Map.of())),
                    Map.copyOf(resourceSatisfaction.getOrDefault(level, Map.of())),
                    List.copyOf(currentLevelUpBlockers.getOrDefault(level, List.of())),
                    List.copyOf(currentLevelDownRisks.getOrDefault(level, List.of()))
            ));
        }

        for (Building building : Factions.get().getBuildingManager().getBuildings()) {
            List<String> blockers = getBuildingUnlockBlockers(building);
            boolean built = building.isBuilt(faction);
            currentReport.buildings().put(building.getId(), new BuildingUnlockReport(
                    building.getId(),
                    built,
                    blockers.isEmpty(),
                    blockers
            ));
        }
    }

    private @NotNull List<String> getBuildingUnlockBlockers(@NotNull Building building) {
        List<String> blockers = new ArrayList<>();
        if (!building.hasRequiredBuildings(faction)) {
            blockers.add("required_building");
        }
        if (!building.canPay(faction)) {
            blockers.add("resources");
        }
        for (Map.Entry<PopulationLevel, Integer> entry : building.getRequiredPopulation().entrySet()) {
            if (faction.getPopulation(entry.getKey()) < entry.getValue()) {
                blockers.add("population:" + entry.getKey().name().toLowerCase());
            }
        }
        return blockers;
    }

    public  Map<PopulationLevel, Map<Resource, Double>> getResourceSatisfaction() {
        if (resourceSatisfaction.isEmpty()) {
            for (PopulationLevel level : PopulationLevel.values()) {
                resourceSatisfaction.put(level, new HashMap<>());
            }
        }
        return resourceSatisfaction;
    }

    public @NotNull EconomyCycleReport getLastReport() {
        return lastReport;
    }

    public @NotNull EconomyHistory getHistory() {
        return history;
    }

    /**
     * Spawns a revolt by randomly selecting chunks within the faction's core region and
     * spawning revolutionary entities.
     * <p>
     * The number of revolutions spawned depends on the current unrest level.
     * </p>
     *
     * @param faction  The faction where the revolt is to be spawned.
     * @param attempts The number of attempts (chunks) to try spawning revolutionaries.
     */
    public void spawnRevolt(Faction faction, int attempts) {
        FLogger.ECONOMY.detail("[" + faction.getName() + "] Spawning revolt with " + attempts + " spawn groups.");
        if (faction.hasOngoingRevolt()) {
            FLogger.ECONOMY.detail("[" + faction.getName() + "] Cannot spawn revolt, already has an ongoing revolt.");
            return;
        }
        World world = faction.getCoreRegion().getWorld();
        if (world == null) {
            FLogger.ECONOMY.log("[" + faction.getName() + "] Cannot spawn revolt, world is null for core region.");
            return;
        }
        Random random = new Random();

        Set<LazyChunk> coreChunks = faction.getCoreRegion().getChunks();
        if (coreChunks.isEmpty()) {
            FLogger.ECONOMY.log("[" + faction.getName() + "] Cannot spawn revolt, faction has no core chunks.");
            return;
        }

        LazyChunk epicenterChunk = null;
        Set<LazyChunk> potentialSpawnChunksInHotspot = new HashSet<>();
        int epicenterX = 0;
        int epicenterZ = 0;
        int retriesForEpicenter = 0;
        while (retriesForEpicenter < MAX_REVOLT_EPICENTER_RETRIES) {
            potentialSpawnChunksInHotspot.clear();
            epicenterChunk = coreChunks.stream().skip(random.nextInt(coreChunks.size())).findFirst().orElse(null);
            if (epicenterChunk == null) {
                FLogger.ECONOMY.log("[" + faction.getName() + "] Could not select an epicenter chunk candidate.");
                return;
            }

            if (!world.isChunkLoaded(epicenterChunk.getX(), epicenterChunk.getZ())) {
                FLogger.ECONOMY.detail("[" + faction.getName() + "] Epicenter candidate chunk " + epicenterChunk.getX() + "," + epicenterChunk.getZ() + " is not loaded. Retrying...");
                retriesForEpicenter++;
                epicenterChunk = null;
                continue;
            }

            epicenterX = epicenterChunk.getX();
            epicenterZ = epicenterChunk.getZ();
            FLogger.ECONOMY.detail("[" + faction.getName() + "] Revolt epicenter chosen at loaded chunk: " + epicenterX + ", " + epicenterZ);

            for (LazyChunk coreChunk : coreChunks) {
                int dx = Math.abs(coreChunk.getX() - epicenterX);
                int dz = Math.abs(coreChunk.getZ() - epicenterZ);
                if (dx <= REVOLT_HOTSPOT_RADIUS && dz <= REVOLT_HOTSPOT_RADIUS) {
                    potentialSpawnChunksInHotspot.add(coreChunk);
                }
            }

            boolean hotspotHasLoadedChunk = false;
            for (LazyChunk hotspotChunk : potentialSpawnChunksInHotspot) {
                if (world.isChunkLoaded(hotspotChunk.getX(), hotspotChunk.getZ())) {
                    hotspotHasLoadedChunk = true;
                    break;
                }
            }

            if (hotspotHasLoadedChunk) {
                break;
            } else {
                FLogger.ECONOMY.detail("[" + faction.getName() + "] Epicenter " + epicenterX + "," + epicenterZ + " is loaded, but no chunks in its hotspot are loaded (or hotspot is empty). Retrying epicenter...");
                retriesForEpicenter++;
                epicenterChunk = null;
            }
        }

        if (epicenterChunk == null || potentialSpawnChunksInHotspot.isEmpty()) {
            FLogger.ECONOMY.detail("[" + faction.getName() + "] Could not find a suitable loaded epicenter/hotspot after " + retriesForEpicenter + " retries. Aborting revolt spawn.");
            return;
        }

        FLogger.ECONOMY.detail("[" + faction.getName() + "] Found " + potentialSpawnChunksInHotspot.size() + " potential chunks in the hotspot for spawning around epicenter " + epicenterX + "," + epicenterZ);

        int spawnedGroups = 0;
        for (int i = 0; i < attempts; i++) {
            if (potentialSpawnChunksInHotspot.isEmpty()) break;

            LazyChunk targetChunk = potentialSpawnChunksInHotspot.stream()
                    .skip(random.nextInt(potentialSpawnChunksInHotspot.size()))
                    .findFirst()
                    .orElse(null);

            if (targetChunk == null) continue;

            int chunkX = targetChunk.getX();
            int chunkZ = targetChunk.getZ();

            if (world.isChunkLoaded(chunkX, chunkZ)) {
                int amount = random.nextInt(2, 8);
                FLogger.ECONOMY.detail("[" + faction.getName() + "] Attempting to spawn " + amount + " revolutionaries in loaded chunk: " + chunkX + ", " + chunkZ);
                for (int j = 0; j < amount; j++) {
                    int xInChunkBlocks = random.nextInt(16);
                    int zInChunkBlocks = random.nextInt(16);
                    int xInWorld = chunkX * 16 + xInChunkBlocks;
                    int zInWorld = chunkZ * 16 + zInChunkBlocks;
                    org.bukkit.Location spawnLocation = world.getHighestBlockAt(xInWorld, zInWorld).getLocation().add(0.5, 0, 0.5);

                    Revolutionary rev = new Revolutionary(faction, spawnLocation);
                    ((org.bukkit.craftbukkit.CraftWorld) world).getHandle().addFreshEntity(rev);
                    FLogger.ECONOMY.detail("[" + faction.getName() + "] Spawned revolutionary at world coords: " + spawnLocation.getX() + ", " + spawnLocation.getY() + ", " + spawnLocation.getZ() + " (Chunk: " + chunkX + "," + chunkZ + ")");
                }
                spawnedGroups++;
            } else {
                FLogger.ECONOMY.detail("[" + faction.getName() + "] Chunk " + chunkX + ", " + chunkZ + " in hotspot is not loaded. Skipping spawn for this chunk.");
            }
        }
        if (spawnedGroups == 0 && attempts > 0) {
            FLogger.ECONOMY.detail("[" + faction.getName() + "] Revolt attempted with " + attempts + " groups, but no revolutionaries were spawned (likely no loaded chunks in hotspot).");
        } else {
            FLogger.ECONOMY.log("[" + faction.getName() + "] Revolt with " + spawnedGroups + " groups at chunk " + epicenterX + ", " + epicenterZ);
            faction.setOngoingRevolt(true);
        }
    }

    public double getLastProduction(Resource resource) {
        return lastProduction.getOrDefault(resource, 0.0);
    }

    public double getLastConsumption(PopulationLevel level, Resource resource) {
        return lastConsumption.getOrDefault(level, new HashMap<>()).getOrDefault(resource, 0.0);
    }

    public Set<Resource> getAllConsumedResourcesForLevel(PopulationLevel level) {
        Map<Resource, Double> consumed = lastConsumption.get(level);
        if (consumed == null) {
            return Collections.emptySet();
        }
        Set<Resource> consumedResources = new HashSet<>();
        for (Resource resource : consumed.keySet()) {
            if (consumed.get(resource) > 0) {
                consumedResources.add(resource);
            }
        }
        return consumedResources;
    }

    public double getLastTotalConsumption(Resource resource) {
        double totalConsumption = 0.0;
        for (Map<Resource, Double> consumption : lastConsumption.values()) {
            totalConsumption += consumption.getOrDefault(resource, 0.0);
        }
        return totalConsumption;
    }

    public Component getFittingCitizenGossip(PopulationLevel level) {
        double happiness = faction.getHappiness(level);
        Set<Resource> unhappyResources = new HashSet<>();
        if (resourceSatisfaction.get(level) == null) {
            return Component.empty();
        }
        for (Map.Entry<Resource, Double> entry : resourceSatisfaction.get(level).entrySet()) {
            if (entry.getValue() < 0.33) {
                unhappyResources.add(entry.getKey());
            }
        }
        if (happiness < 0.1) {
            return Component.translatable("factions.economy.gossip.veryUnhappy",
                    Component.text(unhappyResources.stream().map(Resource::name).collect(Collectors.joining(", ")).toLowerCase()));
        } else if (happiness < 0.3) {
            return Component.translatable("factions.economy.gossip.unhappy",
                    Component.text(unhappyResources.stream().map(Resource::name).collect(Collectors.joining(", ")).toLowerCase()));
        } else if (happiness < 0.5) {
            return Component.translatable("factions.economy.gossip.neutral",
                    Component.text(unhappyResources.stream().map(Resource::name).collect(Collectors.joining(", ")).toLowerCase()));
        } else if (happiness < 0.7) {
            return Component.translatable("factions.economy.gossip.happy",
                    Component.text(unhappyResources.stream().map(Resource::name).collect(Collectors.joining(", ")).toLowerCase()));
        } else if (happiness < 0.9) {
            return Component.translatable("factions.economy.gossip.veryHappy",
                    Component.text(unhappyResources.stream().map(Resource::name).collect(Collectors.joining(", ")).toLowerCase()));
        } else {
            return Component.translatable("factions.economy.gossip.extremelyHappy",
                    Component.text(unhappyResources.stream().map(Resource::name).collect(Collectors.joining(", ")).toLowerCase()));
        }
    }
}

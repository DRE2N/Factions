package de.erethon.factions.war;

import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionCache;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.util.FLogger;
import de.erethon.factions.util.WarMath;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.NumberConversions;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class WarScore {

    private final Factions plugin = Factions.get();
    private static final int TICK_DURATION = (20 * 60) * 20; // 20 minutes, in ticks
    private final Component HEADING = MiniMessage.miniMessage().deserialize("<gradient:red:dark_red><st>       </st></gradient><dark_gray>]<gray><st> </st> <#ad1c11>⚔</#ad1c11> <st> </st><dark_gray>[<gradient:dark_red:red><st>       </st></gradient>");

    // Scoring
    private final HashMap<Alliance, Integer> totalScore = new HashMap<>();
    private final HashMap<Alliance, Integer> objectiveScore = new HashMap<>();
    private final HashMap<Alliance, Integer> playerKillScore = new HashMap<>();

    // Ticking
    private final HashMap<Alliance, Integer> potentialPointsNextTick = new HashMap<>();
    private final HashMap<Alliance, Set<Region>> currentOwnership = new HashMap<>();

    private BukkitRunnable tickTask;
    private BukkitRunnable displayTask;

    public WarScore(ConfigurationSection section) {
        // Always initialize all three alliances first
        potentialPointsNextTick.put(War.ALLIANCE_RED, 0);
        potentialPointsNextTick.put(War.ALLIANCE_GREEN, 0);
        potentialPointsNextTick.put(War.ALLIANCE_BLUE, 0);
        totalScore.put(War.ALLIANCE_RED, 0);
        totalScore.put(War.ALLIANCE_GREEN, 0);
        totalScore.put(War.ALLIANCE_BLUE, 0);
        objectiveScore.put(War.ALLIANCE_RED, 0);
        objectiveScore.put(War.ALLIANCE_GREEN, 0);
        objectiveScore.put(War.ALLIANCE_BLUE, 0);
        playerKillScore.put(War.ALLIANCE_RED, 0);
        playerKillScore.put(War.ALLIANCE_GREEN, 0);
        playerKillScore.put(War.ALLIANCE_BLUE, 0);
        currentOwnership.put(War.ALLIANCE_RED, new HashSet<>());
        currentOwnership.put(War.ALLIANCE_GREEN, new HashSet<>());
        currentOwnership.put(War.ALLIANCE_BLUE, new HashSet<>());

        // If we have saved scores, load them on top
        if (section != null) {
            for (String key : section.getKeys(false)) {
                Alliance alliance = plugin.getAllianceCache().getById(NumberConversions.toInt(key));
                if (alliance == null) {
                    continue;
                }
                totalScore.put(alliance, section.getInt("total." + key));
                objectiveScore.put(alliance, section.getInt("objective." + key));
                playerKillScore.put(alliance, section.getInt("playerKill." + key));
            }
        }
        displayTask = new BukkitRunnable() {
            @Override
            public void run() {
                tickDisplays();
            }
        };
        displayTask.runTaskTimer(plugin, 0, 60);
        tickTask = new BukkitRunnable() {
            @Override
            public void run() {
                tickScoring();
            }
        };
        tickTask.runTaskTimer(plugin, 0, TICK_DURATION);
    }

    private void tickDisplays() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.sendPlayerListFooter(getTabFooter());
        }
    }

    private void tickScoring() {
        rebuildPotentialPoints();
        if (!plugin.getCurrentWarPhase().isInfluencingScoring()) {
            return;
        }
        for (Alliance alliance : totalScore.keySet()) {
            int potential = (int) Math.round(potentialPointsNextTick.getOrDefault(alliance, 0) * plugin.getScoringConfig().getHoldingFactor());
            if (potential <= 0) {
                continue;
            }
            add(alliance, potential, WarScoreType.OBJECTIVE);
        }
    }

    public void regionCaptured(Alliance newOwner, Alliance oldOwner, Region region) {
        Set<Region> regions = currentOwnership.getOrDefault(newOwner, new HashSet<>());
        regions.add(region);
        currentOwnership.put(newOwner, regions);
        if (oldOwner != null) {
            regions = currentOwnership.getOrDefault(oldOwner, new HashSet<>());
            regions.remove(region);
            currentOwnership.put(oldOwner, regions);
        }
        rebuildPotentialPoints();
        FLogger.WAR.log("Region " + region.getName() + " captured by " + newOwner.getName() + " from " + (oldOwner == null ? "nobody" : oldOwner.getName()));
    }

    public void rebuildPotentialPoints() {
        for (Alliance alliance : potentialPointsNextTick.keySet()) {
            potentialPointsNextTick.put(alliance, 0);
            currentOwnership.getOrDefault(alliance, Set.of()).clear();
        }
        for (RegionCache cache : plugin.getRegionManager()) {
            for (Region region : cache) {
                if (!(region instanceof WarRegion warRegion)) {
                    continue;
                }
                Alliance owner = warRegion.getAlliance();
                if (owner == null) {
                    continue;
                }
                potentialPointsNextTick.put(owner, potentialPointsNextTick.getOrDefault(owner, 0) + warRegion.getRegionalWarTracker().getRegionValue());
                currentOwnership.computeIfAbsent(owner, ignored -> new HashSet<>()).add(warRegion);
            }
        }
    }

    public void add(Alliance alliance, int score, WarScoreType type) {
        switch (type) {
            case OBJECTIVE:
                objectiveScore.put(alliance, objectiveScore.getOrDefault(alliance, 0) + score);
                break;
            case PLAYER_KILL:
                playerKillScore.put(alliance, playerKillScore.getOrDefault(alliance, 0) + score);
                break;
        }
        totalScore.put(alliance, totalScore.getOrDefault(alliance, 0) + score);
        FLogger.WAR.log("Added " + score + " points to " + alliance.getName() + " for " + type.name());
        plugin.getWar().save();
    }

    /**
     * Converts the score of the phase that just closed into victory points, then resets the phase score.
     * <p>
     * The pool is split in proportion to each alliance's share of the total score (largest remainder, so the
     * pool is always fully distributed). An alliance that scored nothing receives nothing. The alliance with
     * the highest score additionally receives the winner bonus; on a tie for first place, nobody gets it.
     *
     * @param pool        victory points distributed among all alliances
     * @param winnerBonus extra victory points for the alliance with the highest score
     */
    public void awardVictoryPoints(int pool, int winnerBonus) {
        Map<Alliance, Integer> awarded = calculateVictoryPoints(totalScore, pool, winnerBonus);
        for (Map.Entry<Alliance, Integer> entry : awarded.entrySet()) {
            if (entry.getValue() > 0) {
                entry.getKey().addWarScore(entry.getValue());
            }
            FLogger.WAR.log("Awarded " + entry.getValue() + " victory points to " + entry.getKey().getName()
                    + " (score " + totalScore.getOrDefault(entry.getKey(), 0) + ")");
        }
        for (Alliance alliance : totalScore.keySet()) {
            totalScore.put(alliance, 0);
            objectiveScore.put(alliance, 0);
            playerKillScore.put(alliance, 0);
        }
        plugin.getWar().save();
    }

    static <T> Map<T, Integer> calculateVictoryPoints(Map<T, Integer> scores, int pool, int winnerBonus) {
        Map<T, Integer> result = new HashMap<>();
        long total = 0;
        for (Map.Entry<T, Integer> entry : scores.entrySet()) {
            result.put(entry.getKey(), 0);
            total += Math.max(0, entry.getValue());
        }
        if (total <= 0 || pool < 0) {
            return result;
        }
        // Proportional share, largest remainder method
        Map<T, Double> remainders = new HashMap<>();
        int distributed = 0;
        for (Map.Entry<T, Integer> entry : scores.entrySet()) {
            double exact = pool * (Math.max(0, entry.getValue()) / (double) total);
            int floor = (int) Math.floor(exact);
            result.put(entry.getKey(), floor);
            remainders.put(entry.getKey(), exact - floor);
            distributed += floor;
        }
        List<T> byRemainder = remainders.entrySet().stream()
                .filter(entry -> scores.get(entry.getKey()) > 0)
                .sorted(Map.Entry.<T, Double>comparingByValue().reversed())
                .map(Map.Entry::getKey)
                .toList();
        for (int i = 0; i < pool - distributed && i < byRemainder.size(); i++) {
            result.merge(byRemainder.get(i), 1, Integer::sum);
        }
        // Winner bonus for a sole first place
        if (winnerBonus > 0) {
            int best = scores.values().stream().mapToInt(Integer::intValue).max().orElse(0);
            List<T> leaders = scores.entrySet().stream().filter(entry -> entry.getValue() == best).map(Map.Entry::getKey).toList();
            if (leaders.size() == 1) {
                result.merge(leaders.get(0), winnerBonus, Integer::sum);
            }
        }
        return result;
    }

    public ConfigurationSection save() {
        YamlConfiguration config = new YamlConfiguration();
        for (Alliance alliance : totalScore.keySet()) {
            config.set("total." + alliance.getId(), totalScore.get(alliance));
            config.set("objective." + alliance.getId(), objectiveScore.get(alliance));
            config.set("playerKill." + alliance.getId(), playerKillScore.get(alliance));
        }
        return config;
    }

    public int getTotalScore(Alliance alliance) {
        return totalScore.getOrDefault(alliance, 0);
    }

    public int getObjectiveScore(Alliance alliance) {
        return objectiveScore.getOrDefault(alliance, 0);
    }

    public int getPlayerKillScore(Alliance alliance) {
        return playerKillScore.getOrDefault(alliance, 0);
    }

    public int getPotentialPointsNextTick(Alliance alliance) {
        return potentialPointsNextTick.getOrDefault(alliance, 0);
    }

    private Component getTabFooter() {
        Component footer = HEADING;
        footer = footer.append(Component.text("\n")); // No newline() support in the tab footer for some reason
        // Current victory points
        Component vpRed = Component.text(totalScore.get(War.ALLIANCE_RED), War.ALLIANCE_RED.getColor());
        Component vpGreen = Component.text(" " + totalScore.get(War.ALLIANCE_GREEN), War.ALLIANCE_GREEN.getColor());
        Component vpBlue = Component.text(" " + totalScore.get(War.ALLIANCE_BLUE), War.ALLIANCE_BLUE.getColor());
        Component vpIcon = Component.text("👑", NamedTextColor.GOLD);
        footer = footer.append(vpRed.append(vpIcon).append(Component.text(" | ", NamedTextColor.DARK_GRAY)).append(vpGreen).append(vpIcon).append(Component.text(" | ", NamedTextColor.DARK_GRAY)).append(vpBlue).append(vpIcon));
        footer = footer.append(Component.text("\n"));
        // Line that shows the current objective distribution with |||||| colored in the alliance color
        Map<Alliance, Double> distribution = getPotentialPointsDistribution();
        Component bar = WarMath.getAllianceInfluenceBar(distribution).append(Component.text("\n"));

        // Potential points
        Component pointsRed = Component.text(" +" + potentialPointsNextTick.get(War.ALLIANCE_RED), War.ALLIANCE_RED.getColor());
        Component pointsGreen = Component.text(" +" + potentialPointsNextTick.get(War.ALLIANCE_GREEN), War.ALLIANCE_GREEN.getColor());
        Component pointsBlue = Component.text(" +" + potentialPointsNextTick.get(War.ALLIANCE_BLUE), War.ALLIANCE_BLUE.getColor());

        footer = footer.append(bar);
        footer = footer.append(pointsRed.append(Component.text(" | ", NamedTextColor.DARK_GRAY)).append(pointsGreen).append(Component.text(" | ", NamedTextColor.DARK_GRAY)).append(pointsBlue));
        footer = footer.append(Component.text("\n"));
        footer = footer.shadowColor(ShadowColor.none());
        return footer;

    }

    private Map<Alliance, Double> getPotentialPointsDistribution() {
        int totalPotentialPoints = potentialPointsNextTick.values().stream().mapToInt(Integer::intValue).sum();
        Map<Alliance, Double> distribution = new HashMap<>();

        for (Map.Entry<Alliance, Integer> entry : potentialPointsNextTick.entrySet()) {
            double percentage = totalPotentialPoints == 0 ? 0 : (entry.getValue() / (double) totalPotentialPoints) * 100;
            distribution.put(entry.getKey(), percentage);
        }

        return distribution;
    }

}

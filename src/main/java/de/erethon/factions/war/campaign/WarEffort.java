package de.erethon.factions.war.campaign;

import de.erethon.factions.util.FUtil;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * An alliance's war effort board for the current season: goods its towns delivered towards the goals,
 * tiers granted by alliance metas and what each town gave today (for the daily cap).
 */
public class WarEffort {

    private final Map<String, Integer> delivered = new LinkedHashMap<>();
    private final Map<Integer, Integer> givenToday = new HashMap<>();
    private String day = LocalDate.now(FUtil.ZONE_ID).toString();
    private int bonusTiers;

    public void load(@Nullable ConfigurationSection section) {
        delivered.clear();
        givenToday.clear();
        bonusTiers = 0;
        day = LocalDate.now(FUtil.ZONE_ID).toString();
        if (section == null) {
            return;
        }
        ConfigurationSection goods = section.getConfigurationSection("delivered");
        if (goods != null) {
            for (String key : goods.getKeys(false)) {
                int amount = goods.getInt(key);
                if (amount > 0) {
                    delivered.put(key, amount);
                }
            }
        }
        bonusTiers = Math.max(0, section.getInt("bonusTiers"));
        if (day.equals(section.getString("day"))) {
            ConfigurationSection given = section.getConfigurationSection("givenToday");
            if (given != null) {
                for (String key : given.getKeys(false)) {
                    try {
                        givenToday.put(Integer.parseInt(key), given.getInt(key));
                    } catch (NumberFormatException ignored) {
                        // skip broken entries
                    }
                }
            }
        }
    }

    public @NotNull Map<String, Object> serialize() {
        Map<String, Object> serialized = new LinkedHashMap<>();
        serialized.put("delivered", new LinkedHashMap<>(delivered));
        serialized.put("bonusTiers", bonusTiers);
        serialized.put("day", day);
        Map<String, Object> given = new LinkedHashMap<>();
        givenToday.forEach((faction, amount) -> given.put(String.valueOf(faction), amount));
        serialized.put("givenToday", given);
        return serialized;
    }

    /** Starts a new season: clears all progress. */
    public void reset() {
        delivered.clear();
        givenToday.clear();
        bonusTiers = 0;
    }

    public int get(@NotNull String good) {
        return delivered.getOrDefault(good, 0);
    }

    /**
     * @return how many of the good the board still accepts: up to the goal of the last tier
     */
    public int getRoom(@NotNull CampaignConfig config, @NotNull String good, boolean leading) {
        Integer goal = config.getGoals().get(good);
        if (goal == null || config.getTiers().isEmpty()) {
            return 0;
        }
        int index = config.getTiers().size() - 1;
        long needed = required(config, goal, index, leading);
        return (int) Math.max(0, Math.min(Integer.MAX_VALUE, needed - get(good)));
    }

    /** Adds goods without any cap. Use {@link #getRoom} and {@link #getTownAllowance} first. */
    public void add(@NotNull String good, int amount) {
        if (amount > 0) {
            delivered.merge(good, amount, Integer::sum);
        }
    }

    /** Goods of the good needed for the tier (0-based). The leading alliance pays more from the second tier on. */
    public static long required(@NotNull CampaignConfig config, int goal, int tierIndex, boolean leading) {
        double factor = config.getTiers().get(tierIndex).factor();
        if (leading && tierIndex >= 1) {
            factor *= config.getLeaderFactor();
        }
        return (long) Math.ceil(goal * factor);
    }

    /** @return number of tiers reached, including tiers granted by metas */
    public int getTier(@NotNull CampaignConfig config, boolean leading) {
        int reached = 0;
        for (int i = 0; i < config.getTiers().size(); i++) {
            boolean all = !config.getGoals().isEmpty();
            for (Map.Entry<String, Integer> goal : config.getGoals().entrySet()) {
                if (get(goal.getKey()) < required(config, goal.getValue(), i, leading)) {
                    all = false;
                    break;
                }
            }
            if (!all) {
                break;
            }
            reached++;
        }
        return Math.min(config.getTiers().size(), reached + bonusTiers);
    }

    /** @return the share (0-1) of the next tier's goals that is done, averaged over all goods */
    public double getProgressToNext(@NotNull CampaignConfig config, boolean leading) {
        int tier = getTier(config, leading);
        if (tier >= config.getTiers().size() || config.getGoals().isEmpty()) {
            return 1;
        }
        double sum = 0;
        for (Map.Entry<String, Integer> goal : config.getGoals().entrySet()) {
            sum += Math.min(1, get(goal.getKey()) / (double) required(config, goal.getValue(), tier, leading));
        }
        return sum / config.getGoals().size();
    }

    public int getBonusTiers() {
        return bonusTiers;
    }

    public void addBonusTiers(int tiers) {
        bonusTiers = Math.max(0, bonusTiers + tiers);
    }

    /** @return how many goods the town may still give today */
    public int getTownAllowance(int factionId, int dailyCap) {
        rollDay();
        return Math.max(0, dailyCap - givenToday.getOrDefault(factionId, 0));
    }

    public void recordTownGift(int factionId, int amount) {
        rollDay();
        givenToday.merge(factionId, amount, Integer::sum);
    }

    private void rollDay() {
        String today = LocalDate.now(FUtil.ZONE_ID).toString();
        if (!today.equals(day)) {
            day = today;
            givenToday.clear();
        }
    }
}

package de.erethon.factions.war.campaign;

import de.erethon.factions.war.hud.WarIcon;
import de.erethon.aergia.Aergia;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.RegionCache;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.util.FLogger;
import de.erethon.factions.util.FUtil;
import de.erethon.factions.war.structure.ResourceStructure;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Runs the war campaign: resource nodes and their palettes, alliance war effort boards, contribution
 * tracks and the weekly war chronicle. Content comes from {@code war/campaign.yml}, state is kept in
 * the database and chronicles are written to {@code war/chronicle/}.
 */
public class WarCampaign {

    private static final long CHECK_INTERVAL_TICKS = 20L * 60 * 10;

    private final Factions plugin = Factions.get();
    private final File stateFile;
    private final File chronicleFolder;
    private CampaignConfig config = CampaignConfig.defaults();
    private int season = 1;
    private String lastChronicleWeek = "";
    private final Map<String, Integer> weekBattleKills = new HashMap<>();
    private final Map<String, Integer> weekRaids = new HashMap<>();
    private final Map<Integer, Integer> weekDeliveries = new HashMap<>();
    private final Map<UUID, Map<WarTrack, Integer>> weekPoints = new HashMap<>();

    public WarCampaign(@NotNull File warFolder) {
        this.stateFile = new File(warFolder, "campaign-state.yml");
        this.chronicleFolder = new File(warFolder, "chronicle");
        loadState();
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::checkChronicle, CHECK_INTERVAL_TICKS, CHECK_INTERVAL_TICKS);
    }

    public void setConfig(@NotNull CampaignConfig config) {
        this.config = config;
    }

    public @NotNull CampaignConfig getConfig() {
        return config;
    }

    public int getSeason() {
        return season;
    }

    /* Resource nodes */

    /** @return the node types of all resource structures in war regions the alliance holds */
    public @NotNull List<CampaignConfig.NodeType> getHeldNodes(@Nullable Alliance alliance) {
        List<CampaignConfig.NodeType> nodes = new ArrayList<>();
        if (alliance == null) {
            return nodes;
        }
        for (RegionCache cache : plugin.getRegionManager()) {
            for (Region region : cache) {
                if (!(region instanceof WarRegion warRegion) || warRegion.getAlliance() != alliance) {
                    continue;
                }
                for (ResourceStructure structure : warRegion.getStructures(ResourceStructure.class).values()) {
                    CampaignConfig.NodeType node = config.getNode(structure.getNodeId());
                    if (node != null) {
                        nodes.add(node);
                    }
                }
            }
        }
        return nodes;
    }

    /** @return goods the town gets from its alliance's nodes this payday */
    public @NotNull Map<Resource, Integer> getNodeProduction(@NotNull Faction faction) {
        Map<Resource, Integer> production = new EnumMap<>(Resource.class);
        Alliance alliance = faction.getAlliance();
        if (alliance == null) {
            return production;
        }
        double factor = 1 + sumTiers(alliance, CampaignConfig.Tier::nodeProduction);
        for (CampaignConfig.NodeType node : getHeldNodes(alliance)) {
            node.production().forEach((resource, amount) -> production.merge(resource, (int) Math.floor(amount * factor), Integer::sum));
        }
        return production;
    }

    /** @return true unless the palette belongs to a node type the faction's alliance holds no node of */
    public boolean isPaletteOpen(@NotNull Faction faction, @NotNull String paletteId) {
        if (!config.isRegionalPalette(paletteId)) {
            return true;
        }
        for (CampaignConfig.NodeType node : getHeldNodes(faction.getAlliance())) {
            if (node.palettes().contains(paletteId)) {
                return true;
            }
        }
        return false;
    }

    /** @return display names of the node types that open the palette */
    public @NotNull List<String> getPaletteNodes(@NotNull String paletteId) {
        List<String> names = new ArrayList<>();
        for (CampaignConfig.NodeType node : config.getNodes().values()) {
            if (node.palettes().contains(paletteId)) {
                names.add(node.displayName());
            }
        }
        return names;
    }

    /* War effort */

    public boolean isLeading(@Nullable Alliance alliance) {
        if (alliance == null) {
            return false;
        }
        List<Alliance> ranked = plugin.getAllianceCache().ranked();
        return !ranked.isEmpty() && ranked.getFirst() == alliance && alliance.getWarScore() > 0;
    }

    public int getTier(@Nullable Alliance alliance) {
        return alliance == null ? 0 : alliance.getWarEffort().getTier(config, isLeading(alliance));
    }

    private double sumTiers(@Nullable Alliance alliance, java.util.function.ToDoubleFunction<CampaignConfig.Tier> value) {
        int tier = getTier(alliance);
        double sum = 0;
        for (int i = 0; i < tier; i++) {
            sum += value.applyAsDouble(config.getTiers().get(i));
        }
        return sum;
    }

    public int getChestCapacityBonus(@Nullable Alliance alliance) {
        return (int) sumTiers(alliance, CampaignConfig.Tier::chestCapacity);
    }

    /** @return share taken off front upgrade costs, at most 0.9 */
    public double getUpgradeDiscount(@Nullable Alliance alliance) {
        return Math.min(0.9, sumTiers(alliance, CampaignConfig.Tier::upgradeDiscount));
    }

    /**
     * Moves goods from the town's storage onto its alliance's war effort board, within the board's room and
     * the town's daily cap. Supplies come from the town's rations.
     *
     * @return goods moved
     */
    public int donate(@NotNull Faction faction, @Nullable FPlayer donor, @NotNull String good, int amount) {
        Alliance alliance = faction.getAlliance();
        if (alliance == null || !config.getGoals().containsKey(good)) {
            return 0;
        }
        WarEffort effort = alliance.getWarEffort();
        boolean leading = isLeading(alliance);
        Resource resource = good.equals(CampaignConfig.SUPPLIES) ? null : Resource.getById(good);
        var dispatcher = plugin.getWar().getSupplyDispatcher();
        int stock = resource == null ? dispatcher.getRationStock(faction) : faction.getStorage().getResource(resource);
        int moved = Math.min(Math.min(amount, stock), Math.min(effort.getRoom(config, good, leading),
                effort.getTownAllowance(faction.getId(), config.getDailyTownCap())));
        if (moved <= 0) {
            return 0;
        }
        int tierBefore = effort.getTier(config, leading);
        if (resource == null) {
            dispatcher.takeRations(faction.getStorage(), moved);
        } else {
            faction.getStorage().removeResource(resource, moved);
        }
        effort.add(good, moved);
        effort.recordTownGift(faction.getId(), moved);
        if (donor != null) {
            award(donor, TrackEvent.DONATION, moved / 10);
        }
        faction.saveData();
        alliance.saveData();
        announceTier(alliance, tierBefore);
        return moved;
    }

    /**
     * Alliance meta reward: adds goods to the board without caps and grants extra tiers.
     */
    public void grantMeta(@NotNull Alliance alliance, @Nullable String good, int amount, int tiers) {
        WarEffort effort = alliance.getWarEffort();
        int tierBefore = effort.getTier(config, isLeading(alliance));
        if (good != null && amount > 0) {
            effort.add(good, amount);
        }
        if (tiers != 0) {
            effort.addBonusTiers(tiers);
        }
        alliance.saveData();
        announceTier(alliance, tierBefore);
    }

    /** Meta reward: a buff for the alliance's next war night. Failing a meta never takes one away. */
    public void grantCouncil(@NotNull Alliance alliance, @NotNull WarCouncil.Buff buff) {
        if (alliance.getWarCouncil().grant(buff)) {
            alliance.saveData();
        }
        alliance.notice(WarIcon.CROWN, FMessage.WAR_COUNCIL_GRANTED.message(net.kyori.adventure.text.Component.text(alliance.getName()), councilName(buff)));
    }

    public static @NotNull net.kyori.adventure.text.Component councilName(@NotNull WarCouncil.Buff buff) {
        return switch (buff) {
            case GUARD_HEALTH -> FMessage.WAR_COUNCIL_GUARD_HEALTH.message();
            case REPAIRS -> FMessage.WAR_COUNCIL_REPAIRS.message();
        };
    }

    /** Starts the earned council buffs when a war night begins and clears them when it ends. */
    public void onPhaseChange(boolean pvpBefore, boolean pvpAfter) {
        for (Alliance alliance : plugin.getAllianceCache()) {
            WarCouncil council = alliance.getWarCouncil();
            var buffs = council.getBuffs();
            if (!council.onPhaseChange(pvpBefore, pvpAfter)) continue;
            alliance.saveData();
            if (pvpAfter) {
                for (WarCouncil.Buff buff : buffs) {
                    alliance.notice(WarIcon.CROWN, FMessage.WAR_COUNCIL_ACTIVE.message(councilName(buff)));
                }
            }
        }
    }

    private void announceTier(Alliance alliance, int tierBefore) {
        int tier = getTier(alliance);
        if (tier > tierBefore) {
            CampaignConfig.Tier reached = config.getTiers().get(tier - 1);
            alliance.notice(WarIcon.STAR, FMessage.WAR_EFFORT_TIER_REACHED.message(String.valueOf(tier), reached.name()));
        }
    }

    /** Called when a war season ends: clears every war effort board and starts new contribution tracks. */
    public void endSeason() {
        season++;
        for (Alliance alliance : plugin.getAllianceCache()) {
            alliance.getWarEffort().reset();
            alliance.saveData();
        }
        saveState();
        FLogger.WAR.log("War campaign season " + season + " started.");
    }

    /* Contribution tracks */

    public void award(@Nullable FPlayer fPlayer, @NotNull TrackEvent event, int count) {
        if (fPlayer == null || count <= 0) {
            return;
        }
        int points = config.getPoints(event) * count;
        if (points <= 0) {
            return;
        }
        WarTrack track = event.track();
        String before = config.getTitle(track, fPlayer.getTrackPoints(track, season));
        fPlayer.addTrackPoints(track, points, season);
        weekPoints.computeIfAbsent(fPlayer.getUniqueId(), ignored -> new EnumMap<>(WarTrack.class)).merge(track, points, Integer::sum);
        String after = config.getTitle(track, fPlayer.getTrackPoints(track, season));
        if (after != null && !after.equals(before)) {
            plugin.getWarHud().answer(fPlayer.getPlayer(), WarIcon.STAR, FMessage.WAR_TRACK_TITLE.message(Component.translatable("factions.war.track." + track.key()), Component.text(after)));
        }
    }

    public void award(@Nullable FPlayer fPlayer, @NotNull TrackEvent event) {
        award(fPlayer, event, 1);
    }

    /* Chronicle */

    public void recordBattleKill(@NotNull String regionName) {
        weekBattleKills.merge(regionName, 1, Integer::sum);
    }

    public void recordRaid(@NotNull String destinationName) {
        weekRaids.merge(destinationName, 1, Integer::sum);
    }

    public void recordDelivery(@Nullable Faction faction, int goods) {
        if (faction != null && goods > 0) {
            weekDeliveries.merge(faction.getId(), goods, Integer::sum);
        }
    }

    private static String weekKey(LocalDateTime time) {
        return time.get(IsoFields.WEEK_BASED_YEAR) + "-W" + String.format(Locale.ROOT, "%02d", time.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
    }

    private void checkChronicle() {
        if (!config.isChronicleEnabled()) {
            return;
        }
        saveState();
        LocalDateTime now = LocalDateTime.now(FUtil.ZONE_ID);
        String week = weekKey(now);
        if (week.equals(lastChronicleWeek) || now.getDayOfWeek() != config.getChronicleDay() || now.getHour() < config.getChronicleHour()) {
            return;
        }
        publishChronicle(week);
    }

    /** Writes this week's chronicle, posts it and starts a new week. */
    public @NotNull List<Component> publishChronicle(@NotNull String week) {
        List<Component> lines = buildChronicle();
        lastChronicleWeek = week;
        YamlConfiguration file = new YamlConfiguration();
        file.set("week", week);
        file.set("season", season);
        file.set("battles", new LinkedHashMap<>(weekBattleKills));
        file.set("raids", new LinkedHashMap<>(weekRaids));
        Map<String, Object> deliveries = new LinkedHashMap<>();
        weekDeliveries.forEach((id, goods) -> deliveries.put(String.valueOf(id), goods));
        file.set("deliveries", deliveries);
        file.set("text", render(lines, Locale.ENGLISH));
        file.set("textGerman", render(lines, Locale.GERMAN));
        try {
            chronicleFolder.mkdirs();
            file.save(new File(chronicleFolder, week + ".yml"));
        } catch (IOException e) {
            FLogger.ERROR.log("Could not save the war chronicle for " + week + ": " + e.getMessage());
        }
        postToDiscord(render(lines, Locale.GERMAN));
        plugin.getWarHud().noticeAll(null, WarIcon.STAR, Component.translatable("factions.war.chronicle.published"));
        weekBattleKills.clear();
        weekRaids.clear();
        weekDeliveries.clear();
        weekPoints.clear();
        saveState();
        return lines;
    }

    /** @return the last published chronicle, null if there is none */
    public @Nullable String getLastChronicle(boolean german) {
        File file = lastChronicleWeek == null ? null : new File(chronicleFolder, lastChronicleWeek + ".yml");
        return file == null || !file.exists() ? null : YamlConfiguration.loadConfiguration(file).getString(german ? "textGerman" : "text");
    }

    /** @return the chronicle of the running week so far */
    public @NotNull List<Component> buildChronicle() {
        List<Component> lines = new ArrayList<>();
        lines.add(FMessage.WAR_CHRONICLE_HEADER.message(weekKey(LocalDateTime.now(FUtil.ZONE_ID)), String.valueOf(season)));
        Map.Entry<String, Integer> battle = top(weekBattleKills);
        lines.add(battle == null ? FMessage.WAR_CHRONICLE_NO_BATTLE.message()
                : FMessage.WAR_CHRONICLE_BATTLE.message(battle.getKey(), String.valueOf(battle.getValue())));
        Map.Entry<String, Integer> raid = top(weekRaids);
        lines.add(raid == null ? FMessage.WAR_CHRONICLE_NO_RAID.message()
                : FMessage.WAR_CHRONICLE_RAID.message(raid.getKey(), String.valueOf(raid.getValue())));
        Map.Entry<Integer, Integer> delivery = top(weekDeliveries);
        Faction town = delivery == null ? null : plugin.getFactionCache().getById(delivery.getKey());
        lines.add(town == null ? FMessage.WAR_CHRONICLE_NO_DELIVERY.message()
                : FMessage.WAR_CHRONICLE_DELIVERY.message(town.getName(), String.valueOf(delivery.getValue())));
        for (WarTrack track : WarTrack.values()) {
            List<Map.Entry<UUID, Integer>> best = new ArrayList<>();
            weekPoints.forEach((uuid, points) -> {
                int value = points.getOrDefault(track, 0);
                if (value > 0) {
                    best.add(Map.entry(uuid, value));
                }
            });
            best.sort(Map.Entry.<UUID, Integer>comparingByValue().reversed());
            List<String> names = new ArrayList<>();
            for (Map.Entry<UUID, Integer> entry : best.subList(0, Math.min(3, best.size()))) {
                String name = Bukkit.getOfflinePlayer(entry.getKey()).getName();
                names.add((name == null ? "?" : name) + " (" + entry.getValue() + ")");
            }
            lines.add(FMessage.WAR_CHRONICLE_TRACK.message(Component.translatable("factions.war.track." + track.key()),
                    Component.text(names.isEmpty() ? "-" : String.join(", ", names))));
        }
        for (Alliance alliance : plugin.getAllianceCache()) {
            int tier = getTier(alliance);
            int percent = (int) Math.floor(alliance.getWarEffort().getProgressToNext(config, isLeading(alliance)) * 100);
            lines.add(FMessage.WAR_CHRONICLE_EFFORT.message(alliance.getName(), String.valueOf(tier),
                    String.valueOf(config.getTiers().size()), String.valueOf(percent)));
        }
        return lines;
    }

    private static <K> Map.@Nullable Entry<K, Integer> top(Map<K, Integer> values) {
        return values.entrySet().stream().max(Comparator.comparingInt(Map.Entry::getValue)).orElse(null);
    }

    private static String render(List<Component> lines, Locale locale) {
        List<String> text = new ArrayList<>();
        for (Component line : lines) {
            text.add(PlainTextComponentSerializer.plainText().serialize(GlobalTranslator.render(line, locale)));
        }
        return String.join("\n", text);
    }

    private void postToDiscord(String text) {
        String channelId = config.getChronicleChannel();
        if (channelId.isEmpty()) {
            return;
        }
        try {
            if (!Aergia.inst().getDiscordConfig().isEnabled()) {
                return;
            }
            TextChannel channel = Aergia.inst().getDiscordBot().getGuild().getTextChannelById(channelId);
            if (channel == null) {
                FLogger.WARN.log("War chronicle: Discord channel " + channelId + " not found.");
                return;
            }
            channel.sendMessage(text.length() > 1900 ? text.substring(0, 1900) : text).queue();
        } catch (Throwable e) {
            FLogger.WARN.log("War chronicle: posting to Discord failed: " + e.getMessage());
        }
    }

    /* Persistence */

    private void loadState() {
        YamlConfiguration state = plugin.getDatabaseManager().loadNamedState("campaign", stateFile);
        season = Math.max(1, state.getInt("season", 1));
        lastChronicleWeek = state.getString("lastChronicleWeek", "");
        readCounts(state.getConfigurationSection("week.battles"), weekBattleKills);
        readCounts(state.getConfigurationSection("week.raids"), weekRaids);
        ConfigurationSection deliveries = state.getConfigurationSection("week.deliveries");
        if (deliveries != null) {
            for (String key : deliveries.getKeys(false)) {
                try {
                    weekDeliveries.put(Integer.parseInt(key), deliveries.getInt(key));
                } catch (NumberFormatException ignored) {
                    // skip
                }
            }
        }
        ConfigurationSection points = state.getConfigurationSection("week.points");
        if (points != null) {
            for (String key : points.getKeys(false)) {
                ConfigurationSection player = points.getConfigurationSection(key);
                if (player == null) {
                    continue;
                }
                try {
                    Map<WarTrack, Integer> tracks = new EnumMap<>(WarTrack.class);
                    for (WarTrack track : WarTrack.values()) {
                        if (player.getInt(track.key()) > 0) {
                            tracks.put(track, player.getInt(track.key()));
                        }
                    }
                    weekPoints.put(UUID.fromString(key), tracks);
                } catch (IllegalArgumentException ignored) {
                    // skip
                }
            }
        }
    }

    private static void readCounts(@Nullable ConfigurationSection section, Map<String, Integer> target) {
        if (section != null) {
            for (String key : section.getKeys(false)) {
                target.put(key, section.getInt(key));
            }
        }
    }

    public void saveState() {
        YamlConfiguration state = new YamlConfiguration();
        state.set("season", season);
        state.set("lastChronicleWeek", lastChronicleWeek);
        state.set("week.battles", new LinkedHashMap<>(weekBattleKills));
        state.set("week.raids", new LinkedHashMap<>(weekRaids));
        Map<String, Object> deliveries = new LinkedHashMap<>();
        weekDeliveries.forEach((id, goods) -> deliveries.put(String.valueOf(id), goods));
        state.set("week.deliveries", deliveries);
        Map<String, Object> points = new LinkedHashMap<>();
        weekPoints.forEach((uuid, tracks) -> {
            Map<String, Object> serialized = new LinkedHashMap<>();
            tracks.forEach((track, value) -> serialized.put(track.key(), value));
            points.put(uuid.toString(), serialized);
        });
        state.set("week.points", points);
        plugin.getDatabaseManager().saveNamedState("campaign", state);
    }
}

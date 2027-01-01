package de.erethon.factions.region.living;

import de.erethon.factions.Factions;
import de.erethon.hecate.Hecate;
import de.erethon.hecate.data.HCharacter;
import de.erethon.hecate.progression.LevelUtil;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.recruitment.BoardPlaces.Board;
import de.erethon.factions.region.PvERegion;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.living.LivingConfig.Band;
import de.erethon.factions.region.living.SiteStore.Site;
import de.erethon.factions.util.FLogger;
import de.erethon.factions.war.landsturm.Mercenaries;
import de.erethon.hephaestus.Hephaestus;
import de.erethon.hephaestus.items.HItem;
import de.erethon.questsxl.QuestsXL;
import de.erethon.questsxl.livingworld.incident.IncidentManager.RegionalRecipe;
import de.erethon.questsxl.livingworld.incident.RegionalRules;
import de.erethon.questsxl.player.QPlayer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** The contracts of a day and who has done them. Each alliance has its own, the same for all levels. */
public final class Contracts {

    private static final double RUNNING_SPEED = 330;
    private static final double DELIVERY_WEIGHT = 8;

    private final LivingRegions regions;
    private final File file;
    private final ContractBoards boards;
    /** By alliance. */
    private final Map<Integer, List<Contract>> written = new TreeMap<>();
    /** By character. */
    private final Map<UUID, Set<String>> done = new HashMap<>();
    private final Map<UUID, String> carrying = new HashMap<>();
    private @Nullable Hotspot hotspot;
    private long nextHotspot;

    Contracts(@NotNull LivingRegions regions, @NotNull File file) {
        this.regions = regions;
        this.file = file;
        this.boards = new ContractBoards(regions, new File(file.getParentFile(), "boards.yml"));
        load();
    }

    public @NotNull ContractBoards boards() {
        return boards;
    }

    private LivingConfig.ContractRules rules() {
        return regions.config().contracts();
    }

    /** Whether the boards are blank although they should not be. */
    boolean isBlank() {
        return rules().enabled() && written.isEmpty();
    }

    /** Writes new contracts for everyone. Those of the day before are gone. */
    void write() {
        written.clear();
        // Who has done the shared contract must not get it again at midnight.
        done.values().forEach(ids -> ids.removeIf(id -> hotspot == null || !id.equals(hotspot.contract().id())));
        done.values().removeIf(Set::isEmpty);
        carrying.clear();
        if (!rules().enabled()) return;
        for (Alliance alliance : regions.plugin().getAllianceCache()) {
            long seed = regions.day() * 1_000_003L + alliance.getId() * 1009L;
            List<Contract> plan = ContractPlanner.plan(offers(alliance, new Random(~seed)), rules(), seed);
            List<Contract> named = new ArrayList<>();
            for (int i = 0; i < plan.size(); i++) named.add(plan.get(i).withId(regions.day() + "-" + alliance.getId() + "-" + i));
            named.sort(Comparator.comparingInt(Contract::minLevel));
            written.put(alliance.getId(), named);
        }
    }

    private List<ContractPlanner.Offer> offers(Alliance alliance, Random random) {
        List<ContractPlanner.Offer> offers = new ArrayList<>();
        List<RegionalRecipe> recipes = regions.recipes();
        for (Region region : regions.activeRegions()) {
            Theme theme = regions.theme(region);
            if (theme == null || !(region instanceof PvERegion pve)) continue;
            int lower = Math.max(1, pve.getLowerLevelBound());
            boolean foreign = region.getAlliance() != alliance;
            Leader leader = regions.leaderIn(region.getId());
            for (RegionalRecipe recipe : recipes) {
                RegionalRules rules = recipe.rules();
                if (!rules.fits(regions.threat(region).ordinal(), foreign, theme.id(), leader != null)) continue;
                List<Site> fitting = regions.sites().accepted(region.getId()).stream().filter(site -> LivingRegions.fitsSite(recipe, site)).toList();
                if (fitting.isEmpty()) continue;
                // Drawn in any case, so that a leader does not change where everything else is.
                Site site = fitting.get(random.nextInt(fitting.size()));
                if (rules.leader() && leader != null) site = regions.hideout(leader);
                if (site == null) continue;
                Map<String, String> texts = LivingRegions.texts(region, theme, leader);
                offers.add(new ContractPlanner.Offer(new Contract("", lower, Math.max(lower, pve.getUpperLevelBound()), Contract.Task.valueOf(rules.task().name()), region.getId(), recipe.id(), site.id(), "", foreign,
                        rules.group().players(), rules.group() == RegionalRules.Group.SOLO, rules.minutes(), text(recipe.name(), texts), text(rules.reason(), texts)),
                        rules.weight() * (1 + regions.threatValue(region) / 50)));
            }
        }
        List<Board> own = boards.places().all().stream().filter(board -> boards.alliance(board) == alliance).toList();
        for (Board target : boards.places().all()) {
            Region region = boards.region(target);
            if (region == null || region.getAlliance() == null || own.stream().allMatch(target::equals)) continue;
            boolean foreign = region.getAlliance() != alliance;
            double distance = own.stream().filter(board -> board != target).mapToDouble(board -> Math.hypot(board.x() - target.x(), board.z() - target.z())).min().orElse(0);
            String name = region.getName(true).replaceAll("[;=]", " ");
            offers.add(new ContractPlanner.Offer(new Contract("", 0, 0, Contract.Task.DELIVER, region.getId(), "", 0, target.id(), foreign, 1, true,
                    Math.max(2, (int) Math.ceil(distance / RUNNING_SPEED)), new LocalText("Letters for " + name, "Briefe für " + name),
                    new LocalText("Take the letters to the board there.", "Bring die Briefe zur Tafel dort.")), DELIVERY_WEIGHT));
        }
        return offers;
    }

    // What all alliances share

    public @Nullable Hotspot hotspot() {
        return hotspot;
    }

    /** Ends the shared contract when its time is up, and finds the next one. */
    void updateHotspot() {
        LivingConfig.HotspotRules rules = regions.config().hotspot();
        long now = System.currentTimeMillis();
        if (hotspot != null && (hotspot.isOver(now) || !rules.enabled())) {
            hotspot = null;
            boards.update();
        }
        if (hotspot != null || !rules.enabled() || !rules().enabled() || now < nextHotspot || Bukkit.getOnlinePlayers().isEmpty()) return;
        Contract contract = findHotspot(new Random());
        if (contract == null) return;
        long start = now + TimeUnit.MINUTES.toMillis(rules.arrivalMinutes());
        hotspot = new Hotspot(contract, start, start + TimeUnit.MINUTES.toMillis(rules.openMinutes()));
        nextHotspot = now + TimeUnit.MINUTES.toMillis(rules.everyMinutes());
        boards.update();
        Region region = regions.plugin().getRegionManager().getRegionById(contract.region());
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.sendMessage(FDialogFactory.localize(player, LivingRegions.text("hotspot.new", Component.text(contract.name().in(player.locale())),
                    Component.text(region == null ? "" : region.getName(true)), Component.text(rules.arrivalMinutes()))).clickEvent(ClickEvent.runCommand("/contracts")));
        }
    }

    /** Something in a region that at least half of the players are strong enough for. */
    private @Nullable Contract findHotspot(Random random) {
        List<Integer> levels = Bukkit.getOnlinePlayers().stream().map(Mercenaries::level).sorted().toList();
        int level = levels.get(levels.size() / 2) + rules().reach();
        Contract best = null;
        double bestScore = 0;
        for (Region region : regions.activeRegions()) {
            Theme theme = regions.theme(region);
            if (theme == null || !(region instanceof PvERegion pve) || pve.getLowerLevelBound() > level) continue;
            Leader leader = regions.leaderIn(region.getId());
            Site hideout = leader == null ? null : regions.hideout(leader);
            for (RegionalRecipe recipe : regions.recipes()) {
                RegionalRules rules = recipe.rules();
                // Leaders have a hideout of their own, and nobody should have to do this alone.
                if (rules.leader() || rules.group() == RegionalRules.Group.SOLO || rules.group().players() > levels.size()
                        || !rules.fits(regions.threat(region).ordinal(), false, theme.id(), false)) continue;
                List<Site> fitting = regions.sites().accepted(region.getId()).stream()
                        .filter(site -> LivingRegions.fitsSite(recipe, site) && !site.equals(hideout) && !regions.isBusy(site.id()) && Bukkit.getWorld(site.world()) != null).toList();
                if (fitting.isEmpty()) continue;
                double score = rules.weight() * (1 + regions.threatValue(region) / 50) * (0.5 + random.nextDouble());
                if (score <= bestScore) continue;
                bestScore = score;
                int lower = Math.max(1, pve.getLowerLevelBound());
                Map<String, String> texts = LivingRegions.texts(region, theme, null);
                best = new Contract("", lower, Math.max(lower, pve.getUpperLevelBound()), Contract.Task.valueOf(rules.task().name()), region.getId(), recipe.id(),
                        fitting.get(random.nextInt(fitting.size())).id(), "", false, rules.group().players(), false, rules.minutes(), text(recipe.name(), texts), text(rules.reason(), texts));
            }
        }
        return best;
    }

    /** Minutes until something may begin at a place, 0 if it may already. */
    long opensIn(int site) {
        long now = System.currentTimeMillis();
        return hotspot == null || hotspot.contract().site() != site || hotspot.hasBegun(now) ? 0 : hotspot.minutesLeft(now);
    }

    /** Counts a player as on their way to the shared contract. */
    void join(@NotNull Player player, int site) {
        if (hotspot != null && hotspot.contract().site() == site) hotspot.join(player);
    }

    private static LocalText text(String text, Map<String, String> variables) {
        String filled = RegionalRules.fillText(text, variables);
        Map<String, String> languages = new HashMap<>();
        for (String part : filled.split(";")) {
            int split = part.indexOf('=');
            if (split > 0) languages.put(part.substring(0, split).strip(), part.substring(split + 1).strip());
        }
        String en = languages.getOrDefault("en", filled);
        return new LocalText(en, languages.getOrDefault("de", en));
    }

    /** Takes the contracts for a leader who is gone off the boards. */
    void leaderGone(int region) {
        Set<String> wanted = new HashSet<>(regions.recipes().stream().filter(recipe -> recipe.rules().leader()).map(RegionalRecipe::id).toList());
        written.replaceAll((key, contracts) -> contracts.stream()
                .filter(contract -> contract.region() != region || !wanted.contains(contract.recipe())).toList());
    }

    /** Takes everything that had to be done in a region off the boards. Letters still arrive, as the board there stays. */
    void regionGone(int region) {
        written.replaceAll((key, contracts) -> contracts.stream()
                .filter(contract -> contract.region() != region || contract.task() == Contract.Task.DELIVER).toList());
        if (hotspot != null && hotspot.contract().region() == region) hotspot = null;
    }

    // For players

    private static @Nullable UUID character(Player player) {
        QPlayer character = QuestsXL.get().getDatabaseManager().getCurrentPlayer(player);
        return character == null ? null : character.getUUID();
    }

    private @Nullable Alliance alliance(Player player) {
        FPlayer fPlayer = regions.plugin().getFPlayerCache().getByPlayer(player);
        return fPlayer == null ? null : fPlayer.getAlliance();
    }

    public @NotNull List<Contract> of(@NotNull Player player) {
        Alliance alliance = alliance(player);
        return !regions.config().enabled() || !rules().enabled() ? List.of() : of(alliance);
    }

    /** What a player has not done yet, and the shared contract also after that, since others may need help there. */
    public @NotNull List<Contract> openFor(@NotNull Player player) {
        return of(player).stream().filter(contract -> Hotspot.is(contract) || !isDone(player, contract)).toList();
    }

    /** Whether a player is strong enough for a contract. With stronger company it counts for the others too. */
    public boolean isInReach(@NotNull Player player, @NotNull Contract contract) {
        return contract.isInReach(Mercenaries.level(player), rules().reach());
    }

    /** Everything on the boards of an alliance, the shared contract first. Those without an alliance only have that one. */
    @NotNull List<Contract> of(@Nullable Alliance alliance) {
        List<Contract> own = alliance == null ? List.of() : written.getOrDefault(alliance.getId(), List.of());
        if (hotspot == null) return own;
        List<Contract> all = new ArrayList<>(List.of(hotspot.contract()));
        all.addAll(own);
        return all;
    }

    public boolean isDone(@NotNull Player player, @NotNull Contract contract) {
        UUID character = character(player);
        return character != null && done.getOrDefault(character, Set.of()).contains(contract.id());
    }

    public boolean isCarrying(@NotNull Player player, @NotNull Contract contract) {
        UUID character = character(player);
        return character != null && contract.id().equals(carrying.get(character));
    }

    /** What a player still has to do at a place, or null. */
    @Nullable Contract openAt(@NotNull Player player, int site) {
        return of(player).stream().filter(contract -> contract.task() != Contract.Task.DELIVER && siteOf(contract) == site && !isDone(player, contract) && isInReach(player, contract)).findFirst().orElse(null);
    }

    /** A contract for a leader follows them to their hideout. */
    private int siteOf(Contract contract) {
        Leader leader = regions.isLeaderRecipe(contract.recipe()) ? regions.leaderIn(contract.region()) : null;
        Site hideout = leader == null ? null : regions.hideout(leader);
        return hideout == null ? contract.site() : hideout.id();
    }

    /** Where a contract leads, or null if the place is gone. */
    public @Nullable Location destination(@NotNull Contract contract) {
        if (contract.task() == Contract.Task.DELIVER) {
            Board board = boards.places().all().stream().filter(other -> other.id().equals(contract.board())).findFirst().orElse(null);
            return board == null || board.loadedWorld() == null ? null : new Location(board.loadedWorld(), board.x(), board.y(), board.z());
        }
        Site site = regions.sites().get(siteOf(contract));
        return site == null || Bukkit.getWorld(site.world()) == null ? null : new Location(Bukkit.getWorld(site.world()), site.x(), site.y(), site.z());
    }

    void takeLetters(@NotNull Player player, @NotNull Contract contract) {
        UUID character = character(player);
        if (character != null && !isDone(player, contract)) carrying.put(character, contract.id());
    }

    /** Someone stands at a board. If they carry letters for it, they hand them over. */
    void arrive(@NotNull Player player, @NotNull Board board) {
        for (Contract contract : of(player)) {
            if (contract.task() != Contract.Task.DELIVER || !contract.board().equals(board.id()) || !isCarrying(player, contract)) continue;
            carrying.remove(character(player));
            Region region = regions.plugin().getRegionManager().getRegionById(contract.region());
            if (region != null) finish(player, contract, region);
        }
    }

    /** Players finished an incident. It counts for everyone who has a contract for the same task there, no matter with whom they came. */
    void completed(@NotNull Collection<Player> players, @NotNull Region region, int site, @NotNull Contract.Task task) {
        boolean any = false;
        for (Player player : players) {
            for (Contract contract : of(player)) {
                if (contract.region() != region.getId() || contract.task() != task || isDone(player, contract)
                        || Hotspot.is(contract) && contract.site() != site) continue;
                finish(player, contract, region);
                any = true;
            }
        }
        if (any) regions.contractDone(region);
    }

    private void finish(Player player, Contract contract, Region region) {
        UUID character = character(player);
        if (character == null || !done.computeIfAbsent(character, id -> new HashSet<>()).add(contract.id())) return;
        Reward reward = reward(player, contract);
        List<Component> given = new ArrayList<>();
        QPlayer online = QuestsXL.get().getDatabaseManager().getCurrentPlayer(player);
        if (reward.xp() > 0 && online != null && online.giveExperience("xp_character", reward.xp())) given.add(LivingRegions.text("reward.xp", Component.text(reward.xp())));
        reward.items().forEach((id, amount) -> {
            ItemStack stack = item(id, Mercenaries.level(player));
            if (stack == null) {
                FLogger.ERROR.log("living.yml: contracts give " + id + ", but there is no such item.");
                return;
            }
            given.add(Component.text(amount + " ").append(stack.displayName()));
            for (int left = amount; left > 0; left -= stack.getMaxStackSize()) {
                ItemStack part = stack.clone();
                part.setAmount(Math.min(left, stack.getMaxStackSize()));
                player.getInventory().addItem(part).values()
                        .forEach(rest -> player.getWorld().dropItem(player.getLocation(), rest, drop -> drop.setOwner(player.getUniqueId())));
            }
        });
        int supplies = supply(player, reward.supplies());
        if (supplies > 0) given.add(LivingRegions.text("reward.supplies", Component.text(supplies)));
        LivingRegions.tell(List.of(player), "contract.done", Component.text(contract.name().in(player.locale())), Component.join(JoinConfiguration.commas(true), given));
        player.playSound(player.getLocation(), Sound.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 1, 1);
        boards.update();
    }

    /** The war chest has a daily limit per player, which counts here too. */
    private int supply(Player player, int amount) {
        FPlayer fPlayer = regions.plugin().getFPlayerCache().getByPlayer(player);
        Alliance alliance = fPlayer.getAlliance();
        if (alliance == null || amount <= 0) return 0;
        int allowed = fPlayer.takeWarSupplyAllowance(amount, regions.plugin().getLogisticsConfig().getWarChestDailyPlayerCap());
        int added = alliance.getWarChest().add(null, allowed);
        fPlayer.refundWarSupplyAllowance(allowed - added);
        if (added > 0) alliance.saveData();
        return added;
    }

    static @Nullable ItemStack item(@NotNull String id, int level) {
        if (id.startsWith("minecraft:") || !id.contains(":")) {
            Material material = Material.matchMaterial(id);
            return material == null || !material.isItem() ? null : new ItemStack(material);
        }
        HItem item = Bukkit.getPluginManager().isPluginEnabled("Hephaestus") ? Hephaestus.getItem(id) : null;
        return item == null ? null : item.rollRandomStack(level, level).getBukkitStack();
    }

    private static long experience(Player player, double share) {
        HCharacter character = Hecate.getInstance().getDatabaseManager().getCurrentCharacter(player);
        return character == null ? 0 : LevelUtil.characterReward(share, 0, character.getLevel());
    }

    /** What a contract is worth to someone. */
    public record Reward(long xp, int supplies, @NotNull Map<String, Integer> items) {
    }

    public @NotNull Reward reward(@NotNull Player player, @NotNull Contract contract) {
        // By the level of the player, so that helping weaker ones pays as well.
        Band band = rules().band(Mercenaries.level(player));
        double factor = (contract.players() > 1 ? 1 + rules().groupBonus() : 1) * (Hotspot.is(contract) ? 1 + regions.config().hotspot().bonus() : 1);
        Region region = regions.plugin().getRegionManager().getRegionById(contract.region());
        double xp = factor;
        if (region instanceof PvERegion pve && regions.standing(pve, alliance(player)).ordinal() >= Influence.Standing.PRESENT.ordinal()) xp += regions.config().influence().presentBonus();
        Map<String, Integer> items = new java.util.LinkedHashMap<>();
        band.items().forEach((id, amount) -> items.put(id, (int) Math.round(amount * factor)));
        return new Reward(experience(player, band.xp() / 100.0 * xp), (int) Math.round(band.supplies() * factor), items);
    }

    // Saving

    private void load() {
        YamlConfiguration saved = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection lists = saved.getConfigurationSection("written");
        if (lists != null) {
            for (String key : lists.getKeys(false)) {
                if (!key.matches("\\d+")) continue;
                ConfigurationSection list = lists.getConfigurationSection(key);
                List<Contract> contracts = new ArrayList<>();
                if (list != null) {
                    for (String id : list.getKeys(false)) {
                        try {
                            contracts.add(Contract.load(id, java.util.Objects.requireNonNull(list.getConfigurationSection(id))));
                        } catch (IllegalArgumentException e) {
                            FLogger.ERROR.log(file + ": the contract " + id + " cannot be read");
                        }
                    }
                }
                written.put(Integer.valueOf(key), contracts);
            }
        }
        ConfigurationSection finished = saved.getConfigurationSection("done");
        if (finished != null) finished.getKeys(false).forEach(id -> done.put(UUID.fromString(id), new HashSet<>(finished.getStringList(id))));
        ConfigurationSection letters = saved.getConfigurationSection("carrying");
        if (letters != null) letters.getKeys(false).forEach(id -> carrying.put(UUID.fromString(id), letters.getString(id)));
    }

    void save() {
        YamlConfiguration saved = new YamlConfiguration();
        written.forEach((key, contracts) -> contracts.forEach(contract -> contract.save(saved.createSection("written." + key + "." + contract.id()))));
        done.forEach((id, contracts) -> saved.set("done." + id, List.copyOf(contracts)));
        carrying.forEach((id, contract) -> saved.set("carrying." + id, contract));
        Factions.get().getDatabaseManager().saveFile(file, saved);
    }
}

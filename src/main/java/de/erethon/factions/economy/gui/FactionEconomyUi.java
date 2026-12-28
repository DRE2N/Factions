package de.erethon.factions.economy.gui;

import de.erethon.factions.Factions;
import de.erethon.factions.building.BuildSite;
import de.erethon.factions.building.BuildSiteState;
import de.erethon.factions.building.Building;
import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.economy.EconomyHistory;
import de.erethon.factions.economy.TaxManager;
import de.erethon.factions.economy.population.PopulationLevel;
import de.erethon.factions.economy.report.EconomyCycleReport;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.util.FUtil;
import de.erethon.rhea.Rhea;
import de.erethon.rhea.RheaTemplate;
import de.erethon.rhea.RheaTip;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;

import java.text.NumberFormat;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** The town's economy: overview, citizens, goods and buildings. The pages keep themselves up to date while they are open. */
public final class FactionEconomyUi {
    private static FactionEconomyUi instance;
    static final TextColor COPPER = TextColor.color(0xF0C878);
    static final TextColor SEA = TextColor.color(0x86C4C4);
    static final TextColor RED = TextColor.color(0xF07A6A);
    static final TextColor SOFT = TextColor.color(0xB9C2C2);
    static final TextColor DIM = TextColor.color(0x7F8B8D);
    private static final TextColor TRACK = TextColor.color(0x0B0F11);
    /** The shares of the five groups of citizens, from beggars to nobles. */
    private static final List<TextColor> TIERS = List.of(DIM, TextColor.color(0x8FB573), SEA, COPPER, TextColor.color(0xC79BD6));
    private static final int DAYS = 14;
    private static final int TODOS = 3;

    /** Tabs of the window share one step on the way back, as do the war pages. The others are steps of their own. */
    private static final List<String> PAGES = List.of("overview", "population", "resources", "good", "buildings-town", "buildings-ready",
            "buildings-all", "site", "settings");
    private static final List<String> LIVING_PAGES = List.of("living-contracts", "living-contracts-closed", "living-contracts-empty", "living-wanted", "living-wanted-empty",
            "living-regions", "living-regions-empty", "living-towns", "living-towns-officer", "living-towns-empty", "living-towns-empty-officer");
    private static final List<String> WAR_PAGES = List.of("war-map", "war-map-officer", "war-region", "war-region-officer",
            "war-score", "war-score-officer", "war-alliance", "war-alliance-officer", "war-edicts", "war-edicts-officer", "war-front", "war-supply", "war-chest");

    private final Rhea rhea;
    private final Map<String, RheaTemplate> templates = new HashMap<>();
    private final FactionCitizenUi citizens = new FactionCitizenUi(this);
    private final FactionGoodsUi goods = new FactionGoodsUi(this);
    private final FactionGoodFlowUi flows = new FactionGoodFlowUi(this);
    private final FactionBuildingUi buildings = new FactionBuildingUi(this);
    private final FactionWarUi war;

    private FactionEconomyUi() {
        Factions plugin = Factions.get();
        rhea = new Rhea(plugin);
        for (List<String> pages : List.of(PAGES, WAR_PAGES, LIVING_PAGES)) for (String id : pages) {
            templates.put(id, RheaTemplate.read(plugin, "rhea/templates/" + id + ".json"));
        }
        war = new FactionWarUi(this);
    }

    public static FactionEconomyUi get() {
        if (instance == null) instance = new FactionEconomyUi();
        return instance;
    }

    public FactionBuildingUi buildings() { return buildings; }

    public FactionWarUi war() { return war; }

    FactionGoodsUi goods() { return goods; }

    Component tr(Player player, String key, Component... args) {
        return FDialogFactory.localize(player, Component.translatable("factions.rhea." + key, args));
    }

    Component local(Player player, Component value) {
        return FDialogFactory.localize(player, value);
    }

    /** A name in the player's language, readable even if a content pack has no translation for it. */
    Component name(Player player, Component value) {
        return printable(local(player, value));
    }

    private static Locale locale(Player player) {
        return player.locale().getLanguage().equals("de") ? Locale.GERMAN : Locale.ENGLISH;
    }

    String number(Player player, double value) {
        return String.format(locale(player), "%.1f", value);
    }

    /** A rounded amount. Anything above zero is at least one, so that small amounts do not look like none. */
    String amount(Player player, double value) {
        return NumberFormat.getIntegerInstance(locale(player)).format(value > 0 ? Math.max(1, Math.round(value)) : Math.round(value));
    }

    Component text(Player player, double value) {
        return Component.text(amount(player, value));
    }

    int percent(double fraction) {
        return Double.isFinite(fraction) ? (int) Math.round(fraction * 100) : 0;
    }

    /** Names separated by commas, cut off after a few. */
    Component list(List<Component> values, int limit) {
        Component result = Component.empty();
        for (int i = 0; i < Math.min(values.size(), limit); i++) {
            if (i > 0) result = result.append(Component.text(", "));
            result = result.append(values.get(i));
        }
        return values.size() > limit ? result.append(Component.text(" +" + (values.size() - limit))) : result;
    }

    /** A meter with its own background, for tiles that may stay empty. */
    static List<Rhea.Span> track(double fraction, TextColor color) {
        return List.of(new Rhea.Span(0, 1, TRACK), new Rhea.Span(0, fraction, color));
    }

    RheaTip tip(Component title) {
        return RheaTip.of(printable(title));
    }

    List<EconomyHistory.Sample> lastDays(Faction faction) {
        List<EconomyHistory.Sample> history = faction.getEconomy().getHistory().samples();
        return history.subList(Math.max(0, history.size() - DAYS), history.size());
    }

    Component day(Player player, EconomyHistory.Sample sample) {
        return Component.text(DateTimeFormatter.ofPattern(locale(player) == Locale.GERMAN ? "d. MMMM" : "MMMM d", locale(player))
                .format(Instant.ofEpochMilli(sample.timestamp()).atZone(FUtil.getDateTime().getZone())));
    }

    void put(Rhea.DialogBuilder page, String id, Component text) {
        page.slot(id, printable(text));
    }

    // Faction building packs can define IDs without language entries. Rhea's
    // measured text needs concrete text even when a translation is missing.
    public static Component printable(Component value) {
        if (value instanceof TranslatableComponent translated) {
            String key = translated.key();
            String name = key.startsWith("factions.building.buildings.") && key.endsWith(".name")
                    ? key.substring("factions.building.buildings.".length(), key.length() - ".name".length())
                    : key.substring(key.lastIndexOf('.') + 1);
            String label = Arrays.stream(name.split("[_-]"))
                    .filter(part -> !part.isEmpty())
                    .map(part -> part.substring(0, 1).toUpperCase(Locale.ROOT) + part.substring(1))
                    .reduce((first, next) -> first + " " + next).orElse(name);
            return Component.text(label).style(value.style()).children(
                    value.children().stream().map(FactionEconomyUi::printable).toList());
        }
        if (value instanceof TextComponent text) return text.children(
                text.children().stream().map(FactionEconomyUi::printable).toList());
        return Component.text(PlainTextComponentSerializer.plainText().serialize(value))
                .style(value.style()).children(value.children().stream().map(FactionEconomyUi::printable).toList());
    }

    Rhea.DialogBuilder page(Player player, Faction faction, String id, Consumer<Player> refresh) {
        Rhea.DialogBuilder page = shell(player, Component.text(faction.getName()), id, "header");
        for (String tab : List.of("overview", "population", "resources", "buildings")) put(page, "nav_" + tab, tr(player, "nav_" + tab));
        page.action("go:overview", click -> showOverview(click, faction));
        page.action("go:population", click -> showPopulation(click, faction, null));
        page.action("go:resources", click -> showResources(click, faction, null));
        page.action("go:buildings", click -> buildings.showCatalog(click, faction));
        page.route(List.of("good", "site", "settings").contains(id) ? id : "economy", refresh).live();
        return page;
    }

    /** The war pages are a window of their own with their own tabs. */
    Rhea.DialogBuilder warPage(Player player, String id, Component subtitle, Consumer<Player> refresh) {
        return shell(player, subtitle, id, "war_header").route("war", refresh).live();
    }

    /** A page of the window with contracts, wanted leaders and regions, which are all one step on the way back. */
    public Rhea.DialogBuilder livingPage(Player player, String id, Component subtitle, Consumer<Player> refresh) {
        Rhea.DialogBuilder page = shell(player, subtitle, id, "living_header").route("living", refresh).live();
        for (String tab : List.of("contracts", "towns", "wanted", "regions")) put(page, "nav_" + tab, tr(player, "living_" + tab));
        return page;
    }

    /** @return the areas on the map of the war window, as "war:" with the ID of the region */
    Set<String> warAreas() {
        return Set.copyOf(templates.get("war-map").actions());
    }

    private Rhea.DialogBuilder shell(Player player, Component subtitle, String id, String header) {
        Rhea.DialogBuilder page = rhea.dialog(templates.get(id), tr(player, header), tr(player, "close"));
        put(page, "header", tr(player, header));
        put(page, "faction", subtitle);
        return page;
    }

    /** Opens the ledger the way the player may see it: leaders get the full one, members the short view. */
    public void open(Player player, Faction faction) {
        if (!mayRead(player, faction)) return;
        FPlayer fPlayer = Factions.get().getFPlayerCache().getByPlayer(player);
        if (Factions.get().getEconomyRules().memberView() && !faction.isPrivileged(fPlayer)) MemberEconomyDialog.show(player, faction);
        else showOverview(player, faction);
    }

    /** Opens the ledger at a group of citizens. */
    public void openPopulation(Player player, Faction faction, PopulationLevel level) {
        if (mayRead(player, faction)) showPopulation(player, faction, level);
    }

    private boolean mayRead(Player player, Faction faction) {
        FPlayer fPlayer = Factions.get().getFPlayerCache().getByPlayer(player);
        if (fPlayer != null && (fPlayer.isBypass() || faction.isMember(fPlayer))) return true;
        player.sendMessage(tr(player, "members_only", Component.text(faction.getName())));
        return false;
    }

    void showPopulation(Player player, Faction faction, PopulationLevel level) {
        citizens.show(player, faction, level != null ? level : Arrays.stream(PopulationLevel.values())
                .filter(group -> faction.getPopulation(group) > 0).reduce((lower, higher) -> higher).orElse(PopulationLevel.PEASANT));
    }

    /** Opens the goods at the given one, or at the most urgent one. */
    void showResources(Player player, Faction faction, Resource selected) {
        goods.show(player, faction, selected);
    }

    /** Opens the page with everything that makes or uses a good. */
    void showGood(Player player, Faction faction, Resource resource) {
        flows.show(player, faction, resource);
    }

    public void showOverview(Player player, Faction faction) {
        Rhea.DialogBuilder page = page(player, faction, "overview", click -> showOverview(click, faction));
        int people = 0, homes = 0;
        double happiness = 0;
        for (PopulationLevel level : PopulationLevel.values()) {
            int count = faction.getPopulation(level);
            people += count;
            homes += FactionCitizenUi.housing(faction, level);
            happiness += count * faction.getHappiness(level);
        }
        double mood = people == 0 ? 0 : happiness / people;
        peopleCard(player, faction, page, people, homes);
        moodCard(player, faction, page, people, mood);
        paydayCard(player, faction, page);

        put(page, "todo_heading", tr(player, "todo_heading"));
        List<Todo> todos = todos(player, faction);
        if (todos.isEmpty()) {
            page.icon("todo_0", "check", SEA);
            put(page, "todo_title_0", tr(player, "todo_none"));
        }
        for (int i = 0; i < Math.min(TODOS, todos.size()); i++) {
            Todo todo = todos.get(i);
            page.icon("todo_" + i, todo.icon(), todo.color());
            put(page, "todo_title_" + i, todo.title());
            put(page, "todo_sub_" + i, todo.detail());
            page.icon("todo_next_" + i, "next", DIM);
            page.action("todo:" + i, todo.open());
        }
        trend(player, faction, page);
        page.show(player);
    }

    private void peopleCard(Player player, Faction faction, Rhea.DialogBuilder page, int people, int homes) {
        page.icon("card_people", "users", COPPER);
        put(page, "card_people_title", tr(player, "population"));
        put(page, "card_people_value", Component.text(amount(player, people) + " / " + amount(player, homes)));
        RheaTip tip = tip(tr(player, "population")).icon("users", COPPER);
        List<Rhea.Span> shares = new ArrayList<>();
        double whole = Math.max(1, Math.max(people, homes)), from = 0;
        PopulationLevel[] levels = PopulationLevel.values();
        for (int i = 0; i < levels.length; i++) {
            int count = faction.getPopulation(levels[i]);
            if (count == 0) continue;
            shares.add(new Rhea.Span(from, from + count / whole, TIERS.get(i)));
            from += count / whole;
            tip.value(name(player, levels[i].displayName()).color(TIERS.get(i)), text(player, count));
        }
        page.meter("people", shares);
        tip.value(tr(player, "housing_free"), text(player, Math.max(0, homes - people)));
        page.action("card:people", click -> showPopulation(click, faction, null));
        page.hover("card:people", tip);
    }

    private void moodCard(Player player, Faction faction, Rhea.DialogBuilder page, int people, double mood) {
        page.icon("card_mood", people > 0 && mood < .4 ? "mood_low" : "mood", COPPER);
        put(page, "card_mood_title", tr(player, "mood"));
        put(page, "card_mood_value", Component.text(people == 0 ? "–" : percent(mood) + " %"));
        page.meter("mood", mood, FactionCitizenUi.moodColor(mood));
        RheaTip tip = tip(tr(player, "mood")).icon("mood", COPPER);
        PopulationLevel saddest = null;
        for (PopulationLevel level : PopulationLevel.values()) {
            if (faction.getPopulation(level) == 0) continue;
            double value = faction.getHappiness(level);
            tip.value(name(player, level.displayName()), Component.text(percent(value) + " %")).meter(value, FactionCitizenUi.moodColor(value));
            if (saddest == null || value < faction.getHappiness(saddest)) saddest = level;
        }
        tip.value(tr(player, "unrest"), Component.text(number(player, faction.getUnrestLevel())));
        PopulationLevel target = saddest;
        page.action("card:mood", click -> showPopulation(click, faction, target));
        page.hover("card:mood", tip);
    }

    private void paydayCard(Player player, Faction faction, Rhea.DialogBuilder page) {
        EconomyCycleReport report = faction.getEconomy().getLastReport();
        ZonedDateTime now = FUtil.getDateTime();
        Duration left = Duration.between(now, TaxManager.nextPayday(now));
        page.icon("card_payday", "coins", COPPER);
        put(page, "card_payday_title", tr(player, "payday"));
        put(page, "card_payday_value", Component.text(left.toHours() > 0 ? left.toHours() + " h " + left.toMinutesPart() + " min"
                : Math.max(1, left.toMinutes()) + " min"));
        if (report.resources().isEmpty()) {
            put(page, "card_payday_note", tr(player, "no_cycle"));
            return;
        }
        put(page, "card_payday_note", tr(player, "last_tax", Component.text("+" + amount(player, report.totalTaxRevenue()))));
        page.hover("card:payday", tip(tr(player, "last_payday")).icon("coins", COPPER)
                .value(tr(player, "tax"), Component.text("+" + amount(player, report.totalTaxRevenue()), SEA))
                .value(tr(player, "upkeep"), Component.text("-" + amount(player, faction.getEconomy().getLastUpkeepCost())))
                .value(tr(player, "unrest"), Component.text(number(player, report.unrestAfter()))));
    }

    private void trend(Player player, Faction faction, Rhea.DialogBuilder page) {
        put(page, "trend_heading", tr(player, "trend_heading"));
        List<Double> people = new ArrayList<>();
        List<RheaTip> tips = new ArrayList<>();
        for (EconomyHistory.Sample sample : lastDays(faction)) {
            int count = sample.population().values().stream().mapToInt(EconomyHistory.PopulationSample::count).sum();
            people.add((double) count);
            RheaTip tip = tip(day(player, sample)).icon("users", COPPER).value(tr(player, "population"), text(player, count));
            for (PopulationLevel level : PopulationLevel.values()) {
                EconomyHistory.PopulationSample value = sample.population().get(level);
                if (value != null && value.count() > 0) tip.value(name(player, level.displayName()).color(SOFT), text(player, value.count()));
            }
            tips.add(tip.value(tr(player, "tax"), Component.text("+" + amount(player, sample.tax()))));
        }
        page.bars("trend", people, people.stream().map(count -> 0.0).toList(), SEA, SEA);
        page.barHovers("trend", tips);
    }

    /** Something the town could take care of, with the page that shows it. */
    private record Todo(String icon, TextColor color, Component title, Component detail, Consumer<Player> open) { }

    /** The most urgent things first. */
    private List<Todo> todos(Player player, Faction faction) {
        List<Todo> todos = new ArrayList<>();
        List<Resource> missing = goods.runningOut(faction);
        if (!missing.isEmpty()) {
            Resource first = missing.getFirst();
            todos.add(new Todo(FactionGoodsUi.icon(first), RED, tr(player, "todo_short", names(player, missing)),
                    name(player, first.displayName()).append(Component.text(" · ")).append(goods.status(player, goods.forecast(faction, first))),
                    click -> showGood(click, faction, first)));
        }
        List<BuildSite> broken = faction.getFactionBuildings().stream().filter(site -> site.getState() == BuildSiteState.DENIED
                || site.getState() == BuildSiteState.DAMAGED).toList();
        if (!broken.isEmpty()) todos.add(new Todo("alert", RED, tr(player, "todo_sites", Component.text(broken.size())),
                list(broken.stream().map(site -> name(player, buildingName(site.getBuilding().getId()))).toList(), 3),
                click -> buildings.showSite(click, broken.getFirst())));
        for (PopulationLevel level : PopulationLevel.values()) {
            if (faction.getPopulation(level) > 0 && faction.getHappiness(level) < .4) {
                todos.add(new Todo("mood_low", RED, tr(player, "todo_unhappy", name(player, level.displayName())),
                        tr(player, "mood_value", Component.text(percent(faction.getHappiness(level)))),
                        click -> showPopulation(click, faction, level)));
            }
        }
        for (PopulationLevel level : PopulationLevel.values()) {
            int count = faction.getPopulation(level), homes = FactionCitizenUi.housing(faction, level);
            if (count > 0 && count >= homes) todos.add(new Todo("home", COPPER, tr(player, "todo_housing", name(player, level.displayName())),
                    tr(player, "housing_of", text(player, count), text(player, homes)), click -> showPopulation(click, faction, level)));
        }
        List<Resource> full = goods.full(faction);
        if (!full.isEmpty()) todos.add(new Todo("other", COPPER, tr(player, "todo_full", Component.text(full.size())), names(player, full),
                click -> showResources(click, faction, full.getFirst())));
        List<Building> fresh = buildings.newBuildings(faction);
        if (!fresh.isEmpty()) todos.add(new Todo("hammer", SEA, tr(player, "todo_new", Component.text(fresh.size())),
                list(fresh.stream().map(building -> name(player, buildingName(building.getId()))).toList(), 3),
                click -> buildings.showReady(click, faction)));
        return todos;
    }

    private Component names(Player player, List<Resource> resources) {
        return list(resources.stream().map(resource -> name(player, resource.displayName())).toList(), 3);
    }

    void pager(Player player, Rhea.DialogBuilder page, int current, int last,
               Consumer<Player> previous, Consumer<Player> next) {
        put(page, "page_number", Component.text((current + 1) + " / " + (last + 1)));
        if (current > 0) {
            put(page, "page_prev", tr(player, "previous"));
            page.action("page:prev", previous);
        }
        if (current < last) {
            put(page, "page_next", tr(player, "next"));
            page.action("page:next", next);
        }
    }

    Component buildingName(String id) {
        return Component.translatable("factions.building.buildings." + id + ".name");
    }
}

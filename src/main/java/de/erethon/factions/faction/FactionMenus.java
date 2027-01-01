package de.erethon.factions.faction;

import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.economy.FEconomy;
import de.erethon.factions.economy.gui.FactionEconomyUi;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.recruitment.RecruitmentDialogs;
import de.erethon.rhea.Rhea;
import de.erethon.rhea.RheaTemplate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;

/** The painted faction profile ({@code /f show}) and the searchable list of all factions ({@code /f list}). */
public final class FactionMenus {

    private static final TextColor COPPER = TextColor.color(0xF0C878);
    private static final TextColor MUTED = TextColor.color(0x9CA7A9);
    private static final int MEMBER_ROWS = 6;
    private static final int LIST_ROWS = 6;
    private static final int MAX_QUERY = 32;

    private static FactionMenus instance;

    private final Factions plugin = Factions.get();
    private final Rhea rhea = new Rhea(plugin);
    private final RheaTemplate profile = template("faction-profile");
    private final RheaTemplate profileMember = template("faction-profile-member");
    private final RheaTemplate profilePlain = template("faction-profile-plain");
    private final RheaTemplate list = template("faction-list");

    /** Which factions the list shows. */
    public enum Status {
        ALL, OPEN, RECRUITING;

        Status next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    /** How the list is ordered. */
    public enum Sort {
        NAME, MEMBERS, LEVEL;

        Sort next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    /** Everything the list remembers between clicks. {@code alliance} is an alliance ID or {@code null} for all. */
    public record ListState(@NotNull String query, @Nullable Integer alliance, @NotNull Status status, @NotNull Sort sort, int page) {

        public static final ListState DEFAULT = new ListState("", null, Status.ALL, Sort.NAME, 0);

        ListState query(String value) {
            return new ListState(value, alliance, status, sort, 0);
        }

        ListState alliance(Integer value) {
            return new ListState(query, value, status, sort, 0);
        }

        ListState status(Status value) {
            return new ListState(query, alliance, value, sort, 0);
        }

        ListState sort(Sort value) {
            return new ListState(query, alliance, status, value, 0);
        }

        ListState page(int value) {
            return new ListState(query, alliance, status, sort, value);
        }
    }

    private FactionMenus() {
    }

    public static @NotNull FactionMenus get() {
        if (instance == null) instance = new FactionMenus();
        return instance;
    }

    private RheaTemplate template(String id) {
        return RheaTemplate.read(plugin, "rhea/templates/" + id + ".json");
    }

    /* Profile */

    public void showProfile(@NotNull Player player, @NotNull Faction faction) {
        showProfile(player, faction, 0);
    }

    public void showProfile(@NotNull Player player, @NotNull Faction faction, int memberPage) {
        if (plugin.getFactionCache().getById(faction.getId()) != faction) {
            // Disbanded while the window was open.
            showList(player, ListState.DEFAULT);
            return;
        }
        FPlayer viewer = plugin.getFPlayerCache().getByPlayer(player);
        Locale locale = player.locale();
        MainAction main = mainAction(player, viewer, faction);
        boolean member = viewer != null && faction.isMember(viewer);
        Rhea.DialogBuilder page = rhea.dialog(main == null ? profilePlain : member ? profileMember : profile, tr(player, "window"), tr(player, "close"));
        Consumer<Player> reopen = clicker -> showProfile(clicker, faction, memberPage);
        page.route("faction-profile:" + faction.getId(), reopen);

        put(page, "title", Component.text(faction.getName(), NamedTextColor.WHITE));
        String levelTitle = plugin.getFactionTitles().faction(faction, locale);
        put(page, "subtitle", Component.text(faction.hasLongName() && !faction.getLongName().isBlank() ? faction.getLongName() : levelTitle));

        Alliance alliance = faction.getAlliance();
        List<UUID> members = sortedMembers(faction);
        long online = members.stream().filter(uuid -> Bukkit.getPlayer(uuid) != null).count();
        fact(player, page, 0, "fact.shortName", Component.text(faction.getDisplayShortName()));
        fact(player, page, 1, "fact.alliance", alliance == null ? tr(player, "none") : alliance.getColoredName());
        fact(player, page, 2, "fact.level", Component.text(levelTitle));
        fact(player, page, 3, "fact.coreRegion", Component.text(faction.getCoreRegion().getName()));
        fact(player, page, 4, "fact.leader", Component.text(displayName(faction, faction.getAdmin(), locale)));
        fact(player, page, 5, "fact.members", tr(player, "fact.membersValue", Component.text(members.size()),
                Component.text(faction.getMaxMembers()), Component.text(online)));
        Component money = Component.text(faction.getFAccount().getFormatted(faction.getFAccount().getBalance(FEconomy.TAX_CURRENCY)));
        if (faction.hasCurrentTaxDebt()) {
            money = money.append(Component.text(" (" + faction.getFAccount().getFormatted(faction.getCurrentTaxDebt()) + ")", NamedTextColor.RED));
        }
        fact(player, page, 6, "fact.money", money);
        String access = faction.isOpen() ? "access.open" : faction.getRecruitment().isPosted() ? "access.recruiting" : "access.invite";
        fact(player, page, 7, "fact.access", tr(player, access));

        put(page, "description_heading", tr(player, "description"));
        put(page, "description", faction.displayDescription());

        put(page, "members_heading", tr(player, "membersHeading", Component.text(members.size()), Component.text(faction.getMaxMembers())));
        int lastPage = Math.max(0, (members.size() - 1) / MEMBER_ROWS);
        int current = Math.clamp(memberPage, 0, lastPage);
        for (int i = 0; i < MEMBER_ROWS; i++) {
            int index = current * MEMBER_ROWS + i;
            if (index >= members.size()) break;
            UUID uuid = members.get(index);
            boolean isOnline = Bukkit.getPlayer(uuid) != null;
            Component dot = Component.text("● ", isOnline ? NamedTextColor.GREEN : NamedTextColor.DARK_GRAY);
            Component name = Component.text(displayName(faction, uuid, locale),
                    faction.isAdmin(uuid) ? COPPER : NamedTextColor.WHITE);
            put(page, "member_" + i, dot.append(name));
            page.hover("member:" + i, Component.text(displayName(faction, uuid, locale), COPPER).appendNewline()
                    .append(tr(player, isOnline ? "online" : "offline")));
        }
        put(page, "members_page", Component.text((current + 1) + " / " + (lastPage + 1)));
        if (current > 0) {
            put(page, "members_prev", tr(player, "previous"));
            page.action("members:prev", clicker -> showProfile(clicker, faction, current - 1));
        }
        if (current < lastPage) {
            put(page, "members_next", tr(player, "next"));
            page.action("members:next", clicker -> showProfile(clicker, faction, current + 1));
        }

        put(page, "list_button", tr(player, "allFactions"));
        page.action("profile:list", clicker -> showList(clicker, ListState.DEFAULT));
        if (main != null) {
            put(page, "main_button", tr(player, main.label()));
            page.action("profile:main", main.action());
            page.hover("profile:main", tr(player, main.label() + "Hover", Component.text(faction.getName())));
        }
        if (member) {
            put(page, "war_button", tr(player, "button.war"));
            page.action("profile:war", clicker -> FactionEconomyUi.get().war().open(clicker));
            page.hover("profile:war", tr(player, "button.warHover"));
        }
        page.show(player);
    }

    private record MainAction(String label, Consumer<Player> action) {
    }

    /** The one thing the viewer can do with this faction, if any. */
    private @Nullable MainAction mainAction(Player player, FPlayer viewer, Faction faction) {
        if (viewer == null) return null;
        if (faction.isMember(viewer)) {
            return new MainAction("button.ledger", clicker -> FactionEconomyUi.get().open(clicker, faction));
        }
        if (viewer.hasFaction()) return null;
        if (faction.isOpen() || faction.isInvitedPlayer(viewer)) {
            return new MainAction("button.join", clicker -> {
                clicker.performCommand("factions join " + faction.getId());
                showProfile(clicker, faction, 0);
            });
        }
        if (faction.getRecruitment().isPosted()) {
            return new MainAction("button.poster", clicker -> RecruitmentDialogs.showPoster(clicker, faction, faction.getAlliance()));
        }
        return null;
    }

    private void fact(Player player, Rhea.DialogBuilder page, int index, String label, Component value) {
        put(page, "label_" + index, tr(player, label));
        put(page, "value_" + index, value);
    }

    /** Leader first, then officers, then whoever is online, then by name. */
    private List<UUID> sortedMembers(Faction faction) {
        List<UUID> members = new ArrayList<>(faction.getMembers().stream().toList());
        members.sort(Comparator.<UUID>comparingInt(uuid -> faction.isAdmin(uuid) ? 0 : faction.isMod(uuid) ? 1 : 2)
                .thenComparing(uuid -> Bukkit.getPlayer(uuid) == null)
                .thenComparing(uuid -> plugin.getFPlayerCache().getLastKnownName(uuid), String.CASE_INSENSITIVE_ORDER));
        return members;
    }

    private String displayName(Faction faction, UUID uuid, Locale locale) {
        String name = plugin.getFPlayerCache().getLastKnownName(uuid);
        return faction.isAdmin(uuid) || faction.isMod(uuid) ? plugin.getFactionTitles().rank(faction, uuid, locale) + " " + name : name;
    }

    /* List */

    public void showList(@NotNull Player player, @NotNull ListState state) {
        Locale locale = player.locale();
        FPlayer viewer = plugin.getFPlayerCache().getByPlayer(player);
        Faction own = viewer == null ? null : viewer.getFaction();
        List<Alliance> alliances = plugin.getAllianceCache().getCache().values().stream()
                .sorted(Comparator.comparingInt(Alliance::getId)).toList();
        Alliance allianceFilter = state.alliance() == null ? null : plugin.getAllianceCache().getById(state.alliance());
        ListState current = allianceFilter == null && state.alliance() != null ? state.alliance(null) : state;

        List<Faction> all = new ArrayList<>(plugin.getFactionCache().getCache().values());
        List<Faction> shown = all.stream()
                .filter(faction -> allianceFilter == null || faction.getAlliance() == allianceFilter)
                .filter(faction -> switch (current.status()) {
                    case ALL -> true;
                    case OPEN -> faction.isOpen();
                    case RECRUITING -> faction.getRecruitment().isPosted();
                })
                .filter(faction -> matches(faction, current.query()))
                .sorted(comparator(current.sort()))
                .toList();

        Rhea.DialogBuilder page = rhea.dialog(list, tr(player, "window"), tr(player, "close"));
        page.route("faction-list", clicker -> showList(clicker, current));
        put(page, "title", tr(player, "listTitle"));
        put(page, "subtitle", shown.size() == all.size()
                ? tr(player, "listCount", Component.text(all.size()))
                : tr(player, "listFiltered", Component.text(shown.size()), Component.text(all.size())));

        Component allianceLabel = allianceFilter == null ? tr(player, "filter.all") : allianceFilter.getColoredName();
        put(page, "filter_alliance", active(tr(player, "filter.alliance", allianceLabel), allianceFilter != null));
        page.action("filter:alliance", clicker -> showList(clicker, current.alliance(nextAlliance(alliances, allianceFilter))));
        page.hover("filter:alliance", tr(player, "filter.allianceHover"));
        put(page, "filter_status", active(tr(player, "filter.status", tr(player, "status." + current.status().name().toLowerCase(Locale.ROOT))),
                current.status() != Status.ALL));
        page.action("filter:status", clicker -> showList(clicker, current.status(current.status().next())));
        page.hover("filter:status", tr(player, "filter.statusHover"));
        put(page, "filter_sort", tr(player, "filter.sort", tr(player, "sort." + current.sort().name().toLowerCase(Locale.ROOT))));
        page.action("filter:sort", clicker -> showList(clicker, current.sort(current.sort().next())));
        page.hover("filter:sort", tr(player, "filter.sortHover"));
        page.action("search:open", clicker -> showSearch(clicker, current));
        page.hover("search:open", tr(player, "filter.searchHover"));
        if (current.query().isEmpty()) {
            put(page, "search", tr(player, "searchField").color(MUTED));
            page.action("search:clear", clicker -> showSearch(clicker, current));
            page.hover("search:clear", tr(player, "filter.searchHover"));
        } else {
            put(page, "search", Component.text(current.query(), COPPER));
            put(page, "search_clear", Component.text("×"));
            page.action("search:clear", clicker -> showList(clicker, current.query("")));
            page.hover("search:clear", tr(player, "filter.clearHover"));
        }

        put(page, "col_name", tr(player, "column.name"));
        put(page, "col_alliance", tr(player, "column.alliance"));
        put(page, "col_level", tr(player, "column.level"));
        put(page, "col_members", tr(player, "column.members"));

        int lastPage = Math.max(0, (shown.size() - 1) / LIST_ROWS);
        int pageIndex = Math.clamp(current.page(), 0, lastPage);
        ListState onPage = current.page(pageIndex);
        if (shown.isEmpty()) {
            put(page, "name_0", tr(player, "empty").color(MUTED).decoration(TextDecoration.BOLD, false));
        }
        for (int i = 0; i < LIST_ROWS; i++) {
            int index = pageIndex * LIST_ROWS + i;
            if (index >= shown.size()) break;
            Faction faction = shown.get(index);
            Component name = Component.text(faction.getName(), faction == own ? COPPER : NamedTextColor.WHITE);
            if (faction.hasShortName() && !faction.getShortName().isBlank() && !faction.getShortName().equals(faction.getName())) {
                name = name.append(Component.text(" [" + faction.getShortName() + "]", MUTED).decoration(TextDecoration.BOLD, false));
            }
            put(page, "name_" + i, name);
            put(page, "alliance_" + i, faction.getAlliance() == null ? tr(player, "none").color(MUTED) : faction.getAlliance().getColoredName());
            put(page, "level_" + i, Component.text(plugin.getFactionTitles().faction(faction, locale)));
            put(page, "members_" + i, Component.text(faction.getMembers().size() + "/" + faction.getMaxMembers()));
            page.action("faction:" + i, clicker -> showProfile(clicker, faction, 0));
            page.hover("faction:" + i, rowHover(player, faction, locale));
        }
        put(page, "page_number", Component.text((pageIndex + 1) + " / " + (lastPage + 1)));
        if (pageIndex > 0) {
            put(page, "page_prev", tr(player, "previous"));
            page.action("page:prev", clicker -> showList(clicker, onPage.page(pageIndex - 1)));
        }
        if (pageIndex < lastPage) {
            put(page, "page_next", tr(player, "next"));
            page.action("page:next", clicker -> showList(clicker, onPage.page(pageIndex + 1)));
        }
        put(page, "hint", tr(player, "hint"));

        page.show(player);
    }

    /** Minecraft only draws text fields below a page, so the search has a window of its own. */
    private void showSearch(Player player, ListState state) {
        FDialogFactory.showInputs(player, Component.translatable("factions.factionMenu.search"), List.of(),
                List.of(FDialogFactory.field(player, "query", Component.translatable("factions.factionMenu.searchField"), state.query(), MAX_QUERY)),
                Component.translatable("factions.factionMenu.search"), (submitter, response) -> {
                    String text = response.getText("query");
                    showList(submitter, state.query(text == null ? "" : text.strip()));
                });
    }

    private Component rowHover(Player player, Faction faction, Locale locale) {
        Component hover = Component.text(faction.getDisplayLongName(), COPPER);
        hover = hover.appendNewline().append(tr(player, "hover.leader", Component.text(displayName(faction, faction.getAdmin(), locale))));
        hover = hover.appendNewline().append(tr(player, "hover.coreRegion", Component.text(faction.getCoreRegion().getName())));
        long online = faction.getMembers().stream().filter(uuid -> Bukkit.getPlayer(uuid) != null).count();
        hover = hover.appendNewline().append(tr(player, "hover.online", Component.text(online)));
        String description = faction.getDescription() == null ? FMessage.GENERAL_DEFAULT_DESCRIPTION.plain(locale) : faction.getDescription();
        if (description.length() > 120) description = description.substring(0, 117) + "…";
        hover = hover.appendNewline().append(Component.text(description, NamedTextColor.GRAY));
        return hover.appendNewline().append(tr(player, "hover.click"));
    }

    private static boolean matches(Faction faction, String query) {
        if (query.isEmpty()) return true;
        String needle = query.toLowerCase(Locale.ROOT);
        if (contains(faction.getName(), needle) || contains(faction.getShortName(), needle) || contains(faction.getLongName(), needle)) {
            return true;
        }
        if (faction.getAlliance() != null && (contains(faction.getAlliance().getName(), needle)
                || contains(faction.getAlliance().getShortName(), needle))) {
            return true;
        }
        return faction.getMembers().stream()
                .anyMatch(uuid -> contains(Factions.get().getFPlayerCache().getLastKnownName(uuid), needle));
    }

    private static boolean contains(@Nullable String value, String needle) {
        return value != null && value.replace('_', ' ').toLowerCase(Locale.ROOT).contains(needle.replace('_', ' '));
    }

    private static Comparator<Faction> comparator(Sort sort) {
        Comparator<Faction> byName = Comparator.comparing(Faction::getName, String.CASE_INSENSITIVE_ORDER);
        return switch (sort) {
            case NAME -> byName;
            case MEMBERS -> Comparator.<Faction>comparingInt(faction -> faction.getMembers().size()).reversed().thenComparing(byName);
            case LEVEL -> Comparator.<Faction>comparingInt(faction -> faction.getLevel().ordinal()).reversed()
                    .thenComparing(Comparator.<Faction>comparingInt(faction -> faction.getMembers().size()).reversed())
                    .thenComparing(byName);
        };
    }

    /** All, then each alliance in turn, then all again. */
    private static @Nullable Integer nextAlliance(List<Alliance> alliances, @Nullable Alliance current) {
        int index = current == null ? -1 : alliances.indexOf(current);
        return index + 1 < alliances.size() ? alliances.get(index + 1).getId() : null;
    }

    /* Helpers */

    private static Component active(Component label, boolean active) {
        return active ? label.colorIfAbsent(COPPER) : label;
    }

    private static Component tr(Player player, String key, Component... args) {
        return FactionEconomyUi.printable(FDialogFactory.localize(player, Component.translatable("factions.factionMenu." + key, args)));
    }

    private static void put(Rhea.DialogBuilder page, String slot, Component value) {
        page.slot(slot, FactionEconomyUi.printable(value));
    }
}

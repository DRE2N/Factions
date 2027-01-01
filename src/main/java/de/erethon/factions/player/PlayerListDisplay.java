package de.erethon.factions.player;

import de.erethon.aergia.Aergia;
import de.erethon.aergia.player.EPlayer;
import de.erethon.aergia.scoreboard.EScoreboard;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.region.PvERegion;
import de.erethon.factions.region.Region;
import de.erethon.factions.region.WarRegion;
import de.erethon.factions.war.War;
import de.erethon.factions.war.WarPhase;
import de.erethon.factions.war.WarScore;
import de.erethon.questsxl.player.PlayerUi;
import de.erethon.rhea.RheaText;
import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.region.living.Leader;
import de.erethon.factions.region.living.LivingRegions;
import de.erethon.factions.region.living.LivingUi;
import de.erethon.factions.region.living.Theme;
import de.erethon.factions.region.living.Threat;
import de.erethon.factions.util.PlayerTimer;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The text around the player list: the region above it and the state of the war below it. Aergia sends it, and leaves
 * players alone who see something else there, such as their powers in a dungeon.
 */
public final class PlayerListDisplay {

    private static final int UPDATE_TICKS = 60;
    private static final Key TEXT_FONT = Key.key("factions", "tab");
    private static final Key BOLD_FONT = Key.key("factions", "tab_bold");
    private static final Key TITLE_FONT = Key.key("factions", "tab_title");
    private static final TextColor GOLD = TextColor.color(0xF2D595);
    private static final TextColor CREAM = TextColor.color(0xEDE6D6);
    private static final TextColor MUTED = TextColor.color(0x8C9A92);
    private static final TextColor BLADES = TextColor.color(0xE0705E);
    private static final TextColor CROWN_GOLD = TextColor.color(0xF2C14E);
    private static final TextColor NOBODY = TextColor.color(0x5A605E);
    private static final String SHIELD = "\uE630";
    private static final String SWORDS = "\uE631";
    private static final String CROWN = "\uE632";
    private static final String FLAME = "\uE633";
    private static final String SKULL = "\uE634";
    private static final String SCROLL = "\uE635";
    private static final int METER_WIDTH = 140;
    /** Two halves, moved together by the pixel that follows every glyph. */
    private static final String RULE = "\uE640\uE610\uE641";
    private static final char BAR_START = '\uE650';
    private static final char BAR_END = '\uE651';
    private static final char BAR_PIECE = '\uE652';
    private static final int BAR_BITS = 7;
    private static final int BAR_CAP = 3;
    private static final int ICON_WIDTH = 10;
    private static final int ICON_GAP = 3;
    private static final int MIN_COLUMN = 72;
    private static final int COLUMN_PADDING = 10;

    /** One alliance in the war. */
    record Side(@NotNull String name, @NotNull TextColor color, int score, int gain) {
    }

    private static RheaText font;

    private final Factions plugin;

    public PlayerListDisplay(@NotNull Factions plugin) {
        this.plugin = plugin;
        EScoreboard board = Aergia.inst().getEScoreboard();
        board.setHeaderBuilder(this::header);
        board.setFooterBuilder(this::footer);
        PlayerTimer.start(plugin, UPDATE_TICKS, UPDATE_TICKS, PlayerListDisplay::update);
    }

    static void update(@NotNull Player player) {
        EPlayer entry = Aergia.inst().getEPlayerCache().getByUniqueIdIfCached(player.getUniqueId());
        if (entry != null) Aergia.inst().getEScoreboard().updatePlayerList(entry);
    }

    // -- Region

    private Component header(EPlayer entry) {
        Player player = entry.getPlayer();
        boolean painted = RegionTitle.painted(player);
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayerIfCached(player);
        Region region = fPlayer == null ? null : fPlayer.getLastRegion();
        Component place = Component.empty();
        if (region == null) {
            place = place.append(FMessage.GENERAL_WILDERNESS.message().color(MUTED));
        } else {
            if (region instanceof PvERegion pve && pve.getLowerLevelBound() != -1 && pve.getUpperLevelBound() != -1) {
                place = place.append(Component.text("Lv. " + pve.getLowerLevelBound() + "-" + pve.getUpperLevelBound() + "  ", GOLD));
            }
            place = place.append(Component.text(region.getName().replace("_", " "), painted ? soften(region.getType().getColor()) : region.getType().getColor()))
                    .append(Component.text(" · ", MUTED))
                    .append(region.getMode().getName().color(painted ? soften(region.getMode().getColor()) : region.getMode().getColor()));
            if (region.isClaimable() && isUnclaimed(region)) {
                place = place.append(Component.text(" · ", MUTED)).append(Component.translatable("factions.playerList.claimable", painted ? soften(NamedTextColor.GREEN) : NamedTextColor.GREEN));
            }
        }
        Component title = Component.text("Erethon", GOLD);
        List<Component> lines = new ArrayList<>();
        if (!painted) {
            lines.addAll(List.of(title, place));
        } else {
            lines.addAll(List.of(Component.empty(), title.font(TITLE_FONT), Component.text(RULE, NamedTextColor.WHITE).font(TEXT_FONT), place.font(BOLD_FONT)));
        }
        LivingRegions living = plugin.getLivingRegions();
        if (living != null && living.isActive(region)) lines.addAll(danger(danger(player, living, region), painted));
        lines.add(Component.empty());
        return painted ? stack(lines).shadowColor(ShadowColor.none()) : stack(lines);
    }

    // -- Enemies in the region

    /** What is going on in a region enemies fight for. */
    record Danger(@NotNull Component name, @NotNull TextColor color, double value, @Nullable String enemies, @Nullable String leader, long contracts) {
    }

    private static Danger danger(Player player, LivingRegions living, Region region) {
        Threat threat = living.threat(region);
        Theme theme = living.theme(region);
        Leader leader = living.leaderIn(region.getId());
        return new Danger(FDialogFactory.localize(player, threat.displayName()), threat.color(), living.threatValue(region), theme == null ? null : theme.name().in(player.locale()),
                leader == null ? null : leader.fullName(player.locale()), LivingUi.openContracts(player, living, region));
    }

    static @NotNull List<Component> danger(@NotNull Danger danger, boolean painted) {
        TextColor color = painted ? soften(danger.color()) : danger.color();
        Component state = Component.empty().append(danger.name().color(color)).append(Component.text(" " + Math.round(danger.value()) + " %", color));
        Component enemies = danger.enemies() == null ? null : Component.text(danger.enemies(), CREAM);
        Component leader = danger.leader() == null ? null : icon(SKULL, BLADES, danger.leader(), painted);
        Component contracts = danger.contracts() == 0 ? null : icon(SCROLL, CROWN_GOLD, Component.translatable("factions.playerList.contracts." + (danger.contracts() == 1 ? "one" : "many"), Component.text(danger.contracts())), painted);
        Component gap = Component.text(painted ? space(12) : "  ").font(painted ? TEXT_FONT : null);
        List<Component> lines = new ArrayList<>();
        if (!painted) {
            lines.add(join(gap, state, enemies));
        } else {
            lines.add(Component.empty().append(icon(FLAME, color, state, true)).append(enemies == null ? Component.empty() : gap.append(enemies.font(BOLD_FONT))));
            lines.add(meter(danger.value() / Threat.MAXIMUM, color));
        }
        if (leader != null || contracts != null) lines.add(join(gap, leader, contracts));
        return lines;
    }

    private static Component join(Component gap, @Nullable Component first, @Nullable Component second) {
        if (first == null || second == null) return first == null ? second : first;
        return Component.empty().append(first).append(gap).append(second);
    }

    private static Component icon(String icon, TextColor iconColor, String text, boolean painted) {
        return icon(icon, iconColor, Component.text(text), painted);
    }

    /** Without the fonts there is only the text. */
    private static Component icon(String icon, TextColor iconColor, Component text, boolean painted) {
        if (!painted) return text.colorIfAbsent(iconColor);
        return Component.empty().append(Component.text(icon + space(ICON_GAP), iconColor).font(TEXT_FONT)).append(text.colorIfAbsent(CREAM).font(BOLD_FONT));
    }

    private static Component meter(double fraction, TextColor color) {
        int inside = METER_WIDTH - 2 * BAR_CAP, filled = Math.clamp(Math.round(inside * fraction), 0, inside);
        return Component.empty().font(TEXT_FONT).append(Component.text(BAR_START + "\uE610" + pieces(filled), filled > 0 ? color : NOBODY))
                .append(Component.text(pieces(inside - filled) + BAR_END + "\uE610", filled < inside ? NOBODY : color));
    }

    private static boolean isUnclaimed(Region region) {
        if (region.isOwned()) return false;
        return !(region instanceof WarRegion war) || war.getRegionalWarTracker().getOperatingFaction() == null;
    }

    // -- War

    private Component footer(EPlayer entry) {
        if (Bukkit.getPluginManager().isPluginEnabled("QuestsXL") && PlayerUi.isNewcomer(entry.getPlayer())) return Component.empty();
        WarScore score = plugin.getWar() == null ? null : plugin.getWar().getScore();
        if (score == null) return Component.empty();
        List<Side> sides = new ArrayList<>();
        for (Alliance alliance : java.util.Arrays.asList(War.ALLIANCE_RED, War.ALLIANCE_GREEN, War.ALLIANCE_BLUE)) {
            if (alliance == null) continue; // a server may run with fewer sides
            sides.add(new Side(alliance.getName().replace("_", " "), alliance.getColor(), score.getTotalScore(alliance), score.getPotentialPointsNextTick(alliance)));
        }
        if (sides.isEmpty()) return Component.empty();
        WarPhase phase = plugin.getCurrentWarPhase();
        Component next = phase.isInfluencingScoring()
                ? Component.translatable("factions.playerList.nextPoints", Component.text(score.getMinutesUntilNextTick())) : null;
        Player player = entry.getPlayer();
        return war(phase.getDisplayName().message(), sides, next, player.locale(), RegionTitle.painted(player));
    }

    static @NotNull Component war(@NotNull Component phase, @NotNull List<Side> sides, @Nullable Component next, @NotNull Locale locale, boolean painted) {
        int best = sides.stream().mapToInt(Side::score).max().orElse(0);
        boolean leads = best > 0 && sides.stream().filter(side -> side.score() == best).count() == 1;
        List<Component> lines = new ArrayList<>();
        lines.add(Component.empty());
        if (!painted) {
            lines.add(phase.color(GOLD));
            for (Side side : sides) {
                lines.add(Component.text(side.name() + "  ", side.color()).append(Component.text(number(side.score(), locale), CREAM))
                        .append(Component.text("  +" + number(side.gain(), locale), MUTED)));
            }
        } else {
            Component blades = Component.text(SWORDS, BLADES).font(TEXT_FONT);
            Component gap = Component.text(space(6)).font(TEXT_FONT);
            lines.add(Component.empty().append(blades).append(gap).append(phase.color(GOLD).font(TITLE_FONT)).append(gap).append(blades));
            lines.add(Component.text(RULE, NamedTextColor.WHITE).font(TEXT_FONT));
            double widest = sides.stream().mapToDouble(side -> Math.max(width(side.name()), width(number(side.score(), locale)))).max().orElse(0);
            int column = Math.max(MIN_COLUMN, (int) Math.ceil(widest) + ICON_WIDTH + ICON_GAP + COLUMN_PADDING);
            Component names = Component.empty();
            Component scores = Component.empty();
            Component gains = Component.empty();
            for (Side side : sides) {
                TextColor color = soften(side.color());
                names = names.append(cell(SHIELD, color, side.name(), color, column));
                scores = scores.append(cell(leads && side.score() == best ? CROWN : null, CROWN_GOLD, number(side.score(), locale), CREAM, column));
                gains = gains.append(cell(null, color, "+" + number(side.gain(), locale), color, column));
            }
            lines.add(names);
            lines.add(scores);
            lines.add(bar(sides, column * sides.size()));
            lines.add(gains);
        }
        if (next != null) lines.add(painted ? next.color(MUTED).font(TEXT_FONT) : next.color(MUTED));
        lines.add(Component.empty());
        return painted ? stack(lines).shadowColor(ShadowColor.none()) : stack(lines);
    }

    /** Text in the middle of a column, with an optional icon in front. */
    private static Component cell(@Nullable String icon, TextColor iconColor, String text, TextColor color, int column) {
        double content = width(text) + (icon == null ? 0 : ICON_WIDTH + ICON_GAP);
        double left = Math.round((column - content) / 2 * 4) / 4.0;
        Component cell = Component.text(space(left)).font(TEXT_FONT);
        if (icon != null) cell = cell.append(Component.text(icon + space(ICON_GAP), iconColor));
        return Component.empty().append(cell).append(Component.text(text, color).font(BOLD_FONT)).append(Component.text(space(column - content - left)).font(TEXT_FONT));
    }

    /** How the points that are handed out next are shared between the alliances. */
    private static Component bar(List<Side> sides, int width) {
        int[] parts = split(sides.stream().mapToInt(Side::gain).toArray(), width - 2 * BAR_CAP);
        List<Integer> shown = new ArrayList<>();
        for (int i = 0; i < parts.length; i++) if (parts[i] > 0) shown.add(i);
        if (shown.isEmpty()) return Component.text(BAR_START + "\uE610" + pieces(width - 2 * BAR_CAP) + BAR_END + "\uE610", NOBODY).font(TEXT_FONT);
        Component bar = Component.empty();
        for (int i = 0; i < shown.size(); i++) {
            int side = shown.get(i);
            String part = (i == 0 ? BAR_START + "\uE610" : "") + pieces(parts[side]) + (i == shown.size() - 1 ? BAR_END + "\uE610" : "");
            bar = bar.append(Component.text(part, soften(sides.get(side).color())).font(TEXT_FONT));
        }
        return bar;
    }

    /** Shares pixels in proportion to the values, so that they always add up to the whole. */
    static int @NotNull [] split(int @NotNull [] values, int width) {
        int[] parts = new int[values.length];
        long total = Arrays.stream(values).asLongStream().map(value -> Math.max(0, value)).sum();
        if (total == 0) return parts;
        long passed = 0;
        int used = 0;
        for (int i = 0; i < values.length; i++) {
            passed += Math.max(0, values[i]);
            int end = (int) Math.round((double) passed * width / total);
            parts[i] = end - used;
            used = end;
        }
        return parts;
    }

    static @NotNull String pieces(int width) {
        StringBuilder pieces = new StringBuilder();
        int largest = 1 << BAR_BITS - 1;
        for (int left = width; left > 0; ) {
            int piece = Math.min(largest, Integer.highestOneBit(left));
            // Without the pixel that follows every glyph.
            pieces.append((char) (BAR_PIECE + Integer.numberOfTrailingZeros(piece))).append('\uE610');
            left -= piece;
        }
        return pieces.toString();
    }

    /** An empty space of this many pixels, to a quarter. */
    static @NotNull String space(double pixels) {
        long quarters = Math.max(0, Math.round(pixels * 4));
        StringBuilder space = new StringBuilder();
        long whole = quarters / 4;
        for (; whole >= 512; whole -= 256) space.append('\uE608');
        for (int bit = 8; bit >= 0; bit--) if ((whole & 1L << bit) != 0) space.append((char) ('\uE600' + bit));
        if ((quarters & 2) != 0) space.append('\uE621');
        if ((quarters & 1) != 0) space.append('\uE620');
        return space.toString();
    }

    private static String number(int value, Locale locale) {
        return String.format(locale, "%,d", value);
    }

    private static double width(String text) {
        if (font == null) font = new RheaText(PlayerListDisplay.class.getResourceAsStream("/building-panel/title.ttf"), 10, 4);
        return font.width(text, false);
    }

    /** The chat colors are too loud beside the painted parts. */
    private static TextColor soften(TextColor color) {
        return TextColor.lerp(0.3f, color, CREAM);
    }

    /** The player list does not know newline components, so each break is part of a text. */
    private static Component stack(List<Component> lines) {
        Component text = Component.empty().append(lines.getFirst());
        for (Component line : lines.subList(1, lines.size())) text = text.append(Component.text("\n")).append(line);
        return text;
    }
}

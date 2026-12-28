package de.erethon.factions.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.translation.GlobalTranslator;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns the texts of the game into what a website can show. */
final class WebTexts {

    private static final Pattern TAG = Pattern.compile("<[!/#a-zA-Z][^<>]*>");
    private static final Pattern ARGUMENT = Pattern.compile("<arg:(\\d+)>");
    /** A value that only exists for a player in the game, followed by the range it can have. */
    private static final Pattern RANGE = Pattern.compile("\\?×?( s| [⚔✨✚♦])? \\(([\\d,.–×-]*)([^)]*)\\)");
    private static final Pattern UNKNOWN = Pattern.compile("\\?×?( \\S /)? ?");

    private static final Pattern DECIMAL = Pattern.compile("(?<=\\d)\\.(?=\\d{1,2}(?!\\d))");

    /** Words that were divided at the end of a line, but not "Schaden- und" */
    private static final Pattern HYPHEN = Pattern.compile("(?<=\\p{L})- (?=\\p{Ll})(?!(und|oder|and|or) )");
    private static final Pattern SCALING = Pattern.compile("^(Skalierung|Scaling)(?=: )");
    private static final Set<String> NO_PLACEHOLDERS = Set.of("class", "name", "description", "availablePlaceholders", "icon", "coefficients");

    /** {name}, {name.players} or {name.creatures}, each also with a format such as :percent. The same as in SkillText of Hecate. */
    private static final Pattern VALUE = Pattern.compile("\\{([A-Za-z0-9_.]+?)(?:\\.(?:players|creatures))?(?::(\\w+))?}");
    /** What is left of a value that is not known, with the words that lead to it: "heals you for {heal}" is still right without them. */
    private static final Pattern GAP = Pattern.compile("(?:, (?:bis zu|up to) \\? (?:Schaden|damage)|(?<= )(?:for \\? (?:damage|s)|\\? s lang)|(?:(?<!\\p{L})(?:um|bis zu|insgesamt|for|by|up to|a total of) )?\\?(?: %)?)(?: |(?=\\p{Punct})|$)");
    /** Damage in a sentence */
    private static final Pattern DAMAGE = Pattern.compile("\\{([A-Za-z0-9_]+)}(?= (?:Schaden|damage))");
    /** Stars around a trigger or an underscore at the edge of a term */
    private static final Pattern MARK = Pattern.compile("\\*\\*|(?<![\\w{])_(?=\\S)|(?<=\\S)_(?![\\w}])");

    /** @param text  what the skill does, one line per paragraph
     *  @param facts one line per value, such as the cooldown */
    record Description(@NotNull String text, @NotNull List<String> facts) {
    }

    private WebTexts() {
    }

    /** The text of a skill or trait file in the language, or in the one it has. */
    static @NotNull String name(@NotNull ConfigurationSection data, @NotNull String language, @NotNull String fallback) {
        String name = data.getString("name." + language, data.getString("name.en"));
        if (name == null && data.isString("name")) {
            name = data.getString("name");
        }
        return name == null || name.isBlank() ? fallback : plain(name);
    }

    /**
     * Skills have a short text and details under "tooltip". Traits and older skills have a description that is made of the
     * lines of a tooltip: a headline, a few wrapped lines of text and then the values.
     * Values that depend on the attributes of the player are shown as the range the file gives for them.
     */
    static @NotNull Description description(@NotNull ConfigurationSection data, @NotNull String language) {
        ConfigurationSection tooltip = data.getConfigurationSection("tooltip");
        if (tooltip != null) {
            List<String> paragraphs = tooltip.getStringList("text." + language);
            if (paragraphs.isEmpty()) paragraphs = tooltip.getStringList(language.equals("de") ? "text.en" : "text.de");
            if (!paragraphs.isEmpty()) return tooltip(data, tooltip, paragraphs, language);
        }
        List<String> lines = data.getStringList("description." + language);
        if (lines.isEmpty()) lines = data.getStringList("description.en");
        if (lines.isEmpty()) lines = data.getStringList("description");
        List<List<String>> blocks = new ArrayList<>();
        blocks.add(new ArrayList<>());
        for (String line : lines) {
            String plain = plain(fill(line, data));
            if (!plain.isEmpty()) {
                blocks.getLast().add(plain);
            } else if (!blocks.getLast().isEmpty()) {
                blocks.add(new ArrayList<>());
            }
        }
        blocks.removeIf(List::isEmpty);
        if (blocks.size() > 1 && blocks.getFirst().size() == 1) {
            blocks.removeFirst();
        }
        if (blocks.isEmpty()) {
            return new Description("", List.of());
        }
        List<String> facts = new ArrayList<>();
        blocks.stream().skip(1).flatMap(List::stream).forEach(line -> {
            if (!facts.isEmpty() && continues(facts.getLast(), line)) {
                facts.add(facts.removeLast() + " " + line);
            } else {
                facts.add(line);
            }
        });
        return new Description(decimals(HYPHEN.matcher(String.join(" ", blocks.getFirst())).replaceAll(""), language),
                known(facts).stream().map(fact -> decimals(fact, language)).toList());
    }

    private static Description tooltip(ConfigurationSection data, ConfigurationSection tooltip, List<String> paragraphs, String language) {
        boolean german = language.equals("de");
        List<String> text = paragraphs.stream().map(paragraph -> GAP.matcher(values(damage(paragraph, data), data)).replaceAll("").replaceAll(" (?=[.,;:])", "").strip())
                .filter(paragraph -> !paragraph.isEmpty()).toList();
        List<String> facts = new ArrayList<>();
        // The game shows these three as symbols above the text.
        if (data.getDouble("cooldown") > 0) facts.add((german ? "Abklingzeit: " : "Cooldown: ") + number(data.get("cooldown")) + " s");
        if (data.getInt("energyCost") > 0) {
            facts.add((german ? "Energiekosten: " : "Energy cost: ") + number(data.get("energyCost")));
        } else if (data.getInt("energyBuildUpFromUse") > 0) {
            facts.add((german ? "Energie erhalten: " : "Energy gained: ") + number(data.get("energyBuildUpFromUse")));
        }
        String reach = tooltip.getString("reach");
        if (reach != null && !value(data, reach).equals("?")) {
            String label = reach.toLowerCase(Locale.ROOT).endsWith("radius") ? "Radius: " : german ? "Reichweite: " : "Range: ";
            facts.add(label + value(data, reach) + (german ? " Blöcke" : " blocks"));
        }
        for (Map<?, ?> detail : tooltip.getMapList("details")) {
            String label = translated(detail.get("label"), language);
            String value = detail.get("scaling") == null ? values(translated(detail.get("value"), language), data) : null;
            if (value == null) {
                String scaling = scaling(data, detail.get("scaling").toString(), label, german);
                if (scaling != null) facts.add(scaling);
            } else if (!value.isBlank() && !value.contains("?")) {
                facts.add(label.isEmpty() ? value : label + ": " + value);
            }
        }
        return new Description(finish(String.join("\n", text), language), facts.stream().map(fact -> finish(fact, language)).toList());
    }

    private static String finish(String text, String language) {
        return language.equals("de") ? decimals(text, language) : text.replace(" %", "%");
    }

    /** Damage that is the same against creatures and players can stand in a sentence, as the share of the attribute it is. */
    private static String damage(String text, ConfigurationSection data) {
        return DAMAGE.matcher(text).replaceAll(match -> {
            String creatures = coefficient(data, "entities", match.group(1));
            String players = coefficient(data, "players", match.group(1));
            boolean same = creatures != null && players != null && data.getDouble(creatures) == data.getDouble(players);
            return Matcher.quoteReplacement(same ? Math.round(data.getDouble(creatures) * 100) + " % " + symbol(creatures).strip() : match.group());
        });
    }

    /** Fills in what the file knows and removes the formatting. The rest are question marks. */
    private static String values(String text, ConfigurationSection data) {
        String filled = VALUE.matcher(text).replaceAll(match -> {
            String value = value(data, match.group(1));
            return Matcher.quoteReplacement(match.group(2) == null || value.equals("?") ? value : format(value, match.group(2)));
        });
        return plain(MARK.matcher(filled).replaceAll("")).replaceAll("\\s+", " ");
    }

    /** @param value a number or a range */
    private static String format(String value, String format) {
        List<String> numbers = new ArrayList<>();
        for (String part : value.split("–")) {
            double number;
            try {
                number = Double.parseDouble(part);
            } catch (NumberFormatException notANumber) {
                return value;
            }
            numbers.add(switch (format) {
                case "percent" -> String.valueOf(Math.round(number * 100));
                case "more", "bonus" -> String.valueOf(Math.round((number - 1) * 100));
                case "seconds" -> number(Math.round(number * 5) / 100.0);
                default -> part;
            });
        }
        String joined = String.join("–", numbers);
        return switch (format) {
            case "percent", "more" -> joined + " %";
            case "bonus" -> "+" + joined + " %";
            default -> joined;
        };
    }

    /** What the damage or healing is multiplied with, which nobody has to be in the game for. */
    private static @Nullable String scaling(ConfigurationSection data, String name, String label, boolean german) {
        String creatures = coefficient(data, "entities", name);
        String players = coefficient(data, "players", name);
        if (creatures == null && players == null) return null;
        String symbol = symbol(creatures == null ? players : creatures);
        if (label.isEmpty()) label = symbol.equals("✚ ") ? german ? "Heilung" : "Healing" : german ? "Schaden" : "Damage";
        String forCreatures = creatures == null ? null : "×" + number(data.get(creatures));
        String forPlayers = players == null ? null : "×" + number(data.get(players));
        if (forCreatures != null && forCreatures.equals(forPlayers)) return label + ": " + symbol + forCreatures;
        List<String> sides = new ArrayList<>();
        if (forCreatures != null) sides.add(forCreatures + (german ? " Kreaturen" : " mobs"));
        if (forPlayers != null) sides.add(forPlayers + (german ? " Spieler" : " players"));
        return label + ": " + symbol + String.join(" / ", sides);
    }

    private static String symbol(String attribute) {
        return attribute.endsWith("physical") ? "⚔ " : attribute.endsWith("magical") ? "✨ " : attribute.contains("healing") ? "✚ " : "";
    }

    /** @param name a part of the skill, or "physical" and "magical" if the skill has only one part
     *  @return     the path of its first coefficient */
    private static @Nullable String coefficient(ConfigurationSection data, String side, String name) {
        String path = "coefficients." + side;
        ConfigurationSection all = data.getConfigurationSection(path);
        if (all == null) return null;
        ConfigurationSection part = all.getConfigurationSection(name);
        if (part != null) return part.getKeys(false).stream().findFirst().map(key -> path + "." + name + "." + key).orElse(null);
        return all.getKeys(false).stream().filter(key -> key.endsWith("_" + name)).findFirst().map(key -> path + "." + key).orElse(null);
    }

    /** Some texts are the same in both languages. */
    private static String translated(@Nullable Object text, String language) {
        if (!(text instanceof Map<?, ?> languages)) return text == null ? "" : plain(text.toString());
        Object own = languages.get(language);
        if (own == null) own = languages.get(language.equals("de") ? "en" : "de");
        return own == null ? "" : plain(own.toString());
    }

    /** The damage of a player is unknown here, so its line only gives its name to the scaling that follows it. */
    private static List<String> known(List<String> facts) {
        List<String> known = new ArrayList<>();
        String label = null;
        for (String fact : facts) {
            String text = known(fact);
            if (text.isEmpty()) {
                label = fact.contains(": ") ? fact.substring(0, fact.indexOf(": ")) : null;
                continue;
            }
            known.add(label == null ? text : SCALING.matcher(text).replaceFirst(Matcher.quoteReplacement(label)));
            label = null;
        }
        return known;
    }

    /** Replaces values that only exist in the game with their range, and leaves out the parts that do not have one. */
    private static String known(String fact) {
        List<String> parts = new ArrayList<>();
        for (String part : fact.split("; (?![^(]*\\))")) {
            String ranges = RANGE.matcher(part).replaceAll("$2$1$3");
            if (ranges.contains("?") && ranges.equals(part) && !ranges.contains("–")) continue;
            parts.add(UNKNOWN.matcher(ranges).replaceAll("").strip());
        }
        return String.join("; ", parts);
    }

    private static String decimals(String text, String language) {
        return language.equals("de") ? DECIMAL.matcher(text).replaceAll(",") : text;
    }

    /** Whether the line only starts because the one before it was full. */
    private static boolean continues(String previous, String line) {
        boolean open = previous.chars().filter(c -> c == '(').count() > previous.chars().filter(c -> c == ')').count();
        boolean cut = previous.matches(".*(\\d| je|:)") && line.length() <= 20 && !line.contains(":");
        return open || cut || previous.endsWith("/") || line.length() < 4 || Character.isLowerCase(line.charAt(0)) || Character.isDigit(line.charAt(0)) || "?⚔✨✚♦×(".indexOf(line.charAt(0)) >= 0;
    }

    private static String fill(String line, ConfigurationSection data) {
        return ARGUMENT.matcher(line).replaceAll(match -> {
            String path = data.getString("availablePlaceholders." + match.group(1));
            if (path == null) path = placeholder(data, Integer.parseInt(match.group(1)));
            String value = path == null ? "?" : value(data, path);
            // Some lines tell the range themselves.
            if (value.contains("–") && RANGE.matcher("?" + TAG.matcher(line.substring(match.end())).replaceAll("")).lookingAt()) value = "?";
            return Matcher.quoteReplacement(value);
        });
    }

    /** @return ? if the value depends on the player */
    private static String value(ConfigurationSection data, String name) {
        // The game multiplies coefficients with the attributes of the player, on their own they would look like damage.
        if (name.startsWith("coefficients.") || data.isConfigurationSection(name)) return "?";
        if (data.contains(name)) return number(data.get(name));
        // Skills calculate some values from the ones in their file and name them like this.
        if (data.contains(name + "Min") && data.contains(name + "Max")) return number(data.get(name + "Min")) + "–" + number(data.get(name + "Max"));
        String base = name.replaceFirst("(Seconds|Percent)$", "");
        if (name.endsWith("Seconds") && data.contains(base + "Ticks")) return number(data.getDouble(base + "Ticks") / 20);
        if (name.endsWith("Percent") && data.contains(base + "Share")) return number(Math.round(data.getDouble(base + "Share") * 100));
        if (name.equals("refundPercent") && data.contains("focusRefundPercentage")) return number(Math.round(data.getDouble("focusRefundPercentage") * 100));
        return "?";
    }

    private static String number(Object value) {
        return String.valueOf(value).replaceFirst("\\.0$", "");
    }

    /** Hecate adds the list of placeholders when it loads a skill. They begin with the values of the file. */
    private static @Nullable String placeholder(ConfigurationSection data, int index) {
        return data.getKeys(false).stream().filter(key -> !NO_PLACEHOLDERS.contains(key)).skip(index).findFirst().orElse(null);
    }

    static @NotNull String plain(@NotNull String miniMessage) {
        return TAG.matcher(miniMessage).replaceAll("").strip();
    }

    static @NotNull String plain(@NotNull Component component, @NotNull Locale locale) {
        StringBuilder text = new StringBuilder();
        walk(GlobalTranslator.render(component, locale), Style.empty(), (part, style) -> text.append(part));
        return text.toString().strip();
    }

    /** @return the parts of a line with their colors */
    static @NotNull JsonArray line(@NotNull Component component, @NotNull Locale locale) {
        JsonArray parts = new JsonArray();
        walk(GlobalTranslator.render(component, locale), Style.empty(), (part, style) -> {
            JsonObject json = new JsonObject();
            json.addProperty("text", part);
            TextColor color = style.color();
            if (color != null) json.addProperty("color", color.asHexString());
            if (style.hasDecoration(TextDecoration.BOLD)) json.addProperty("bold", true);
            if (style.hasDecoration(TextDecoration.ITALIC)) json.addProperty("italic", true);
            parts.add(json);
        });
        return parts;
    }

    private interface Sink {
        void accept(String text, Style style);
    }

    private static void walk(Component component, Style inherited, Sink sink) {
        Style style = component.style().merge(inherited, Style.Merge.Strategy.IF_ABSENT_ON_TARGET);
        String text = switch (component) {
            case TextComponent content -> content.content();
            // Only the names of Minecraft itself are left at this point.
            case TranslatableComponent key -> vanilla.apply(key.fallback() == null ? key.key() : key.fallback());
            default -> "";
        };
        if (!text.isEmpty()) sink.accept(text, style);
        component.children().forEach(child -> walk(child, style, sink));
    }

    /** Set apart because the language of Minecraft is not there in tests. */
    private static final UnaryOperator<String> vanilla = key -> net.minecraft.locale.Language.getInstance().getOrDefault(key);
}

package de.erethon.factions.web;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import de.erethon.factions.util.FLogger;
import de.erethon.hephaestus.Hephaestus;
import org.bukkit.Bukkit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * What the website shows about players, factions, alliances and the content of the game:
 * <pre>
 * /v1/players?q=&amp;page=     search by name
 * /v1/players/{uuid|name}  profile
 * /v1/factions[/{id}]
 * /v1/alliances[/{id}]
 * /v1/codex/{wiki|classes|items|jobs|buildings|masteries}
 * /v1/codex/{mobs|dungeons|models/{id}}   only for the team, as they tell what players find out on their own
 * /v1/icons/{namespace}/{item model}   PNG
 * </pre>
 * Whoever has the token gets everything. The website only shows the equipment and job of a character
 * to players of the same faction, so the port must not be reachable for others.
 */
final class WebApi {

    static final Gson GSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();

    private static final Pattern PLAYER = Pattern.compile("[A-Za-z0-9_.*-]{1,36}");
    private static final Pattern MODEL = Pattern.compile("[a-z0-9_.-]+/[a-z0-9_./-]+");
    private static final String MODELS = "models/";
    private static final int MAX_QUERY = 32;
    private static final int MAX_PAGE = 1000;

    private final RegionHttpServer server;
    private final WebIcons icons = WebIcons.ofHecate();

    WebApi(@NotNull RegionHttpServer server) {
        this.server = server;
    }

    private interface Endpoint {
        /** @return null if there is no such thing */
        @Nullable JsonElement answer(@NotNull String path, @NotNull Map<String, String> query, @NotNull Locale locale) throws Exception;
    }

    void register(@NotNull HttpServer http) {
        http.createContext("/v1/players", exchange -> handle(exchange, this::players));
        http.createContext("/v1/factions", exchange -> handle(exchange, this::factions));
        http.createContext("/v1/alliances", exchange -> handle(exchange, this::alliances));
        http.createContext("/v1/codex", exchange -> handle(exchange, this::codex));
        http.createContext("/v1/icons", this::icon);
    }

    private JsonElement players(String path, Map<String, String> query, Locale locale) throws Exception {
        WebProfiles profiles = new WebProfiles(locale, icons);
        if (!path.isEmpty()) {
            return PLAYER.matcher(path).matches() ? profiles.profile(path) : null;
        }
        String text = query.getOrDefault("q", "").replace("\0", "").strip();
        return profiles.search(text.substring(0, Math.min(MAX_QUERY, text.length())), Math.clamp(number(query.get("page")), 0, MAX_PAGE));
    }

    private JsonElement factions(String path, Map<String, String> query, Locale locale) throws Exception {
        int id = number(path);
        WebFactions factions = new WebFactions(locale);
        JsonElement answer = WebProfiles.sync(() -> path.isEmpty() ? factions.factions() : id < 0 ? null : factions.faction(id));
        factions.addNames();
        return answer;
    }

    private JsonElement alliances(String path, Map<String, String> query, Locale locale) throws Exception {
        int id = number(path);
        WebFactions factions = new WebFactions(locale);
        JsonElement answer = WebProfiles.sync(() -> path.isEmpty() ? factions.alliances() : id < 0 ? null : factions.alliance(id));
        factions.addNames();
        return answer;
    }

    private JsonElement codex(String path, Map<String, String> query, Locale locale) throws Exception {
        WebCodex codex = new WebCodex(locale, icons);
        return switch (path) {
            case "wiki" -> codex.wiki();
            case "classes" -> WebProfiles.sync(codex::classes);
            case "items" -> codex.items(WebProfiles.sync(() -> Hephaestus.INSTANCE.getLibrary().getItems()));
            case "jobs" -> WebProfiles.sync(codex::jobs);
            case "buildings" -> WebProfiles.sync(codex::buildings);
            case "masteries" -> WebProfiles.sync(codex::masteries);
            case "mobs" -> bestiary("Aether", locale, WebBestiary::mobs);
            case "dungeons" -> bestiary("Ariadne", locale, WebBestiary::dungeons);
            default -> path.startsWith(MODELS) && Bukkit.getPluginManager().isPluginEnabled("Daedalus") ? WebBestiary.model(path.substring(MODELS.length())) : null;
        };
    }

    /** The server also runs without these plugins, which need Factions themselves. */
    private @Nullable JsonElement bestiary(String plugin, Locale locale, Function<WebBestiary, JsonElement> answer) throws Exception {
        return Bukkit.getPluginManager().isPluginEnabled(plugin) ? WebProfiles.sync(() -> answer.apply(new WebBestiary(locale, icons))) : null;
    }

    private static int number(@Nullable String text) {
        return text != null && text.matches("\\d{1,8}") ? Integer.parseInt(text) : -1;
    }

    private void handle(HttpExchange exchange, Endpoint endpoint) throws IOException {
        try (exchange) {
            Map<String, String> query = server.decodeQueryParams(exchange);
            if (!allowed(exchange, query)) {
                return;
            }
            if (!Bukkit.getPluginManager().isPluginEnabled("Hecate") || !Bukkit.getPluginManager().isPluginEnabled("Hephaestus")) {
                error(exchange, 503, "unavailable");
                return;
            }
            Locale locale = "en".equals(query.get("lang")) ? Locale.US : Locale.GERMANY;
            JsonElement answer;
            try {
                answer = endpoint.answer(rest(exchange), query, locale);
            } catch (Exception | LinkageError exception) {
                if (exception instanceof InterruptedException) Thread.currentThread().interrupt();
                FLogger.ERROR.log("Web request " + exchange.getRequestURI().getPath() + " failed: " + exception);
                for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
                    if (cause.getStackTrace().length > 0) FLogger.WEB.log(cause + " at " + cause.getStackTrace()[0]);
                }
                error(exchange, 500, "failed");
                return;
            }
            if (answer == null) {
                error(exchange, 404, "not_found");
                return;
            }
            send(exchange, 200, "application/json; charset=utf-8", GSON.toJson(answer).getBytes(StandardCharsets.UTF_8));
        }
    }

    private void icon(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!allowed(exchange, server.decodeQueryParams(exchange))) {
                return;
            }
            String path = rest(exchange);
            byte[] picture = MODEL.matcher(path).matches() ? icons.read(path.replaceFirst("/", ":")) : null;
            if (picture == null) {
                error(exchange, 404, "not_found");
                return;
            }
            send(exchange, 200, "image/png", picture);
        }
    }

    private boolean allowed(HttpExchange exchange, Map<String, String> query) throws IOException {
        if (!exchange.getRequestMethod().equals("GET")) {
            error(exchange, 405, "method");
            return false;
        }
        if (!server.authenticateRequest(exchange, query)) {
            error(exchange, 401, "token");
            return false;
        }
        return true;
    }

    /** What follows the name of the endpoint, without slashes around it. */
    private static String rest(HttpExchange exchange) {
        return exchange.getRequestURI().getPath().substring(exchange.getHttpContext().getPath().length()).replaceAll("^/|/$", "");
    }

    private static void error(HttpExchange exchange, int status, String reason) throws IOException {
        JsonObject json = new JsonObject();
        json.addProperty("error", reason);
        send(exchange, status, "application/json; charset=utf-8", GSON.toJson(json).getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange exchange, int status, String type, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        exchange.getResponseBody().write(body);
    }
}

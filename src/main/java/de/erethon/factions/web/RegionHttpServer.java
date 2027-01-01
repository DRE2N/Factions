package de.erethon.factions.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import de.erethon.factions.Factions;
import de.erethon.factions.util.FLogger;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * @author Fyreum
 */
public class RegionHttpServer extends Thread {

    public static final String REGIONS_PATH = "/v1/regions"; // Specific region data
    public static final String MARKERS_PATH = "/v1/markers"; // Get all markers
    public static final String PLAYER_POSITION_PATH = "/v1/player-position"; // Get player position based on IP address
    public static final String MAPDATA_PATH = "/v1/mapdata"; // Combined map data for all claimed or war regions, for easy map rendering

    private final RegionServerCache cache;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private HttpServer server;

    public RegionHttpServer() {
        this.cache = new RegionServerCache();
    }

    @Override
    public void run() {
        try {
            server = HttpServer.create(new InetSocketAddress(Factions.get().getFConfig().getWebPort()), 0);
            server.createContext(REGIONS_PATH, this::handleRegions);
            server.createContext(MARKERS_PATH, this::handleMarkers);
            server.createContext(PLAYER_POSITION_PATH, this::handlePlayerPosition);
            server.createContext(MAPDATA_PATH, this::handleMapData);
            new WebApi(this).register(server);
            // Profiles wait for the database, which must not hold up the map.
            server.setExecutor(executor);
            server.start();
        } catch (Exception e) {
            FLogger.ERROR.log("Failed to create HttpServer: " + e.getMessage());
        }
    }

    public void stopServer() {
        if (server != null) {
            server.stop(0);
        }
        executor.shutdownNow();
    }

    public void handleRegions(HttpExchange exchange) throws IOException {
        if (exchange == null) {
            throw new NullPointerException("HttpExchange is null");
        }
        FLogger.WEB.detail("Handling web request from: " + exchange.getRemoteAddress() + " for: " + exchange.getRequestURI().getPath());

        Map<String, String> queryParams = decodeQueryParams(exchange);

        if (!authenticateRequest(exchange, queryParams)) {
            respondNotAuthenticated(exchange);
            return;
        }

        String path = exchange.getRequestURI().getPath();
        String cleanPath = path.replaceFirst("/v1/regions/?", "");

        if (cleanPath.isEmpty()) {
            respondRegions(exchange);
            return;
        }
        int slash = cleanPath.indexOf('/'); // None in "/v1/regions/5", which is answered as not found below
        String regionId = slash < 0 ? cleanPath : cleanPath.substring(0, slash);

        if (cache.containsRegion(regionId)) {
            handleRegionRequest(exchange, regionId, cleanPath.substring(Math.min(cleanPath.length() - 1, regionId.length() + 1)));
            return;
        }
        respondNotFound(exchange);
    }

    void handleRegionRequest(HttpExchange exchange, String regionId, String subPath) throws IOException {
        if (subPath.isEmpty()) {
            respondNotFound(exchange);
            return;
        }
        // Switch, because we might want to add more subPaths in the future
        switch (subPath) {
            case "chunks", "chunks/" -> respondRegionChunks(exchange, regionId);
            case "border", "border/" -> respondRegionBorder(exchange, regionId);
            default -> respondNotFound(exchange);
        }
    }

    void respondRegions(HttpExchange exchange) throws IOException {
        String response = cache.getJsonString();
        exchange.sendResponseHeaders(200, response.getBytes().length);
        OutputStream os = exchange.getResponseBody();
        os.write(response.getBytes());
        os.close();
    }

    void respondRegionChunks(HttpExchange exchange, String regionId) throws IOException {
        String response = cache.getRegionChunkString(regionId);
        exchange.sendResponseHeaders(200, response.getBytes().length);
        OutputStream os = exchange.getResponseBody();
        os.write(response.getBytes());
        os.close();
    }

    void respondRegionBorder(HttpExchange exchange, String regionId) throws IOException {
        String response = cache.getRegionBorderString(regionId);
        if (response == null) {
            respondNotFound(exchange);
            return;
        }
        exchange.sendResponseHeaders(200, response.getBytes().length);
        OutputStream os = exchange.getResponseBody();
        os.write(response.getBytes());
        os.close();
    }

    void respondStatusCode(HttpExchange exchange, int status) throws IOException {
        exchange.sendResponseHeaders(status, 0);
        exchange.getResponseBody().close();
    }

    void respondNotFound(HttpExchange exchange) throws IOException {
        respondStatusCode(exchange, 404);
    }

    void respondNotAuthenticated(HttpExchange exchange) throws IOException {
        FLogger.WEB.log("Refusing web request from " + exchange.getRemoteAddress() + ": Unauthenticated access");
        exchange.sendResponseHeaders(401, 0);
        exchange.getResponseBody().close();
    }

    void handleMarkers(HttpExchange exchange) throws IOException {
        FLogger.WEB.detail("Handling markers request from: " + exchange.getRemoteAddress());

        Map<String, String> queryParams = decodeQueryParams(exchange);

        if (!authenticateRequest(exchange, queryParams)) {
            respondNotAuthenticated(exchange);
            return;
        }

        String response = cache.getMarkerJsonString();
        exchange.sendResponseHeaders(200, response.getBytes().length);
        OutputStream os = exchange.getResponseBody();
        os.write(response.getBytes());
        os.close();
    }

    void handlePlayerPosition(HttpExchange exchange) throws IOException {
        FLogger.WEB.detail("Handling player position request from: " + exchange.getRemoteAddress());

        Map<String, String> queryParams = decodeQueryParams(exchange);

        if (!authenticateRequest(exchange, queryParams)) {
            respondNotAuthenticated(exchange);
            return;
        }

        String ipAddress = queryParams.get("ip");

        if (ipAddress == null || ipAddress.isEmpty()) {
            respondStatusCode(exchange, 400);
            return;
        }

        Player foundPlayer = null;
        for (Player player : org.bukkit.Bukkit.getOnlinePlayers()) {
            if (player.getAddress() != null && player.getAddress().getAddress().getHostAddress().equals(ipAddress)) {
                foundPlayer = player;
                break;
            }
        }

        if (foundPlayer == null) {
            respondNotFound(exchange);
            return;
        }

        com.google.gson.JsonObject json = new com.google.gson.JsonObject();
        json.addProperty("name", foundPlayer.getName());
        json.addProperty("uuid", foundPlayer.getUniqueId().toString());
        json.addProperty("x", foundPlayer.getLocation().getBlockX());
        json.addProperty("y", foundPlayer.getLocation().getBlockY());
        json.addProperty("z", foundPlayer.getLocation().getBlockZ());
        json.addProperty("world", foundPlayer.getWorld().getName());

        String response = cache.toJsonString(json);
        exchange.sendResponseHeaders(200, response.getBytes().length);
        OutputStream os = exchange.getResponseBody();
        os.write(response.getBytes());
        os.close();
    }

    void handleMapData(HttpExchange exchange) throws IOException {
        FLogger.WEB.detail("Handling mapdata request from: " + exchange.getRemoteAddress());

        Map<String, String> queryParams = decodeQueryParams(exchange);

        if (!authenticateRequest(exchange, queryParams)) {
            respondNotAuthenticated(exchange);
            return;
        }

        String response = cache.getMapDataJsonString();
        exchange.sendResponseHeaders(200, response.getBytes().length);
        OutputStream os = exchange.getResponseBody();
        os.write(response.getBytes());
        os.close();
    }

    @NotNull Map<String, String> decodeQueryParams(@NotNull HttpExchange exchange) {
        return parseQuery(exchange.getRequestURI().getRawQuery());
    }

    static @NotNull Map<String, String> parseQuery(@Nullable String query) {
        Map<String, String> queryParams = new HashMap<>();
        if (query == null) {
            return queryParams;
        }
        for (String pair : query.split("&")) {
            int idx = pair.indexOf("=");
            if (idx < 1) {
                continue;
            }
            queryParams.put(
                    URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8),
                    URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8)
            );
        }
        return queryParams;
    }

    /** The token comes as "Authorization: Bearer" or, as before, as a parameter. */
    boolean authenticateRequest(@NotNull HttpExchange exchange, @NotNull Map<String, String> queryParams) {
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        String authToken = header != null && header.startsWith("Bearer ") ? header.substring(7) : queryParams.get("auth_token");
        return authToken != null && MessageDigest.isEqual(authToken.getBytes(StandardCharsets.UTF_8),
                Factions.get().getFConfig().getWebAuthToken().getBytes(StandardCharsets.UTF_8));
    }

    /* Getters */

    public @NotNull RegionServerCache getCache() {
        return cache;
    }

    public @NotNull HttpServer getServer() {
        return server;
    }
}

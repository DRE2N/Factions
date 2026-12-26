package de.erethon.factions.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The flat pictures of items in the resource pack that Hecate hands out. Items with a 3D model have none,
 * and pictures of Minecraft itself are not part of the pack.
 */
final class WebIcons {

    private static final int MAX_PARENTS = 8;

    private final Path cache;
    private volatile Index index = new Index("", Map.of());

    /** @param textures path of the picture in the pack for every item model that has one */
    private record Index(@NotNull String hash, @NotNull Map<String, String> textures) {
    }

    WebIcons(@NotNull Path cache) {
        this.cache = cache;
    }

    static @NotNull WebIcons ofHecate() {
        return new WebIcons(Bukkit.getPluginsFolder().toPath().resolve("Hecate").resolve("resource-pack-cache"));
    }

    /** @param model such as "erethon:steel_ingot" */
    boolean has(@NotNull String model) {
        return index().textures().containsKey(model);
    }

    byte @Nullable [] read(@NotNull String model) throws IOException {
        Index index = index();
        String texture = index.textures().get(model);
        if (texture == null) {
            return null;
        }
        try (ZipFile pack = new ZipFile(pack(index.hash()).toFile())) {
            ZipEntry entry = pack.getEntry(texture);
            if (entry == null) return null;
            try (InputStream input = pack.getInputStream(entry)) {
                return input.readAllBytes();
            }
        }
    }

    private Path pack(String hash) {
        return cache.resolve("merged-" + hash + ".zip");
    }

    /** Reads the pack again only when Hecate has built another one. */
    private Index index() {
        Properties state = new Properties();
        try (Reader reader = Files.newBufferedReader(cache.resolve("state.properties"))) {
            state.load(reader);
        } catch (IOException exception) {
            return index;
        }
        String hash = state.getProperty("mergedHash", "");
        if (hash.equals(index.hash()) || !hash.matches("[0-9a-f]+")) {
            return index;
        }
        synchronized (this) {
            if (!hash.equals(index.hash()) && Files.isRegularFile(pack(hash))) {
                try (ZipFile pack = new ZipFile(pack(hash).toFile())) {
                    index = new Index(hash, textures(pack));
                } catch (IOException exception) {
                    return index;
                }
            }
            return index;
        }
    }

    private static Map<String, String> textures(ZipFile pack) {
        Map<String, String> textures = new HashMap<>();
        for (ZipEntry entry : (Iterable<ZipEntry>) pack.stream().map(ZipEntry.class::cast)::iterator) {
            String[] path = entry.getName().split("/", 4);
            if (path.length < 4 || !path[0].equals("assets") || !path[2].equals("items") || !path[3].endsWith(".json")) {
                continue;
            }
            String model = model(json(pack, entry.getName()));
            String texture = model == null ? null : texture(pack, model);
            if (texture != null) {
                textures.put(path[1] + ":" + path[3].substring(0, path[3].length() - 5), texture);
            }
        }
        return Map.copyOf(textures);
    }

    /** The model an item has when nothing special is going on. */
    private static @Nullable String model(@Nullable JsonElement element) {
        if (element == null || !element.isJsonObject()) {
            return null;
        }
        JsonObject json = element.getAsJsonObject();
        if (json.get("model") instanceof JsonElement model) {
            return model.isJsonPrimitive() ? model.getAsString() : model(model);
        }
        for (String key : List.of("fallback", "on_false", "models", "cases", "entries")) {
            JsonElement next = json.get(key);
            String found = next instanceof JsonArray list ? list.isEmpty() ? null : model(list.get(0)) : model(next);
            if (found != null) return found;
        }
        return null;
    }

    private static @Nullable String texture(ZipFile pack, String model) {
        for (int i = 0; i < MAX_PARENTS && model != null; i++) {
            if (!(json(pack, path(model, "models", ".json")) instanceof JsonObject json) || json.has("elements")) {
                return null;
            }
            if (json.get("textures") instanceof JsonObject textures && textures.has("layer0")) {
                JsonElement layer = textures.get("layer0");
                if (layer.isJsonObject()) layer = layer.getAsJsonObject().get("sprite");
                String texture = layer == null ? null : path(layer.getAsString(), "textures", ".png");
                return texture != null && pack.getEntry(texture) != null ? texture : null;
            }
            model = json.has("parent") ? json.get("parent").getAsString() : null;
        }
        return null;
    }

    private static String path(String key, String folder, String ending) {
        int split = key.indexOf(':');
        String namespace = split < 0 ? "minecraft" : key.substring(0, split);
        return "assets/" + namespace + "/" + folder + "/" + key.substring(split + 1) + ending;
    }

    private static @Nullable JsonElement json(ZipFile pack, String path) {
        ZipEntry entry = pack.getEntry(path);
        if (entry == null) {
            return null;
        }
        try (Reader reader = new InputStreamReader(pack.getInputStream(entry), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader);
        } catch (IOException | JsonParseException exception) {
            return null;
        }
    }
}

package dev.cloudfl4re.monokit.console;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;

final class ConsoleJson {
    private static final Gson GSON = new Gson();

    private ConsoleJson() {}

    static JsonObject object(Object... fields) {
        var result = new JsonObject();
        for (int i = 0; i < fields.length; i += 2) {
            Object value = fields[i + 1];
            result.add((String) fields[i], value instanceof JsonElement element ? element : GSON.toJsonTree(value));
        }
        return result;
    }

    static JsonObject parse(String raw) {
        return raw == null || raw.isEmpty() ? new JsonObject() : objectValue(JsonParser.parseString(raw));
    }

    static JsonObject objectValue(JsonElement value) {
        return value instanceof JsonObject object ? object : new JsonObject();
    }

    static JsonObject child(JsonObject object, String key) {
        return objectValue(object.get(key));
    }

    static List<JsonObject> objects(JsonElement value) {
        if (value == null || !value.isJsonArray()) return List.of();
        var results = new ArrayList<JsonObject>(value.getAsJsonArray().size());
        for (var item : value.getAsJsonArray()) if (item instanceof JsonObject object) results.add(object);
        return List.copyOf(results);
    }

    static List<String> strings(JsonElement value) {
        if (value == null || !value.isJsonArray()) return List.of();
        var results = new ArrayList<String>(value.getAsJsonArray().size());
        for (var item : value.getAsJsonArray()) if (item.isJsonPrimitive()) results.add(item.getAsString());
        return results;
    }

    static String str(JsonObject object, String key) { return str(object, key, ""); }

    static String str(JsonObject object, String key, String fallback) {
        var value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : fallback;
    }

    static boolean bool(JsonObject object, String key) { return bool(object, key, false); }

    static boolean bool(JsonObject object, String key, boolean fallback) {
        var value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsBoolean() : fallback;
    }

    static double num(JsonObject object, String key, double fallback) {
        var value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                && Double.isFinite(value.getAsDouble()) ? value.getAsDouble() : fallback;
    }
}

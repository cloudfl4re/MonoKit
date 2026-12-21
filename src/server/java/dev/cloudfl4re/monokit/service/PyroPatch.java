package dev.cloudfl4re.monokit.service;

import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.Map;

public final class PyroPatch {
    private PyroPatch() {}

    public static void rejectDirections(JsonObject object) {
        if (object != null) object.keySet().forEach(PyroPatch::rejectDirection);
    }

    private static void rejectDirection(String key) {
        String field = key.strip();
        if ("yaw".equalsIgnoreCase(field) || "tilt".equalsIgnoreCase(field)
                || "mount".equalsIgnoreCase(field) || "facing".equalsIgnoreCase(field)) {
            throw new IllegalArgumentException("direction_locked");
        }
    }

    static void validate(Map<String, String> patch) {
        if (patch != null) patch.keySet().forEach(PyroPatch::rejectDirection);
    }

    public static Map<String, String> parse(JsonObject object) {
        if (object == null || object.isEmpty()) return Map.of();
        rejectDirections(object);
        var patch = new HashMap<String, String>();
        for (var entry : object.entrySet()) {
            if (!entry.getValue().isJsonPrimitive()) throw new IllegalArgumentException("parameter");
            patch.put(entry.getKey(), entry.getValue().getAsString());
        }
        return Map.copyOf(patch);
    }
}

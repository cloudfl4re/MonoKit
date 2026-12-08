package dev.cloudfl4re.monokit.console;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class ConsoleLayoutStore {
    private static final Logger LOGGER = LoggerFactory.getLogger("MonoKit-Console");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter DATE_TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    boolean sharedEnabled = true;
    boolean rememberPosition = true;
    String exportDir = "";
    private final Map<String, ServerLayout> servers = new LinkedHashMap<>();
    private boolean loaded;
    private boolean dirty;
    private long dirtySince;

    private static Path filePath() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve("monokit-console-layout.json");
    }

    void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        Path path = filePath();
        if (!Files.exists(path)) return;
        try {
            String raw = Files.readString(path, StandardCharsets.UTF_8);
            if (raw == null || raw.isBlank()) return;
            var parsed = JsonParser.parseString(raw);
            if (!parsed.isJsonObject()) return;
            JsonObject root = parsed.getAsJsonObject();
            if (root.has("sharedEnabled") && root.get("sharedEnabled").isJsonPrimitive()) {
                sharedEnabled = root.get("sharedEnabled").getAsBoolean();
            }
            if (root.has("rememberPosition") && root.get("rememberPosition").isJsonPrimitive()) {
                rememberPosition = root.get("rememberPosition").getAsBoolean();
            }
            if (root.has("exportDir") && root.get("exportDir").isJsonPrimitive()) {
                exportDir = root.get("exportDir").getAsString().trim();
            }
            if (root.has("servers") && root.get("servers").isJsonObject()) {
                JsonObject map = root.getAsJsonObject("servers");
                for (var entry : map.entrySet()) {
                    if (!entry.getValue().isJsonObject()) continue;
                    servers.put(entry.getKey(), ServerLayout.fromJson(entry.getValue().getAsJsonObject()));
                }
            }
        } catch (Exception exception) {
            LOGGER.warn("Failed to load monokit-console-layout.json", exception);
        }
    }

    ServerLayout server(String endpoint) {
        ensureLoaded();
        String key = (endpoint == null || endpoint.isBlank()) ? "default" : endpoint.trim();
        return servers.computeIfAbsent(key, ignored -> new ServerLayout());
    }

    void markDirty() {
        if (!dirty) {
            dirty = true;
            dirtySince = System.currentTimeMillis();
        }
    }

    void flushIfDue() {
        if (!dirty) return;
        if (System.currentTimeMillis() - dirtySince >= 500L) {
            saveNow();
        }
    }

    void saveNow() {
        if (!loaded) return;
        dirty = false;
        Path path = filePath();
        try {
            Files.createDirectories(path.getParent());
            var root = new JsonObject();
            root.addProperty("version", 1);
            root.addProperty("sharedEnabled", sharedEnabled);
            root.addProperty("rememberPosition", rememberPosition);
            if (exportDir != null && !exportDir.isBlank()) {
                root.addProperty("exportDir", exportDir.trim());
            }
            var map = new JsonObject();
            for (var entry : servers.entrySet()) {
                map.add(entry.getKey(), entry.getValue().toJson());
            }
            root.add("servers", map);
            Path pending = path.resolveSibling("monokit-console-layout.json.pending");
            Files.writeString(pending, GSON.toJson(root), StandardCharsets.UTF_8);
            try {
                Files.move(pending, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(pending, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            LOGGER.warn("Failed to save monokit-console-layout.json", exception);
        }
    }

    static String formatTimestamp(long epochMs) {
        if (epochMs <= 0L) return "";
        var zone = ZoneId.systemDefault();
        var zdt = Instant.ofEpochMilli(epochMs).atZone(zone);
        if (zdt.toLocalDate().equals(LocalDate.now(zone))) {
            return TIME_FMT.format(zdt);
        }
        return DATE_TIME_FMT.format(zdt);
    }

    static final class ServerLayout {
        long savedAt;
        String savedBy = "";
        String authKey = "";
        final Map<Integer, SlotPose> slots = new LinkedHashMap<>();
        final Map<Integer, String> slotStages = new LinkedHashMap<>();

        JsonObject toJson() {
            var obj = new JsonObject();
            obj.addProperty("savedAt", savedAt);
            obj.addProperty("savedBy", savedBy);
            if (authKey != null && !authKey.isBlank()) {
                obj.addProperty("authKey", authKey.trim());
            }
            var arr = new JsonArray();
            for (var pose : slots.values()) {
                arr.add(pose.toJson());
            }
            obj.add("consoles", arr);
            if (!slotStages.isEmpty()) {
                var stageObj = new JsonObject();
                for (var entry : slotStages.entrySet()) {
                    if (entry.getValue() != null && !entry.getValue().isBlank()) {
                        stageObj.addProperty(String.valueOf(entry.getKey()), entry.getValue());
                    }
                }
                obj.add("slotStages", stageObj);
            }
            return obj;
        }

        static ServerLayout fromJson(JsonObject obj) {
            var layout = new ServerLayout();
            layout.savedAt = getLong(obj, "savedAt", 0L);
            layout.savedBy = getString(obj, "savedBy", "");
            layout.authKey = getString(obj, "authKey", "").trim();
            if (obj.has("slotStages") && obj.get("slotStages").isJsonObject()) {
                for (var entry : obj.getAsJsonObject("slotStages").entrySet()) {
                    try {
                        int slot = Integer.parseInt(entry.getKey());
                        if (slot >= 1 && slot <= ConsoleHost.MAX_INSTANCES && entry.getValue().isJsonPrimitive()) {
                            String sid = entry.getValue().getAsString().trim();
                            if (!sid.isEmpty()) layout.slotStages.put(slot, sid);
                        }
                    } catch (RuntimeException ignored) {}
                }
            }
            if (obj.has("consoles") && obj.get("consoles").isJsonArray()) {
                for (JsonElement element : obj.getAsJsonArray("consoles")) {
                    if (!element.isJsonObject()) continue;
                    SlotPose pose = SlotPose.fromJson(element.getAsJsonObject());
                    if (pose != null) {
                        layout.slots.put(pose.slot, pose);
                        if (!pose.stageId.isEmpty()) {
                            layout.slotStages.put(pose.slot, pose.stageId);
                        } else if (layout.slotStages.containsKey(pose.slot)) {
                            pose.stageId = layout.slotStages.get(pose.slot);
                        }
                        if (pose.savedAt > layout.savedAt) {
                            layout.savedAt = pose.savedAt;
                            if (!pose.updatedByName.isEmpty()) layout.savedBy = pose.updatedByName;
                        }
                    }
                }
            }
            return layout;
        }
    }

    static final class SlotPose {
        int slot;
        String dimension = "minecraft:overworld";
        double x, y, z;
        float qx, qy, qz, qw = 1f;
        float width = 3.4f, height = 2.1636f;
        boolean locked;
        String kind = "profile";
        String stageId = "";
        long adjustedAt;
        long savedAt;
        String updatedByName = "";

        JsonObject toJson() {
            var obj = new JsonObject();
            obj.addProperty("id", "slot:" + slot);
            obj.addProperty("slot", slot);
            obj.addProperty("remembered", true);
            obj.addProperty("dimension", dimension);
            obj.addProperty("x", x);
            obj.addProperty("y", y);
            obj.addProperty("z", z);
            obj.addProperty("qx", qx);
            obj.addProperty("qy", qy);
            obj.addProperty("qz", qz);
            obj.addProperty("qw", qw);
            obj.addProperty("width", width);
            obj.addProperty("height", height);
            obj.addProperty("locked", locked);
            obj.addProperty("kind", kind);
            obj.addProperty("stageId", stageId == null ? "" : stageId);
            obj.addProperty("adjustedAt", adjustedAt);
            obj.addProperty("savedAt", savedAt);
            obj.addProperty("ownerName", updatedByName);
            obj.addProperty("updatedByName", updatedByName);
            return obj;
        }

        static SlotPose fromJson(JsonObject obj) {
            int slot = getInt(obj, "slot", -1);
            if (slot < 1 || slot > ConsoleHost.MAX_INSTANCES) return null;
            String dim = getString(obj, "dimension", "");
            if (dim.isEmpty()) return null;
            double x = getDouble(obj, "x", Double.NaN);
            double y = getDouble(obj, "y", Double.NaN);
            double z = getDouble(obj, "z", Double.NaN);
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return null;
            var pose = new SlotPose();
            pose.slot = slot;
            pose.dimension = dim;
            pose.x = x;
            pose.y = y;
            pose.z = z;
            pose.qx = getFloat(obj, "qx", 0f);
            pose.qy = getFloat(obj, "qy", 0f);
            pose.qz = getFloat(obj, "qz", 0f);
            pose.qw = getFloat(obj, "qw", 1f);
            float qLen = (float) Math.sqrt(pose.qx * pose.qx + pose.qy * pose.qy + pose.qz * pose.qz + pose.qw * pose.qw);
            if (qLen < 1e-4f) { pose.qx = 0f; pose.qy = 0f; pose.qz = 0f; pose.qw = 1f; }
            else { pose.qx /= qLen; pose.qy /= qLen; pose.qz /= qLen; pose.qw /= qLen; }
            pose.width = Math.clamp(getFloat(obj, "width", 3.4f), 0.5f, 16f);
            pose.height = Math.clamp(getFloat(obj, "height", 2.1636f), 0.5f, 16f);
            pose.locked = obj.has("locked") && obj.get("locked").isJsonPrimitive() && obj.get("locked").getAsBoolean();
            pose.kind = getString(obj, "kind", "profile");
            pose.stageId = getString(obj, "stageId", "").trim();
            pose.adjustedAt = getLong(obj, "adjustedAt", 0L);
            pose.savedAt = getLong(obj, "savedAt", pose.adjustedAt);
            pose.updatedByName = getString(obj, "updatedByName", getString(obj, "ownerName", ""));
            return pose;
        }
    }

    private static String getString(JsonObject obj, String key, String fallback) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) return fallback;
        String value = obj.get(key).getAsString();
        return value == null ? fallback : value;
    }

    private static int getInt(JsonObject obj, String key, int fallback) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) return fallback;
        try { return obj.get(key).getAsInt(); } catch (RuntimeException ignored) { return fallback; }
    }

    private static long getLong(JsonObject obj, String key, long fallback) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) return fallback;
        try { return obj.get(key).getAsLong(); } catch (RuntimeException ignored) { return fallback; }
    }

    private static double getDouble(JsonObject obj, String key, double fallback) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) return fallback;
        try { return obj.get(key).getAsDouble(); } catch (RuntimeException ignored) { return fallback; }
    }

    private static float getFloat(JsonObject obj, String key, float fallback) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) return fallback;
        try { return obj.get(key).getAsFloat(); } catch (RuntimeException ignored) { return fallback; }
    }
}

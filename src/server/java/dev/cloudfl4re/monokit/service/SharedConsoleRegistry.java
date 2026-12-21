package dev.cloudfl4re.monokit.service;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class SharedConsoleRegistry {
    public static final int MAX_TOTAL = 64;
    public static final int MAX_SLOTS = 8;
    private static final long MAX_CLOCK_SKEW_MS = 60_000L;

    private final Map<String, SharedConsole> consoles = new LinkedHashMap<>();
    private final LinkedHashSet<String> activeSessions = new LinkedHashSet<>();
    private long version = 1;
    private long layoutSavedAt = 0;
    private String layoutSavedBy = "";
    private boolean persistedDirty;

    public synchronized long version() { return version; }
    public synchronized long layoutSavedAt() { return layoutSavedAt; }
    public synchronized String layoutSavedBy() { return layoutSavedBy; }
    public synchronized String leaderSession() { return activeSessions.isEmpty() ? "" : activeSessions.iterator().next(); }
    public synchronized int activeSessionCount() { return activeSessions.size(); }

    public synchronized boolean registerSession(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) return false;
        if (!activeSessions.add(sessionId)) return false;
        version++;
        return true;
    }

    public synchronized boolean unregisterSession(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) return false;
        if (!activeSessions.remove(sessionId)) return false;
        version++;
        return true;
    }

    public synchronized boolean hasEarlierSession(String sessionId) {
        if (activeSessions.isEmpty()) return false;
        return !activeSessions.iterator().next().equals(sessionId);
    }

    public synchronized boolean consumePersistedDirty() {
        if (!persistedDirty) return false;
        persistedDirty = false;
        return true;
    }

    public synchronized List<SharedConsole> all() {
        return new ArrayList<>(consoles.values());
    }

    public synchronized void loadPersisted(JsonObject root) {
        if (root == null) return;
        consoles.clear();
        layoutSavedAt = getLong(root, "savedAt", 0L);
        layoutSavedBy = sanitizeOwnerName(getString(root, "savedBy", ""));
        if (root.has("consoles") && root.get("consoles").isJsonArray()) {
            for (JsonElement element : root.getAsJsonArray("consoles")) {
                if (!element.isJsonObject() || consoles.size() >= MAX_TOTAL) continue;
                try {
                    SharedConsole parsed = parseEntry(element.getAsJsonObject(), "", true);
                    consoles.put(parsed.id, parsed);
                    if (parsed.savedAt > layoutSavedAt) {
                        layoutSavedAt = parsed.savedAt;
                        if (!parsed.updatedByName.isEmpty()) layoutSavedBy = parsed.updatedByName;
                    }
                } catch (RuntimeException ignored) {}
            }
        }
        version++;
        persistedDirty = false;
    }

    public synchronized JsonObject encodePersisted() {
        var root = new JsonObject();
        root.addProperty("version", 1);
        root.addProperty("savedAt", layoutSavedAt);
        root.addProperty("savedBy", layoutSavedBy);
        var arr = new JsonArray();
        for (var c : consoles.values()) {
            if (!c.remembered) continue;
            arr.add(toJson(c));
        }
        root.add("consoles", arr);
        return root;
    }

    public synchronized boolean upsert(String callerSession, JsonObject data) {
        if (callerSession == null || callerSession.isBlank()) throw new IllegalArgumentException("invalid");
        activeSessions.add(callerSession);
        boolean live = !data.has("live")
                || (data.get("live").isJsonPrimitive() && data.get("live").getAsBoolean());
        if (!live && hasEarlierSession(callerSession)) {
            return false;
        }
        SharedConsole incoming = parseEntry(data, callerSession, false);
        long serverNow = System.currentTimeMillis();
        if (live) {
            long ts = saturatingNext(layoutSavedAt, serverNow);
            incoming.adjustedAt = ts;
            incoming.savedAt = ts;
        } else {
            incoming.adjustedAt = clampClientTimestamp(incoming.adjustedAt, serverNow);
            if (incoming.adjustedAt <= 0L) incoming.adjustedAt = serverNow;
            incoming.savedAt = clampClientTimestamp(incoming.savedAt, serverNow);
            if (incoming.savedAt <= 0L) incoming.savedAt = incoming.adjustedAt;
        }
        SharedConsole existing = consoles.get(incoming.id);
        boolean wasRemembered = existing != null && existing.remembered;
        boolean hadRemembered = hasRememberedConsoles();
        if (existing != null) {
            if (!live && (incoming.savedAt < existing.savedAt
                    || (incoming.savedAt == existing.savedAt && incoming.adjustedAt < existing.adjustedAt))) {
                return false;
            }
            existing.slot = incoming.slot;
            existing.dimension = incoming.dimension;
            existing.x = incoming.x;
            existing.y = incoming.y;
            existing.z = incoming.z;
            existing.qx = incoming.qx;
            existing.qy = incoming.qy;
            existing.qz = incoming.qz;
            existing.qw = incoming.qw;
            existing.width = incoming.width;
            existing.height = incoming.height;
            existing.locked = incoming.locked;
            existing.remembered = incoming.remembered;
            existing.kind = incoming.kind;
            existing.stageId = incoming.stageId;
            existing.showConnection = incoming.showConnection;
            existing.scenePage = incoming.scenePage;
            existing.focusedId = incoming.focusedId;
            existing.selected.clear();
            existing.selected.addAll(incoming.selected);
            existing.collapsed.clear();
            existing.collapsed.addAll(incoming.collapsed);
            existing.adjustedAt = incoming.adjustedAt;
            existing.savedAt = incoming.savedAt;
            existing.updatedBy = callerSession;
            existing.updatedByName = incoming.updatedByName;
            if (existing.ownerSession.isEmpty() || existing.ownerSession.equals(callerSession)) {
                existing.ownerSession = callerSession;
                existing.ownerName = incoming.ownerName;
            }
            existing.revision = ++version;
        } else {
            if (consoles.size() >= MAX_TOTAL) throw new IllegalArgumentException("invalid");
            if (!live && incoming.remembered && (hadRemembered || layoutSavedAt > 0L) && incoming.savedAt < layoutSavedAt) {
                return false;
            }
            if (incoming.remembered && !hadRemembered && incoming.savedAt <= layoutSavedAt) {
                incoming.savedAt = saturatingNext(layoutSavedAt, serverNow);
            }
            incoming.revision = ++version;
            consoles.put(incoming.id, incoming);
        }
        if (incoming.remembered) {
            if (incoming.savedAt >= layoutSavedAt) {
                layoutSavedAt = incoming.savedAt;
                layoutSavedBy = incoming.updatedByName;
            }
            persistedDirty = true;
        } else if (wasRemembered) {
            layoutSavedAt = saturatingNext(layoutSavedAt, serverNow);
            if (!incoming.updatedByName.isEmpty()) layoutSavedBy = incoming.updatedByName;
            persistedDirty = true;
        }
        return true;
    }

    public synchronized boolean updateView(String callerSession, JsonObject data) {
        if (callerSession == null || callerSession.isBlank()) throw new IllegalArgumentException("invalid");
        String id = validateId(requireString(data, "id"));
        SharedConsole existing = consoles.get(id);
        if (existing == null) return false;
        String prevKind = existing.kind;
        String prevStage = existing.stageId;
        boolean changed = applyViewFields(existing, data);
        if (!changed) return false;
        existing.updatedBy = callerSession;
        String byName = sanitizeOwnerName(getString(data, "updatedByName", existing.updatedByName));
        if (!byName.isEmpty()) existing.updatedByName = byName;
        existing.revision = ++version;
        if (existing.remembered && (!prevKind.equals(existing.kind) || !prevStage.equals(existing.stageId))) {
            persistedDirty = true;
        }
        return true;
    }

    public synchronized boolean remove(String callerSession, String id, long savedAt, String byName) {
        if (callerSession == null || callerSession.isBlank() || id == null || id.isBlank()) return false;
        SharedConsole existing = consoles.get(id);
        if (existing == null) return false;
        if (!existing.remembered && !existing.ownerSession.equals(callerSession)) return false;
        long serverNow = System.currentTimeMillis();
        long ts = saturatingNext(layoutSavedAt, serverNow);
        long clientSavedAt = clampClientTimestamp(savedAt, serverNow);
        if (clientSavedAt > ts) ts = clientSavedAt;
        consoles.remove(id);
        if (existing.remembered) {
            layoutSavedAt = ts;
            String who = sanitizeOwnerName(byName);
            if (!who.isEmpty()) layoutSavedBy = who;
            persistedDirty = true;
        }
        version++;
        return true;
    }

    public synchronized boolean syncLayout(String callerSession, JsonObject data) {
        if (callerSession == null || callerSession.isBlank()) throw new IllegalArgumentException("invalid");
        if (hasEarlierSession(callerSession)) {
            return false;
        }
        if (!consoles.isEmpty() || layoutSavedAt > 0L) {
            return false;
        }
        long serverNow = System.currentTimeMillis();
        String savedBy = sanitizeOwnerName(getString(data, "savedBy", "Operator"));
        var parsedList = new ArrayList<SharedConsole>();
        if (data.has("consoles") && data.get("consoles").isJsonArray()) {
            for (JsonElement element : data.getAsJsonArray("consoles")) {
                if (!element.isJsonObject() || parsedList.size() >= MAX_SLOTS) continue;
                SharedConsole entry = parseEntry(element.getAsJsonObject(), callerSession, true);
                parsedList.add(entry);
            }
        }
        if (parsedList.isEmpty()) {
            return false;
        }
        activeSessions.add(callerSession);
        long effectiveSavedAt = saturatingNext(layoutSavedAt, serverNow);
        for (var entry : parsedList) {
            entry.savedAt = effectiveSavedAt;
            entry.adjustedAt = effectiveSavedAt;
            entry.revision = ++version;
            consoles.put(entry.id, entry);
        }
        layoutSavedAt = effectiveSavedAt;
        layoutSavedBy = savedBy;
        persistedDirty = true;
        version++;
        return true;
    }

    private boolean hasRememberedConsoles() {
        for (var c : consoles.values()) {
            if (c.remembered) return true;
        }
        return false;
    }

    public synchronized boolean removeBySession(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) return false;
        boolean removed = consoles.values().removeIf(c -> !c.remembered && c.ownerSession.equals(sessionId));
        if (removed) version++;
        return removed;
    }

    public synchronized boolean clearTemporaryForSession(String sessionId) {
        boolean removed = removeBySession(sessionId);
        boolean unregistered = unregisterSession(sessionId);
        return removed || unregistered;
    }

    public synchronized boolean clearStage(String stageId) {
        if (stageId == null || stageId.isBlank()) return false;
        boolean changed = false;
        for (var c : consoles.values()) {
            if (stageId.equals(c.stageId)) {
                c.stageId = "";
                c.focusedId = "";
                c.selected.clear();
                c.revision = ++version;
                if (c.remembered) persistedDirty = true;
                changed = true;
            }
        }
        return changed;
    }

    public synchronized JsonArray toJsonArray() {
        var array = new JsonArray();
        for (var c : consoles.values()) {
            array.add(toJson(c));
        }
        return array;
    }

    private static JsonObject toJson(SharedConsole c) {
        var obj = new JsonObject();
        obj.addProperty("id", c.id);
        obj.addProperty("slot", c.slot);
        obj.addProperty("ownerSession", c.ownerSession);
        obj.addProperty("ownerName", c.ownerName);
        obj.addProperty("remembered", c.remembered);
        obj.addProperty("dimension", c.dimension);
        obj.addProperty("x", c.x);
        obj.addProperty("y", c.y);
        obj.addProperty("z", c.z);
        obj.addProperty("qx", c.qx);
        obj.addProperty("qy", c.qy);
        obj.addProperty("qz", c.qz);
        obj.addProperty("qw", c.qw);
        obj.addProperty("width", c.width);
        obj.addProperty("height", c.height);
        obj.addProperty("locked", c.locked);
        obj.addProperty("kind", c.kind);
        obj.addProperty("stageId", c.stageId == null ? "" : c.stageId);
        obj.addProperty("showConnection", c.showConnection);
        obj.addProperty("scenePage", c.scenePage);
        obj.addProperty("focusedId", c.focusedId);
        var selArr = new JsonArray();
        for (String s : c.selected) selArr.add(s);
        obj.add("selected", selArr);
        var colArr = new JsonArray();
        for (String s : c.collapsed) colArr.add(s);
        obj.add("collapsed", colArr);
        obj.addProperty("adjustedAt", c.adjustedAt);
        obj.addProperty("savedAt", c.savedAt);
        obj.addProperty("updatedBy", c.updatedBy);
        obj.addProperty("updatedByName", c.updatedByName);
        obj.addProperty("revision", c.revision);
        return obj;
    }

    private static SharedConsole parseEntry(JsonObject data, String callerSession, boolean forceRemembered) {
        int slot = data.has("slot") && data.get("slot").isJsonPrimitive()
                ? Math.clamp(data.get("slot").getAsInt(), 1, MAX_SLOTS)
                : (data.has("instanceNum") && data.get("instanceNum").isJsonPrimitive()
                        ? Math.clamp(data.get("instanceNum").getAsInt(), 1, MAX_SLOTS) : 1);
        String rawId = data.has("id") && data.get("id").isJsonPrimitive() ? data.get("id").getAsString() : ("slot:" + slot);
        String id = validateId(rawId);
        String dimension = validateDimension(requireString(data, "dimension"));
        double x = requireFiniteDouble(data, "x");
        double y = requireFiniteDouble(data, "y");
        double z = requireFiniteDouble(data, "z");
        float qx = requireFiniteFloat(data, "qx");
        float qy = requireFiniteFloat(data, "qy");
        float qz = requireFiniteFloat(data, "qz");
        float qw = requireFiniteFloat(data, "qw");
        float qLen = (float) Math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
        if (qLen < 1e-4f) {
            qx = 0f; qy = 0f; qz = 0f; qw = 1f;
        } else {
            qx /= qLen; qy /= qLen; qz /= qLen; qw /= qLen;
        }
        float width = Math.clamp(requireFiniteFloat(data, "width"), 0.5f, 16.0f);
        float height = Math.clamp(requireFiniteFloat(data, "height"), 0.5f, 16.0f);
        boolean locked = data.has("locked") && data.get("locked").isJsonPrimitive() && data.get("locked").getAsBoolean();
        boolean remembered = forceRemembered || !data.has("remembered")
                || (data.get("remembered").isJsonPrimitive() && data.get("remembered").getAsBoolean());
        String kind = normalizeConsoleKind(data.has("kind") && data.get("kind").isJsonPrimitive()
                ? data.get("kind").getAsString() : "profile");
        String ownerName = sanitizeOwnerName(getString(data, "ownerName", getString(data, "updatedByName", "Operator")));
        String updatedByName = sanitizeOwnerName(getString(data, "updatedByName", ownerName));
        long now = System.currentTimeMillis();
        long adjustedAt = getLong(data, "adjustedAt", now);
        if (adjustedAt <= 0L) adjustedAt = now;
        long savedAt = getLong(data, "savedAt", adjustedAt);
        if (savedAt <= 0L) savedAt = adjustedAt;

        var entry = new SharedConsole(id, slot, callerSession, ownerName);
        entry.remembered = remembered;
        entry.dimension = dimension;
        entry.x = x;
        entry.y = y;
        entry.z = z;
        entry.qx = qx;
        entry.qy = qy;
        entry.qz = qz;
        entry.qw = qw;
        entry.width = width;
        entry.height = height;
        entry.locked = locked;
        entry.kind = kind;
        applyViewFields(entry, data);
        entry.adjustedAt = adjustedAt;
        entry.savedAt = savedAt;
        entry.updatedBy = callerSession;
        entry.updatedByName = updatedByName;
        return entry;
    }

    private static String requireString(JsonObject data, String key) {
        if (!data.has(key) || !data.get(key).isJsonPrimitive()) throw new IllegalArgumentException("invalid");
        return data.get(key).getAsString();
    }

    private static String getString(JsonObject data, String key, String fallback) {
        if (!data.has(key) || !data.get(key).isJsonPrimitive()) return fallback;
        String value = data.get(key).getAsString();
        return value == null ? fallback : value;
    }

    private static long getLong(JsonObject data, String key, long fallback) {
        if (!data.has(key) || !data.get(key).isJsonPrimitive()) return fallback;
        try {
            return data.get(key).getAsLong();
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private static double requireFiniteDouble(JsonObject data, String key) {
        if (!data.has(key) || !data.get(key).isJsonPrimitive()) throw new IllegalArgumentException("invalid");
        double v = data.get(key).getAsDouble();
        if (!Double.isFinite(v) || Math.abs(v) > 3.0e7) throw new IllegalArgumentException("invalid");
        return v;
    }

    private static float requireFiniteFloat(JsonObject data, String key) {
        if (!data.has(key) || !data.get(key).isJsonPrimitive()) throw new IllegalArgumentException("invalid");
        float v = data.get(key).getAsFloat();
        if (!Float.isFinite(v)) throw new IllegalArgumentException("invalid");
        return v;
    }

    private static String validateId(String id) {
        if (id == null || id.isBlank() || id.length() > 80) throw new IllegalArgumentException("invalid");
        for (int i = 0; i < id.length(); i++) {
            char ch = id.charAt(i);
            boolean ok = (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                    || (ch >= '0' && ch <= '9') || ch == ':' || ch == '-' || ch == '_';
            if (!ok) throw new IllegalArgumentException("invalid");
        }
        return id;
    }

    private static String validateDimension(String dim) {
        if (dim == null || dim.isBlank() || dim.length() > 128) throw new IllegalArgumentException("invalid");
        return dim.trim();
    }

    private static boolean applyViewFields(SharedConsole target, JsonObject data) {
        boolean changed = false;
        if (data.has("kind") && data.get("kind").isJsonPrimitive()) {
            String nextKind = normalizeConsoleKind(data.get("kind").getAsString());
            if (!nextKind.equals(target.kind)) {
                target.kind = nextKind;
                changed = true;
            }
        }
        if (data.has("stageId") && data.get("stageId").isJsonPrimitive()) {
            String rawStage = data.get("stageId").getAsString().trim();
            String nextStage = rawStage.length() > 64 ? rawStage.substring(0, 64) : rawStage;
            if (!nextStage.equals(target.stageId)) {
                target.stageId = nextStage;
                changed = true;
            }
        }
        if (data.has("showConnection") && data.get("showConnection").isJsonPrimitive()) {
            boolean nextConn = data.get("showConnection").getAsBoolean();
            if (nextConn != target.showConnection) {
                target.showConnection = nextConn;
                changed = true;
            }
        }
        if (data.has("scenePage") && data.get("scenePage").isJsonPrimitive()) {
            int nextPage = Math.max(0, Math.min(64, (int) getLong(data, "scenePage", target.scenePage)));
            if (nextPage != target.scenePage) {
                target.scenePage = nextPage;
                changed = true;
            }
        }
        if (data.has("focusedId")) {
            String rawFocused = data.get("focusedId").isJsonPrimitive() ? data.get("focusedId").getAsString().trim() : "";
            String nextFocused = rawFocused.length() > 64 ? rawFocused.substring(0, 64) : rawFocused;
            if (!nextFocused.equals(target.focusedId)) {
                target.focusedId = nextFocused;
                changed = true;
            }
        }
        if (data.has("selected") && data.get("selected").isJsonArray()) {
            var nextSel = new ArrayList<String>();
            for (JsonElement el : data.getAsJsonArray("selected")) {
                if (nextSel.size() >= 512) break;
                if (!el.isJsonPrimitive()) continue;
                String s = el.getAsString().trim();
                if (!s.isEmpty() && s.length() <= 64 && !nextSel.contains(s)) nextSel.add(s);
            }
            if (!nextSel.equals(target.selected)) {
                target.selected.clear();
                target.selected.addAll(nextSel);
                changed = true;
            }
        }
        if (data.has("collapsed") && data.get("collapsed").isJsonArray()) {
            var nextCol = new ArrayList<String>();
            for (JsonElement el : data.getAsJsonArray("collapsed")) {
                if (nextCol.size() >= 64) break;
                if (!el.isJsonPrimitive()) continue;
                String s = el.getAsString().trim();
                if (!s.isEmpty() && s.length() <= 64 && !nextCol.contains(s)) nextCol.add(s);
            }
            if (!nextCol.equals(target.collapsed)) {
                target.collapsed.clear();
                target.collapsed.addAll(nextCol);
                changed = true;
            }
        }
        return changed;
    }

    private static String normalizeConsoleKind(String kind) {
        if (kind == null) throw new IllegalArgumentException("invalid");
        String key = kind.trim().toLowerCase(Locale.ROOT);
        if ("speaker".equals(key) || "show".equals(key)) return key;
        return FixtureManager.normalizeKind(key);
    }

    private static long clampClientTimestamp(long raw, long serverNow) {
        if (raw <= 0L) return 0L;
        long maxAllowed = serverNow > Long.MAX_VALUE - MAX_CLOCK_SKEW_MS ? Long.MAX_VALUE : serverNow + MAX_CLOCK_SKEW_MS;
        return Math.min(raw, maxAllowed);
    }

    private static long saturatingNext(long current, long serverNow) {
        long nextCurrent = current == Long.MAX_VALUE ? Long.MAX_VALUE : current + 1L;
        return Math.max(serverNow, nextCurrent);
    }

    private static String sanitizeOwnerName(String raw) {
        String s = raw == null ? "" : raw.trim().replaceAll("[\\r\\n\\t]", "");
        if (s.isEmpty()) return "Operator";
        return s.length() > 32 ? s.substring(0, 32) : s;
    }

    public static final class SharedConsole {
        public final String id;
        public int slot;
        public String ownerSession;
        public String ownerName;
        public boolean remembered = true;
        public String dimension = "minecraft:overworld";
        public double x, y, z;
        public float qx, qy, qz, qw = 1f;
        public float width = 3.4f, height = 2.1636f;
        public boolean locked;
        public String kind = "profile";
        public String stageId = "";
        public boolean showConnection;
        public int scenePage;
        public String focusedId = "";
        public final List<String> selected = new ArrayList<>();
        public final List<String> collapsed = new ArrayList<>();
        public long adjustedAt;
        public long savedAt;
        public String updatedBy = "";
        public String updatedByName = "";
        public long revision;

        SharedConsole(String id, int slot, String ownerSession, String ownerName) {
            this.id = id;
            this.slot = slot;
            this.ownerSession = ownerSession;
            this.ownerName = ownerName;
        }
    }
}

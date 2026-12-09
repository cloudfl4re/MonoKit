package dev.cloudfl4re.monokit.console;

import com.github.squi2rel.arc.backend.minecraft.ArcRuntime;
import com.github.squi2rel.arc.script.ScriptEnvironment;
import com.github.squi2rel.arcworld.WorldPanel;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ConsoleHost {
    public static final int MAX_INSTANCES = 8;
    public static final KeyMapping KEY = new KeyMapping("key.monokit_console.open", InputConstants.KEY_G, "key.categories.monokit");
    private static final Logger LOGGER = LoggerFactory.getLogger("MonoKit-Console");
    private static final ConsoleLayoutStore STORE = new ConsoleLayoutStore();
    private static final List<ConsoleInstance> INSTANCES = new ArrayList<>();
    private static final Map<String, RemoteInstance> REMOTES = new LinkedHashMap<>();
    private static final Set<Integer> HIDDEN_WORLD_BATCH = new HashSet<>();
    private static final AtomicInteger LAYOUT_VERSION = new AtomicInteger(1);

    private static ConsoleConnection connection;
    private static volatile String endpoint = "ws://127.0.0.1:2500/ws";
    private static String scriptCache;
    private static int lastScreenId = -1;
    private static int nextRemoteRoutingId = 1000;
    private static long lastReconciledSharedVer = -1;
    private static String lastDimension = "";
    private static String lastSessionId = "";
    private static boolean initialSyncDone;
    private static boolean initialAdoptPending;
    private static boolean serverLayoutAdopted;
    private static boolean pendingSyncLayout;
    private static long pendingSyncLayoutUntil;
    private static final Set<Integer> SERVER_SLOTS = new HashSet<>();

    private ConsoleHost() {}

    public static void endpoint(String value) {
        if (value == null || value.isBlank()) return;
        endpoint = value.trim();
        var minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            STORE.ensureLoaded();
            String savedKey = STORE.server(endpoint).authKey;
            if (connection == null) {
                if (STORE.sharedEnabled && !savedKey.isBlank()) {
                    ensureConnection();
                }
                return;
            }
            connection.updateServerEndpoint(endpoint, savedKey);
        });
    }

    public static void credentials(String ws, String key) {
        if (ws != null && !ws.isBlank()) endpoint = ws.trim();
        String trimmedKey = key == null ? "" : key.trim();
        var minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            STORE.ensureLoaded();
            String target = (ws == null || ws.isBlank()) ? endpoint : ws.trim();
            if (connection == null) {
                connection = new ConsoleConnection();
                connection.setOnAuthenticated((ep, verified) -> Minecraft.getInstance().execute(() -> rememberAuthKey(ep, verified)));
            }
            if (!trimmedKey.isBlank()) {
                connection.connect(target, trimmedKey);
            } else {
                String savedKey = STORE.server(target).authKey;
                connection.updateServerEndpoint(target, savedKey);
            }
        });
    }

    private static void rememberAuthKey(String ep, String key) {
        if (key == null || key.isBlank()) return;
        STORE.ensureLoaded();
        var layout = STORE.server(ep);
        String next = key.trim();
        if (!next.equals(layout.authKey)) {
            layout.authKey = next;
            STORE.saveNow();
            bumpLayout();
        }
    }

    static boolean hasSavedAuthKey() {
        STORE.ensureLoaded();
        return !STORE.server(activeEndpoint()).authKey.isBlank();
    }

    public static boolean isSharedEnabled() {
        STORE.ensureLoaded();
        return STORE.sharedEnabled;
    }

    public static boolean isRememberPosition() {
        STORE.ensureLoaded();
        return STORE.rememberPosition;
    }

    public static String currentSnapshotJson() {
        return connection != null ? connection.snapshot() : "";
    }

    public static String exportDirOverride() {
        STORE.ensureLoaded();
        return STORE.exportDir == null ? "" : STORE.exportDir;
    }

    public static void setExportDirOverride(String dir) {
        STORE.ensureLoaded();
        STORE.exportDir = dir == null ? "" : dir.trim();
        STORE.saveNow();
    }

    public static void tick() {
        STORE.ensureLoaded();
        STORE.flushIfDue();
        if (connection == null) {
            if (!REMOTES.isEmpty()) clearRemotes();
            return;
        }
        String dim = currentDimension();
        var mc = Minecraft.getInstance();
        if (dim.isEmpty() || mc.player == null) {
            if (dim.isEmpty() && !REMOTES.isEmpty()) clearRemotes();
            if (dim.isEmpty()) lastDimension = "";
            return;
        }
        String sid = connection.sessionId();
        if (!sid.equals(lastSessionId)) {
            lastSessionId = sid;
            initialSyncDone = false;
            initialAdoptPending = false;
            serverLayoutAdopted = false;
            pendingSyncLayout = false;
            pendingSyncLayoutUntil = 0L;
            lastReconciledSharedVer = -1;
            SERVER_SLOTS.clear();
            for (var inst : INSTANCES) {
                inst.lastAppliedRevision = 0L;
            }
            for (var remote : REMOTES.values()) {
                remote.lastAppliedRevision = 0L;
            }
        }
        if (!connection.hasReceivedState()) return;
        if (connection.serverSupportsShared() && sid.isEmpty()) return;
        if (STORE.sharedEnabled && connection.serverSupportsShared()
                && connection.serverSupportsSessionOrder()
                && connection.sharedLeaderSession().isEmpty()) {
            return;
        }

        if (!initialSyncDone) {
            initialSyncDone = true;
            performInitialSync(dim, sid);
        }

        long sv = connection.sharedConsolesVersion();
        boolean shouldReconcile = sv != lastReconciledSharedVer || !dim.equals(lastDimension);
        if (!shouldReconcile && pendingSyncLayout && System.currentTimeMillis() >= pendingSyncLayoutUntil) {
            pendingSyncLayout = false;
            serverLayoutAdopted = true;
            initialAdoptPending = true;
            shouldReconcile = true;
        }
        if (shouldReconcile) {
            lastReconciledSharedVer = sv;
            lastDimension = dim;
            reconcileShared(dim, sid);
        }

        if (STORE.sharedEnabled && "connected".equals(connection.status())
                && connection.serverSupportsShared() && !pendingSyncLayout && serverLayoutAdopted) {
            for (var inst : new ArrayList<>(INSTANCES)) {
                if (inst.needsUpload && inst.visible && "world".equals(inst.host)) {
                    inst.needsUpload = false;
                    inst.eval("if(this.monoConsole)monoConsole.republish()", "MonoKit-retry-upload");
                }
            }
        }
    }

    public static void open() {
        var minecraft = Minecraft.getInstance();
        if (!minecraft.isSameThread()) {
            minecraft.execute(ConsoleHost::open);
            return;
        }
        STORE.ensureLoaded();
        if (INSTANCES.isEmpty()) {
            spawnInternal("screen", -1, null);
            return;
        }
        for (var inst : INSTANCES) {
            if (inst.visible) return;
        }
        ConsoleInstance target = findById(lastScreenId);
        if (target == null) target = INSTANCES.getFirst();
        if ("screen".equals(target.host)) {
            beforeScreenMount(target.id);
        }
        target.eval("if(this.monoConsole)monoConsole.show()", "MonoKit-open");
        bumpLayout();
    }

    public static void toggle() {
        var minecraft = Minecraft.getInstance();
        if (!minecraft.isSameThread()) {
            minecraft.execute(ConsoleHost::toggle);
            return;
        }
        STORE.ensureLoaded();
        if (INSTANCES.isEmpty()) {
            spawnInternal("screen", -1, null);
            return;
        }
        for (var inst : new ArrayList<>(INSTANCES)) {
            if (inst.visible && "screen".equals(inst.host)) {
                lastScreenId = inst.id;
                if (STORE.sharedEnabled && inst.pendingWorldJson != null && !inst.pendingWorldJson.isEmpty()) {
                    inst.pendingStateJson = inst.pendingWorldJson;
                    inst.pendingWorldJson = "";
                    inst.eval("if(this.monoConsole)monoConsole.mountSharedWorld()", "MonoKit-show-pending-world");
                } else {
                    inst.eval("if(this.monoConsole)monoConsole.hide()", "MonoKit-hide");
                }
                bumpLayout();
                return;
            }
        }
        if (!HIDDEN_WORLD_BATCH.isEmpty()) {
            var toShow = new ArrayList<>(HIDDEN_WORLD_BATCH);
            HIDDEN_WORLD_BATCH.clear();
            boolean restored = false;
            for (int id : toShow) {
                var inst = findById(id);
                if (inst != null && !inst.visible) {
                    inst.eval("if(this.monoConsole)monoConsole.show()", "MonoKit-show");
                    restored = true;
                }
            }
            if (restored) {
                bumpLayout();
                return;
            }
        }
        ConsoleInstance hiddenTarget = findById(lastScreenId);
        if (hiddenTarget == null || hiddenTarget.visible) {
            hiddenTarget = null;
            for (var inst : INSTANCES) {
                if (!inst.visible) {
                    hiddenTarget = inst;
                    break;
                }
            }
        }
        if (hiddenTarget != null) {
            if ("screen".equals(hiddenTarget.host)) {
                beforeScreenMount(hiddenTarget.id);
            }
            hiddenTarget.eval("if(this.monoConsole)monoConsole.show()", "MonoKit-show");
            bumpLayout();
            return;
        }
        HIDDEN_WORLD_BATCH.clear();
        for (var inst : new ArrayList<>(INSTANCES)) {
            if (inst.visible) {
                HIDDEN_WORLD_BATCH.add(inst.id);
                inst.eval("if(this.monoConsole)monoConsole.hide()", "MonoKit-hide");
            }
        }
        bumpLayout();
    }

    public static void close() {
        var minecraft = Minecraft.getInstance();
        if (!minecraft.isSameThread()) {
            minecraft.execute(ConsoleHost::close);
            return;
        }
        STORE.saveNow();
        var copy = new ArrayList<>(INSTANCES);
        INSTANCES.clear();
        HIDDEN_WORLD_BATCH.clear();
        lastScreenId = -1;
        for (var inst : copy) {
            disposeQuietly(inst);
        }
        clearRemotes();
        lastReconciledSharedVer = -1;
        lastDimension = "";
        lastSessionId = "";
        initialSyncDone = false;
        initialAdoptPending = false;
        serverLayoutAdopted = false;
        pendingSyncLayout = false;
        pendingSyncLayoutUntil = 0L;
        SERVER_SLOTS.clear();
        if (connection != null) {
            connection.close();
            connection = null;
        }
        bumpLayout();
    }

    static int count() { return INSTANCES.size(); }
    static int layoutVersion() { return LAYOUT_VERSION.get(); }
    static void bumpLayout() { LAYOUT_VERSION.incrementAndGet(); }

    static String activeEndpoint() {
        return connection != null ? connection.endpoint() : endpoint;
    }

    static String currentDimension() {
        var level = Minecraft.getInstance().level;
        return level != null ? level.dimension().location().toString() : "";
    }

    static String localPlayerName() {
        var mc = Minecraft.getInstance();
        if (mc.player != null) return mc.player.getName().getString();
        return mc.getUser() != null ? mc.getUser().getName() : "Operator";
    }

    static String lastSavedSummary() {
        STORE.ensureLoaded();
        if (STORE.sharedEnabled && connection != null
                && "connected".equals(connection.status())
                && connection.hasReceivedState()
                && !connection.serverSupportsShared()) {
            return "服务端插件过旧，请更新 MonoKit-Plugin 后重启";
        }
        var layout = STORE.server(activeEndpoint());
        long savedAt = layout.savedAt;
        String savedBy = layout.savedBy;
        if (STORE.sharedEnabled && connection != null && connection.sharedSavedAt() > savedAt) {
            savedAt = connection.sharedSavedAt();
            savedBy = connection.sharedSavedBy();
        }
        String prefix = "";
        if (STORE.sharedEnabled && connection != null && "connected".equals(connection.status()) && connection.serverSupportsShared()) {
            int count = connection.sharedCount();
            prefix = count > 0 ? ("已共享 " + count + " 个 · ") : "共享就绪 · ";
        }
        if (savedAt <= 0L) {
            return prefix.isEmpty() ? "" : (prefix + "放到世界后自动同步");
        }
        String formatted = ConsoleLayoutStore.formatTimestamp(savedAt);
        String tail = (savedBy != null && !savedBy.isBlank())
                ? ("上次保存 " + formatted + " · " + savedBy)
                : ("上次保存 " + formatted);
        return prefix + tail;
    }

    static boolean hasServerSlot(int slot) {
        return SERVER_SLOTS.contains(slot);
    }

    static String readPanelPoseJson(WorldPanel panel, boolean locked) {
        if (panel == null) return "";
        String dim = currentDimension();
        if (dim.isEmpty()) return "";
        double x = panel.position.x, y = panel.position.y, z = panel.position.z;
        float qx = panel.rotation.x, qy = panel.rotation.y, qz = panel.rotation.z, qw = panel.rotation.w;
        float w = panel.width, h = panel.height;
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || !Float.isFinite(qx) || !Float.isFinite(qy) || !Float.isFinite(qz) || !Float.isFinite(qw)
                || !Float.isFinite(w) || !Float.isFinite(h)) {
            return "";
        }
        float qLen = (float) Math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
        if (qLen < 1e-4f) {
            qx = 0f; qy = 0f; qz = 0f; qw = 1f;
        } else {
            qx /= qLen; qy /= qLen; qz /= qLen; qw /= qLen;
        }
        var obj = new JsonObject();
        obj.addProperty("dimension", dim);
        obj.addProperty("x", Math.round(x * 1000.0) / 1000.0);
        obj.addProperty("y", Math.round(y * 1000.0) / 1000.0);
        obj.addProperty("z", Math.round(z * 1000.0) / 1000.0);
        obj.addProperty("qx", Math.round(qx * 10000.0f) / 10000.0f);
        obj.addProperty("qy", Math.round(qy * 10000.0f) / 10000.0f);
        obj.addProperty("qz", Math.round(qz * 10000.0f) / 10000.0f);
        obj.addProperty("qw", Math.round(qw * 10000.0f) / 10000.0f);
        obj.addProperty("width", Math.round(w * 1000.0f) / 1000.0f);
        obj.addProperty("height", Math.round(h * 1000.0f) / 1000.0f);
        obj.addProperty("locked", locked);
        return obj.toString();
    }

    static void applyPanelPose(WorldPanel panel, double x, double y, double z,
                               float qx, float qy, float qz, float qw, float width, float height) {
        if (panel == null) return;
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return;
        panel.position.set(x, y, z);
        if (Float.isFinite(qx) && Float.isFinite(qy) && Float.isFinite(qz) && Float.isFinite(qw)) {
            float qLen = (float) Math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
            if (qLen < 1e-4f) {
                panel.rotation.set(0f, 0f, 0f, 1f);
            } else {
                panel.rotation.set(qx / qLen, qy / qLen, qz / qLen, qw / qLen);
            }
        }
        if (Float.isFinite(width) && Float.isFinite(height)) {
            float cw = Math.clamp(width, 0.5f, 16.0f);
            float ch = Math.clamp(height, 0.5f, 16.0f);
            if (Math.abs(panel.width - cw) > 0.01f || Math.abs(panel.height - ch) > 0.01f) {
                panel.size(cw, ch);
            }
        }
    }

    static void setPanelPosition(WorldPanel panel, double x, double y, double z) {
        if (panel == null || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return;
        panel.position.set(x, y, z);
    }

    static String rememberedPoseJson(int slot) {
        STORE.ensureLoaded();
        if (!STORE.rememberPosition) return "";
        String dim = currentDimension();
        if (dim.isEmpty()) return "";
        var pose = STORE.server(activeEndpoint()).slots.get(slot);
        if (pose == null || !dim.equals(pose.dimension)) return "";
        return pose.toJson().toString();
    }

    static String rememberedStageId(int slot) {
        STORE.ensureLoaded();
        var layout = STORE.server(activeEndpoint());
        var pose = layout.slots.get(slot);
        if (pose != null && pose.stageId != null && !pose.stageId.isEmpty()) {
            return pose.stageId;
        }
        String mapped = layout.slotStages.get(slot);
        return mapped == null ? "" : mapped;
    }

    static void recordStageId(int slot, boolean isRemote, String stageId) {
        if (isRemote || slot < 1 || slot > MAX_INSTANCES) return;
        STORE.ensureLoaded();
        String nextStage = stageId == null ? "" : stageId.trim();
        if (nextStage.length() > 64) nextStage = nextStage.substring(0, 64);
        var layout = STORE.server(activeEndpoint());
        boolean changed = false;
        if (nextStage.isEmpty()) {
            if (layout.slotStages.remove(slot) != null) changed = true;
        } else {
            String prev = layout.slotStages.get(slot);
            if (!nextStage.equals(prev)) {
                layout.slotStages.put(slot, nextStage);
                changed = true;
            }
        }
        var pose = layout.slots.get(slot);
        if (pose != null && !nextStage.equals(pose.stageId)) {
            pose.stageId = nextStage;
            changed = true;
        }
        if (changed) STORE.markDirty();
    }

    static String summaryJson() {
        var sb = new StringBuilder(INSTANCES.size() * 44 + 4);
        sb.append('[');
        for (int i = 0; i < INSTANCES.size(); i++) {
            var inst = INSTANCES.get(i);
            if (i > 0) sb.append(',');
            sb.append("{\"id\":").append(inst.id)
                    .append(",\"host\":\"").append("world".equals(inst.host) ? "world" : "screen").append('"')
                    .append(",\"visible\":").append(inst.visible).append('}');
        }
        sb.append(']');
        return sb.toString();
    }

    static int worldSlot(int selfId) {
        int slot = 0;
        for (var inst : INSTANCES) {
            if (inst.id != selfId && inst.visible && "world".equals(inst.host)) {
                slot++;
            }
        }
        return slot;
    }

    static void beforeScreenMount(int callerId) {
        for (var inst : new ArrayList<>(INSTANCES)) {
            if (inst.id != callerId && inst.visible && "screen".equals(inst.host)) {
                inst.eval("if(this.monoConsole)monoConsole.hide()", "MonoKit-hide-other");
            }
        }
        lastScreenId = callerId;
    }

    static void syncState(int id, String host, boolean visible) {
        var inst = findById(id);
        if (inst == null) return;
        String normalized = "world".equals(host) ? "world" : "screen";
        boolean changed = !normalized.equals(inst.host) || inst.visible != visible;
        inst.host = normalized;
        inst.visible = visible;
        if (visible) {
            HIDDEN_WORLD_BATCH.remove(id);
            if ("screen".equals(normalized)) {
                lastScreenId = id;
            }
        }
        if (changed) {
            bumpLayout();
        }
    }

    static boolean recordPose(int slot, boolean isRemote, String json, boolean persistNow) {
        if (json == null || json.isBlank()) return false;
        STORE.ensureLoaded();
        JsonObject obj;
        try {
            obj = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException exception) {
            return false;
        }
        var validatedPose = ConsoleLayoutStore.SlotPose.fromJson(obj);
        if (validatedPose == null) {
            LOGGER.warn("Skipped invalid console pose payload for slot #{}: {}", slot, json);
            return false;
        }
        boolean remember = !isRemote && STORE.rememberPosition;
        obj.addProperty("remembered", remember);
        obj.addProperty("live", true);
        long adjustedAt = obj.has("adjustedAt") && obj.get("adjustedAt").isJsonPrimitive()
                ? obj.get("adjustedAt").getAsLong() : System.currentTimeMillis();
        long savedAt = obj.has("savedAt") && obj.get("savedAt").isJsonPrimitive()
                ? obj.get("savedAt").getAsLong() : adjustedAt;

        ConsoleInstance inst = isRemote ? null : findById(slot);
        if (!isRemote) {
            if (STORE.rememberPosition) {
                var serverLayout = STORE.server(activeEndpoint());
                if (savedAt <= serverLayout.savedAt && persistNow) {
                    savedAt = serverLayout.savedAt + 1;
                    obj.addProperty("savedAt", savedAt);
                }
            }
            if (inst != null) {
                inst.locked = obj.has("locked") && obj.get("locked").isJsonPrimitive() && obj.get("locked").getAsBoolean();
                inst.adjustedAt = adjustedAt;
                inst.savedAt = savedAt;
                inst.pendingWorldJson = "";
            }
            if (STORE.rememberPosition) {
                var pose = ConsoleLayoutStore.SlotPose.fromJson(obj);
                if (pose != null) {
                    var serverLayout = STORE.server(activeEndpoint());
                    serverLayout.slots.put(pose.slot, pose);
                    if (pose.stageId != null && !pose.stageId.isEmpty()) {
                        serverLayout.slotStages.put(pose.slot, pose.stageId);
                    } else {
                        serverLayout.slotStages.remove(pose.slot);
                    }
                    if (pose.savedAt >= serverLayout.savedAt) {
                        serverLayout.savedAt = pose.savedAt;
                        serverLayout.savedBy = localPlayerName();
                    }
                    if (persistNow) STORE.saveNow();
                    else STORE.markDirty();
                    bumpLayout();
                }
            } else if (obj.has("stageId") && obj.get("stageId").isJsonPrimitive()) {
                recordStageId(slot, false, obj.get("stageId").getAsString());
            }
        }
        if (STORE.sharedEnabled) {
            if (connection != null && "connected".equals(connection.status())) {
                boolean sent = connection.sendSystem("console.upsert", obj.toString());
                if (inst != null) inst.needsUpload = !sent;
                return sent;
            }
            if (inst != null) inst.needsUpload = true;
            return false;
        }
        if (inst != null) inst.needsUpload = false;
        return true;
    }

    static boolean recordView(int slot, boolean isRemote, String json) {
        if (json == null || json.isBlank()) return false;
        STORE.ensureLoaded();
        JsonObject obj;
        try {
            obj = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException exception) {
            return false;
        }
        if (!isRemote && obj.has("stageId") && obj.get("stageId").isJsonPrimitive()) {
            recordStageId(slot, false, obj.get("stageId").getAsString());
        }
        if (!isRemote && STORE.rememberPosition && obj.has("kind") && obj.get("kind").isJsonPrimitive()) {
            var pose = STORE.server(activeEndpoint()).slots.get(slot);
            if (pose != null) {
                String nextKind = obj.get("kind").getAsString();
                if (!nextKind.equals(pose.kind)) {
                    pose.kind = nextKind;
                    STORE.markDirty();
                }
            }
        }
        if (!STORE.sharedEnabled) return true;
        if (connection != null && "connected".equals(connection.status())) {
            return connection.sendSystem("console.view", obj.toString());
        }
        return false;
    }

    static void unpublishTemporary(String sharedId) {
        if (connection == null || sharedId == null || sharedId.isBlank()) return;
        if (sharedId.startsWith("slot:")) return;
        var obj = new JsonObject();
        obj.addProperty("id", sharedId);
        connection.sendSystem("console.remove", obj.toString());
    }

    static void setSharedEnabledDeferred(boolean enabled) {
        Minecraft.getInstance().tell(() -> setSharedEnabledInternal(enabled));
    }

    static void setRememberPositionDeferred(boolean enabled) {
        Minecraft.getInstance().tell(() -> setRememberPositionInternal(enabled));
    }

    static void spawnDeferred(String preferredHost) {
        Minecraft.getInstance().tell(() -> spawnInternal(preferredHost, -1, null));
    }

    static void focusDeferred(int targetId) {
        Minecraft.getInstance().tell(() -> focusInternal(targetId));
    }

    static void closeInstanceDeferred(int targetId) {
        Minecraft.getInstance().tell(() -> closeInstanceInternal(targetId, true));
    }

    static void toggleDeferred() {
        Minecraft.getInstance().tell(ConsoleHost::toggle);
    }

    private static void ensureConnection() {
        STORE.ensureLoaded();
        if (connection == null) {
            connection = new ConsoleConnection();
            connection.setOnAuthenticated((ep, verified) -> Minecraft.getInstance().execute(() -> rememberAuthKey(ep, verified)));
            connection.endpoint(endpoint);
            connection.setAuthKey(STORE.server(endpoint).authKey);
            connection.ensureConnected();
        }
    }

    private static void setSharedEnabledInternal(boolean enabled) {
        STORE.ensureLoaded();
        if (STORE.sharedEnabled == enabled) return;
        STORE.sharedEnabled = enabled;
        STORE.saveNow();
        if (!enabled) {
            if (connection != null) {
                connection.sendSystem("console.clear", "{}");
            }
            clearRemotes();
            if (INSTANCES.isEmpty() && connection != null) {
                connection.close();
                connection = null;
            }
        } else {
            boolean reused = connection != null;
            ensureConnection();
            if (reused && connection != null && "connected".equals(connection.status())) {
                connection.sendSystem("console.join", "{}");
            }
            initialSyncDone = false;
            initialAdoptPending = false;
            serverLayoutAdopted = false;
            pendingSyncLayout = false;
            pendingSyncLayoutUntil = 0L;
            lastReconciledSharedVer = -1;
            SERVER_SLOTS.clear();
            for (var inst : INSTANCES) {
                inst.lastAppliedRevision = 0L;
            }
        }
        bumpLayout();
    }

    private static void setRememberPositionInternal(boolean enabled) {
        STORE.ensureLoaded();
        if (STORE.rememberPosition == enabled) return;
        STORE.rememberPosition = enabled;
        STORE.saveNow();
        if (enabled) {
            for (var inst : new ArrayList<>(INSTANCES)) {
                if (inst.visible && "world".equals(inst.host)) {
                    inst.eval("if(this.monoConsole)monoConsole.republish()", "MonoKit-save-pose");
                }
            }
        }
        bumpLayout();
    }

    private static void performInitialSync(String dim, String sid) {
        if (connection == null || !connection.serverSupportsShared()) return;
        if (!STORE.sharedEnabled) {
            connection.sendSystem("console.clear", "{}");
            return;
        }
        var localLayout = STORE.server(activeEndpoint());
        long serverSavedAt = connection.sharedSavedAt();
        boolean localHasConsoles = !localLayout.slots.isEmpty();
        boolean serverHasAnyConsoles = connection.sharedCount() > 0;
        boolean serverInitialized = serverHasAnyConsoles || serverSavedAt > 0L;
        boolean hasEarlierSession = connection.serverSupportsSessionOrder()
                && !connection.sharedLeaderSession().isEmpty()
                && !sid.equals(connection.sharedLeaderSession());

        if (!hasEarlierSession && !serverInitialized) {
            if (STORE.rememberPosition && localHasConsoles) {
                long pushSavedAt = Math.max(System.currentTimeMillis(), localLayout.savedAt);
                var payload = new JsonObject();
                payload.addProperty("savedAt", pushSavedAt);
                payload.addProperty("savedBy", (localLayout.savedBy == null || localLayout.savedBy.isBlank())
                        ? localPlayerName() : localLayout.savedBy);
                var arr = new JsonArray();
                for (var pose : localLayout.slots.values()) {
                    arr.add(pose.toJson());
                }
                payload.add("consoles", arr);
                if (connection.sendSystem("console.syncLayout", payload.toString())) {
                    pendingSyncLayout = true;
                    pendingSyncLayoutUntil = System.currentTimeMillis() + 5000L;
                    LOGGER.info("Pushed initial console layout as first session (localSlots={})", localLayout.slots.size());
                    for (var pose : localLayout.slots.values()) {
                        if (dim.equals(pose.dimension) && findById(pose.slot) == null) {
                            spawnInternal("world", pose.slot, pose.toJson());
                        }
                    }
                    return;
                }
            }
            serverLayoutAdopted = true;
            for (var inst : new ArrayList<>(INSTANCES)) {
                if (inst.visible && "world".equals(inst.host)) {
                    inst.needsUpload = false;
                    inst.eval("if(this.monoConsole)monoConsole.republish()", "MonoKit-republish");
                }
            }
            return;
        }

        serverLayoutAdopted = true;
        initialAdoptPending = true;
        for (var inst : INSTANCES) {
            inst.needsUpload = false;
        }
        LOGGER.info("Adopting shared console layout from earlier session/server (leader={}, serverConsoles={}, serverSavedAt={})",
                connection.sharedLeaderSession(), connection.sharedCount(), serverSavedAt);
    }

    private static void reconcileShared(String currentDim, String mySession) {
        if (!connection.serverSupportsShared()) {
            bumpLayout();
            return;
        }
        long serverSavedAt = connection.sharedSavedAt();
        boolean hasEarlier = connection.serverSupportsSessionOrder()
                && !mySession.isEmpty()
                && !connection.sharedLeaderSession().isEmpty()
                && !mySession.equals(connection.sharedLeaderSession());
        if (pendingSyncLayout) {
            if (hasEarlier) {
                pendingSyncLayout = false;
                serverLayoutAdopted = true;
                initialAdoptPending = true;
            } else if (serverSavedAt > 0L) {
                pendingSyncLayout = false;
                serverLayoutAdopted = true;
            } else if (System.currentTimeMillis() < pendingSyncLayoutUntil) {
                return;
            } else {
                pendingSyncLayout = false;
                serverLayoutAdopted = true;
                initialAdoptPending = true;
            }
        }

        JsonArray array;
        try {
            var parsed = JsonParser.parseString(connection.sharedConsolesJson());
            if (!parsed.isJsonArray()) return;
            array = parsed.getAsJsonArray();
        } catch (RuntimeException exception) {
            return;
        }

        String serverSavedBy = connection.sharedSavedBy();
        var localLayout = STORE.server(activeEndpoint());

        Set<Integer> serverRememberedSlots = new HashSet<>();
        Set<String> activeTempRemotes = new HashSet<>();
        Map<Integer, ConsoleLayoutStore.SlotPose> authoritativePoses = new LinkedHashMap<>();
        long maxPoseSavedAt = 0L;

        for (JsonElement element : array) {
            if (!element.isJsonObject()) continue;
            JsonObject obj = element.getAsJsonObject();
            String sharedId = getString(obj, "id");
            String ownerSession = getString(obj, "ownerSession");
            String updatedBy = getString(obj, "updatedBy");
            String entryDim = getString(obj, "dimension");
            boolean remembered = !obj.has("remembered") || (obj.get("remembered").isJsonPrimitive() && obj.get("remembered").getAsBoolean());
            long rev = obj.has("revision") && obj.get("revision").isJsonPrimitive() ? obj.get("revision").getAsLong() : 0L;
            if (sharedId.isEmpty()) continue;

            if (remembered) {
                int slot = obj.has("slot") && obj.get("slot").isJsonPrimitive() ? obj.get("slot").getAsInt() : 1;
                if (slot < 1 || slot > MAX_INSTANCES) continue;
                serverRememberedSlots.add(slot);
                var parsedPose = ConsoleLayoutStore.SlotPose.fromJson(obj);
                if (parsedPose != null) {
                    authoritativePoses.put(slot, parsedPose);
                    if (parsedPose.savedAt > maxPoseSavedAt) maxPoseSavedAt = parsedPose.savedAt;
                }
                if (!STORE.sharedEnabled) continue;

                ConsoleInstance existing = findById(slot);
                boolean sameDim = currentDim.equals(entryDim);
                if (existing == null) {
                    if (sameDim) {
                        spawnInternal("world", slot, obj);
                        ConsoleInstance created = findById(slot);
                        if (created != null) created.lastAppliedRevision = rev;
                    }
                } else {
                    if (!sameDim) {
                        if ("world".equals(existing.host) && existing.visible) {
                            existing.eval("if(this.monoConsole)monoConsole.hide()", "MonoKit-dim-hide");
                        }
                        existing.pendingWorldJson = "";
                        continue;
                    }
                    boolean fromOther = mySession.isEmpty() || !updatedBy.equals(mySession) || initialAdoptPending;
                    if (rev > existing.lastAppliedRevision) {
                        existing.lastAppliedRevision = rev;
                        existing.locked = obj.has("locked") && obj.get("locked").isJsonPrimitive() && obj.get("locked").getAsBoolean();
                        existing.adjustedAt = obj.has("adjustedAt") && obj.get("adjustedAt").isJsonPrimitive() ? obj.get("adjustedAt").getAsLong() : existing.adjustedAt;
                        existing.savedAt = obj.has("savedAt") && obj.get("savedAt").isJsonPrimitive() ? obj.get("savedAt").getAsLong() : existing.savedAt;
                        if (fromOther) {
                            if ("world".equals(existing.host) && existing.visible) {
                                existing.pendingStateJson = obj.toString();
                                existing.eval("if(this.monoConsole)monoConsole.applySharedUpdate()", "MonoKit-sync-slot");
                            } else if (!existing.visible && !HIDDEN_WORLD_BATCH.contains(slot)) {
                                existing.pendingStateJson = obj.toString();
                                existing.pendingWorldJson = "";
                                existing.eval("if(this.monoConsole)monoConsole.mountSharedWorld()", "MonoKit-mount-shared");
                            } else if ("screen".equals(existing.host) && existing.visible) {
                                existing.pendingWorldJson = obj.toString();
                            }
                        }
                    } else if (!existing.visible && !HIDDEN_WORLD_BATCH.contains(slot) && "world".equals(existing.host)) {
                        existing.pendingStateJson = obj.toString();
                        existing.eval("if(this.monoConsole)monoConsole.mountSharedWorld()", "MonoKit-dim-restore");
                    }
                }
                continue;
            }

            if (!mySession.isEmpty() && ownerSession.equals(mySession)) continue;
            if (!STORE.sharedEnabled || !currentDim.equals(entryDim)) continue;
            activeTempRemotes.add(sharedId);
            RemoteInstance remote = REMOTES.get(sharedId);
            if (remote == null) {
                spawnRemote(sharedId, obj, rev);
            } else if (rev > remote.lastAppliedRevision) {
                remote.lastAppliedRevision = rev;
                if (mySession.isEmpty() || !updatedBy.equals(mySession)) {
                    remote.pendingStateJson = obj.toString();
                    remote.eval("if(this.monoConsole)monoConsole.applySharedUpdate()", "MonoKit-sync-remote");
                }
            }
        }

        Set<Integer> prevServerSlots = new HashSet<>(SERVER_SLOTS);
        boolean serverHasRemembered = !serverRememberedSlots.isEmpty();
        boolean serverClearedLive = !serverHasRemembered && !prevServerSlots.isEmpty();
        boolean adoptAuthoritativeLayout = STORE.sharedEnabled && serverLayoutAdopted
                && (initialAdoptPending || serverHasRemembered || serverClearedLive || serverSavedAt > 0L);

        SERVER_SLOTS.clear();
        SERVER_SLOTS.addAll(serverRememberedSlots);

        if (adoptAuthoritativeLayout && STORE.rememberPosition) {
            long adoptedSavedAt = serverSavedAt > 0L ? serverSavedAt : maxPoseSavedAt;
            boolean slotsChanged = !localLayout.slots.keySet().equals(authoritativePoses.keySet());
            localLayout.slots.clear();
            localLayout.slots.putAll(authoritativePoses);
            for (var pose : authoritativePoses.values()) {
                if (pose.stageId != null && !pose.stageId.isEmpty()) {
                    localLayout.slotStages.put(pose.slot, pose.stageId);
                } else {
                    localLayout.slotStages.remove(pose.slot);
                }
            }
            localLayout.savedAt = adoptedSavedAt;
            localLayout.savedBy = serverSavedBy;
            if (initialAdoptPending || slotsChanged) STORE.saveNow();
            else STORE.markDirty();
        }
        bumpLayout();

        boolean forceInitialPrune = initialAdoptPending;
        initialAdoptPending = false;

        if (STORE.sharedEnabled && serverLayoutAdopted) {
            if (forceInitialPrune) {
                for (var inst : new ArrayList<>(INSTANCES)) {
                    if ("world".equals(inst.host) && !serverRememberedSlots.contains(inst.id)) {
                        closeInstanceInternal(inst.id, false);
                    }
                }
            } else if (STORE.rememberPosition && (serverHasRemembered || serverClearedLive)) {
                long now = System.currentTimeMillis();
                for (var inst : new ArrayList<>(INSTANCES)) {
                    if ("world".equals(inst.host) && inst.visible
                            && !serverRememberedSlots.contains(inst.id)
                            && !inst.needsUpload
                            && (prevServerSlots.contains(inst.id) || now - inst.createdAt > 2500L)) {
                        closeInstanceInternal(inst.id, false);
                    }
                }
            }
        }

        for (String existingId : new ArrayList<>(REMOTES.keySet())) {
            if (!activeTempRemotes.contains(existingId)) {
                RemoteInstance removed = REMOTES.remove(existingId);
                if (removed != null) disposeRemoteQuietly(removed);
            }
        }
    }

    private static void spawnRemote(String sharedId, JsonObject initialObj, long rev) {
        var minecraft = Minecraft.getInstance();
        int routingId = ++nextRemoteRoutingId;
        String ownerName = getString(initialObj, "ownerName");
        if (ownerName.isEmpty()) ownerName = "Operator";
        int slot = initialObj.has("slot") && initialObj.get("slot").isJsonPrimitive()
                ? initialObj.get("slot").getAsInt() : 1;
        RemoteInstance remote = null;
        try {
            if (!ArcRuntime.initialized()) ArcRuntime.init(minecraft);
            connection.registerInstance(routingId);
            var env = new ScriptEnvironment();
            remote = new RemoteInstance(sharedId, routingId, ownerName, slot, env);
            remote.pendingStateJson = initialObj.toString();
            remote.lastAppliedRevision = rev;
            env.put("monoBridge", connection);
            env.put("monoHost", new HostBridge(routingId, slot, "world", true, ownerName, sharedId, remote));
            env.setCallbackErrorHandler(error -> LOGGER.error("ArcLib remote callback ({})", sharedId, error));
            REMOTES.put(sharedId, remote);
            env.evaluate(loadScript(), "monokit-console.js");
        } catch (Exception exception) {
            LOGGER.error("ArcLib remote console ({})", sharedId, exception);
            REMOTES.remove(sharedId);
            if (remote != null) disposeRemoteQuietly(remote);
            else if (connection != null) connection.unregisterInstance(routingId);
        }
    }

    private static void clearRemotes() {
        var copy = new ArrayList<>(REMOTES.values());
        REMOTES.clear();
        for (var remote : copy) {
            disposeRemoteQuietly(remote);
        }
    }

    private static void disposeRemoteQuietly(RemoteInstance remote) {
        try {
            remote.eval("if(this.monoConsole)monoConsole.dispose()", "MonoKit-remote-close");
        } catch (RuntimeException exception) {
            LOGGER.warn("ArcLib remote dispose ({})", remote.sharedId, exception);
        }
        if (connection != null) {
            connection.unregisterInstance(remote.routingId);
        }
    }

    private static void spawnInternal(String preferredHost, int explicitSlot, JsonObject initialPoseObj) {
        if (INSTANCES.size() >= MAX_INSTANCES) return;
        var minecraft = Minecraft.getInstance();
        String host = "world".equals(preferredHost) ? "world" : "screen";
        int id = explicitSlot > 0 ? explicitSlot : allocateId();
        if (id < 1 || id > MAX_INSTANCES || findById(id) != null) return;

        ConsoleInstance instance = null;
        try {
            if (!ArcRuntime.initialized()) ArcRuntime.init(minecraft);
            ensureConnection();
            if ("screen".equals(host)) {
                beforeScreenMount(id);
            }
            connection.registerInstance(id);
            var env = new ScriptEnvironment();
            instance = new ConsoleInstance(id, env, host);
            if (initialPoseObj != null) {
                instance.pendingStateJson = initialPoseObj.toString();
                instance.locked = initialPoseObj.has("locked") && initialPoseObj.get("locked").isJsonPrimitive()
                        && initialPoseObj.get("locked").getAsBoolean();
                instance.adjustedAt = initialPoseObj.has("adjustedAt") && initialPoseObj.get("adjustedAt").isJsonPrimitive()
                        ? initialPoseObj.get("adjustedAt").getAsLong() : 0L;
                instance.savedAt = initialPoseObj.has("savedAt") && initialPoseObj.get("savedAt").isJsonPrimitive()
                        ? initialPoseObj.get("savedAt").getAsLong() : 0L;
            }
            env.put("monoBridge", connection);
            env.put("monoHost", new HostBridge(id, id, host, false, "", "", instance));
            env.setCallbackErrorHandler(error -> LOGGER.error("ArcLib callback (#{})", id, error));

            INSTANCES.add(instance);
            INSTANCES.sort(Comparator.comparingInt(it -> it.id));

            env.evaluate(loadScript(), "monokit-console.js");
            if ("screen".equals(instance.host) && instance.visible) {
                lastScreenId = id;
            }
            bumpLayout();
        } catch (Exception exception) {
            LOGGER.error("ArcLib console (#{})", id, exception);
            if (instance != null) {
                INSTANCES.remove(instance);
                disposeQuietly(instance);
            }
            if (connection != null) {
                connection.unregisterInstance(id);
                if (INSTANCES.isEmpty() && !STORE.sharedEnabled) {
                    connection.close();
                    connection = null;
                }
            }
            bumpLayout();
            if (minecraft.player != null) {
                minecraft.player.displayClientMessage(
                        Component.translatable("message.monokit_console.failed", exception.getMessage()), false);
            }
        }
    }

    private static void focusInternal(int targetId) {
        var target = findById(targetId);
        if (target == null) return;
        HIDDEN_WORLD_BATCH.remove(targetId);
        if (!target.visible) {
            if ("screen".equals(target.host)) {
                beforeScreenMount(targetId);
            }
            target.eval("if(this.monoConsole)monoConsole.show()", "MonoKit-focus");
            bumpLayout();
            return;
        }
        if ("world".equals(target.host)) {
            boolean hidScreen = false;
            for (var inst : new ArrayList<>(INSTANCES)) {
                if (inst.id != targetId && inst.visible && "screen".equals(inst.host)) {
                    inst.eval("if(this.monoConsole)monoConsole.hide()", "MonoKit-hide-for-world");
                    hidScreen = true;
                }
            }
            if (hidScreen) bumpLayout();
        }
    }

    private static void closeInstanceInternal(int targetId, boolean userInitiated) {
        var target = findById(targetId);
        if (target == null) return;
        INSTANCES.remove(target);
        HIDDEN_WORLD_BATCH.remove(targetId);
        if (lastScreenId == targetId) lastScreenId = -1;
        disposeQuietly(target);

        if (userInitiated) {
            long now = System.currentTimeMillis();
            if (STORE.rememberPosition) {
                var layout = STORE.server(activeEndpoint());
                if (layout.slots.remove(targetId) != null) {
                    layout.savedAt = Math.max(now, layout.savedAt + 1);
                    layout.savedBy = localPlayerName();
                    STORE.saveNow();
                }
            }
            if (STORE.sharedEnabled && connection != null) {
                var obj = new JsonObject();
                obj.addProperty("id", STORE.rememberPosition ? ("slot:" + targetId) : (connection.sessionId() + ":" + targetId));
                obj.addProperty("savedAt", now);
                obj.addProperty("byName", localPlayerName());
                connection.sendSystem("console.remove", obj.toString());
            }
        }

        if (connection != null) {
            connection.unregisterInstance(targetId);
            if (INSTANCES.isEmpty() && !STORE.sharedEnabled) {
                connection.close();
                connection = null;
            }
        }
        bumpLayout();
    }

    private static void disposeQuietly(ConsoleInstance inst) {
        try {
            inst.eval("if(this.monoConsole)monoConsole.dispose()", "MonoKit-close");
        } catch (RuntimeException exception) {
            LOGGER.warn("ArcLib dispose (#{})", inst.id, exception);
        }
    }

    private static int allocateId() {
        for (int candidate = 1; candidate <= MAX_INSTANCES; candidate++) {
            if (findById(candidate) == null) return candidate;
        }
        return -1;
    }

    private static ConsoleInstance findById(int id) {
        if (id <= 0) return null;
        for (var inst : INSTANCES) {
            if (inst.id == id) return inst;
        }
        return null;
    }

    private static String getString(JsonObject obj, String key) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) return "";
        return obj.get(key).getAsString();
    }

    private static String loadScript() throws IOException {
        if (scriptCache != null) return scriptCache;
        try (var input = ConsoleHost.class.getResourceAsStream("/monokit-console.js")) {
            if (input == null) throw new IOException("monokit-console.js");
            scriptCache = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            return scriptCache;
        }
    }

    private interface StateHolder {
        String pullPendingState();
        String pullPendingWorldState();
    }

    private static final class ConsoleInstance implements StateHolder {
        final int id;
        final ScriptEnvironment env;
        final long createdAt = System.currentTimeMillis();
        String host;
        boolean visible;
        boolean locked;
        long adjustedAt;
        long savedAt;
        long lastAppliedRevision;
        boolean needsUpload;
        String pendingStateJson = "";
        String pendingWorldJson = "";

        ConsoleInstance(int id, ScriptEnvironment env, String host) {
            this.id = id;
            this.env = env;
            this.host = host;
            this.visible = true;
        }

        void eval(String code, String name) {
            env.evaluate(code, name);
        }

        @Override
        public String pullPendingState() {
            String v = pendingStateJson;
            pendingStateJson = "";
            return v;
        }

        @Override
        public String pullPendingWorldState() {
            String v = pendingWorldJson;
            pendingWorldJson = "";
            return v;
        }
    }

    private static final class RemoteInstance implements StateHolder {
        final String sharedId;
        final int routingId;
        final String ownerName;
        final int slot;
        final ScriptEnvironment env;
        long lastAppliedRevision;
        String pendingStateJson = "";

        RemoteInstance(String sharedId, int routingId, String ownerName, int slot, ScriptEnvironment env) {
            this.sharedId = sharedId;
            this.routingId = routingId;
            this.ownerName = ownerName;
            this.slot = slot;
            this.env = env;
        }

        void eval(String code, String name) {
            env.evaluate(code, name);
        }

        @Override
        public String pullPendingState() {
            String v = pendingStateJson;
            pendingStateJson = "";
            return v;
        }

        @Override
        public String pullPendingWorldState() {
            return "";
        }
    }

    public static final class HostBridge {
        private final int routingId;
        private final int slot;
        private final String initialHost;
        private final boolean remote;
        private final String ownerName;
        private final String fixedSharedId;
        private final StateHolder stateHolder;

        HostBridge(int routingId, int slot, String initialHost, boolean remote,
                   String ownerName, String fixedSharedId, StateHolder stateHolder) {
            this.routingId = routingId;
            this.slot = slot;
            this.initialHost = initialHost;
            this.remote = remote;
            this.ownerName = ownerName;
            this.fixedSharedId = fixedSharedId;
            this.stateHolder = stateHolder;
        }

        public int id() { return routingId; }
        public int instanceNum() { return slot; }
        public String initialHost() { return initialHost; }
        public boolean isRemote() { return remote; }
        public String ownerName() { return ownerName; }
        public String playerName() { return ConsoleHost.localPlayerName(); }
        public String currentDimension() { return ConsoleHost.currentDimension(); }
        public String sharedId() {
            if (remote) return fixedSharedId;
            if (ConsoleHost.isRememberPosition()) return "slot:" + slot;
            String sid = connection != null ? connection.sessionId() : "";
            return sid.isEmpty() ? "" : (sid + ":" + slot);
        }
        public boolean sharedEnabled() { return ConsoleHost.isSharedEnabled(); }
        public void setSharedEnabled(boolean value) { ConsoleHost.setSharedEnabledDeferred(value); }
        public boolean rememberPosition() { return ConsoleHost.isRememberPosition(); }
        public void setRememberPosition(boolean value) { ConsoleHost.setRememberPositionDeferred(value); }
        public boolean hasSavedAuthKey() { return ConsoleHost.hasSavedAuthKey(); }
        public String rememberedPoseJson() { return remote ? "" : ConsoleHost.rememberedPoseJson(slot); }
        public String rememberedStageId() { return remote ? "" : ConsoleHost.rememberedStageId(slot); }
        public void recordStageId(String stageId) { ConsoleHost.recordStageId(slot, remote, stageId); }
        public boolean hasServerSlot() { return ConsoleHost.hasServerSlot(slot); }
        public String lastSavedSummary() { return ConsoleHost.lastSavedSummary(); }
        public String readPanelPoseJson(WorldPanel panel, boolean locked) {
            return ConsoleHost.readPanelPoseJson(panel, locked);
        }
        public void applyPanelPose(WorldPanel panel, double x, double y, double z,
                                   float qx, float qy, float qz, float qw, float width, float height) {
            ConsoleHost.applyPanelPose(panel, x, y, z, qx, qy, qz, qw, width, height);
        }
        public void setPanelPosition(WorldPanel panel, double x, double y, double z) {
            ConsoleHost.setPanelPosition(panel, x, y, z);
        }
        public boolean recordPose(String json, boolean persistNow) { return ConsoleHost.recordPose(slot, remote, json, persistNow); }
        public boolean recordView(String json) { return ConsoleHost.recordView(slot, remote, json); }
        public void unpublishTemporary(String sharedId) { ConsoleHost.unpublishTemporary(sharedId); }
        public String pullRemoteState() { return stateHolder.pullPendingState(); }
        public String pullPendingWorldState() { return stateHolder.pullPendingWorldState(); }
        public int count() { return ConsoleHost.count(); }
        public int maxInstances() { return MAX_INSTANCES; }
        public int layoutVersion() { return ConsoleHost.layoutVersion(); }
        public String summaryJson() { return ConsoleHost.summaryJson(); }
        public String videoScreensJson() { return ClientBridgeHook.videoScreensJson(); }
        public int worldSlot(int selfId) { return ConsoleHost.worldSlot(selfId); }
        public void beforeScreenMount(int selfId) { ConsoleHost.beforeScreenMount(selfId); }
        public void syncState(int selfId, String host, boolean visible) {
            if (!remote) ConsoleHost.syncState(selfId, host, visible);
        }
        public void spawn(String preferredHost) { ConsoleHost.spawnDeferred(preferredHost); }
        public void focus(int targetId) { ConsoleHost.focusDeferred(targetId); }
        public void closeInstance(int targetId) { ConsoleHost.closeInstanceDeferred(targetId); }
        public void toggle() { ConsoleHost.toggleDeferred(); }
    }
}

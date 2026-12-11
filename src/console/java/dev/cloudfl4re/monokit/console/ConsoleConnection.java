package dev.cloudfl4re.monokit.console;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ConsoleConnection implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger("MonoKit-Console");
    private static final long PING_INTERVAL_MS = 15_000L;
    private static final long IDLE_TIMEOUT_MS = 60_000L;
    private static final long RECONNECT_INITIAL_MS = 1_500L;
    private static final long RECONNECT_MAX_MS = 5_000L;
    private static final ByteBuffer EMPTY_PING = ByteBuffer.allocate(0);

    private final ScheduledExecutorService worker =
            Executors.newScheduledThreadPool(2, Thread.ofPlatform().daemon().name("MonoKit-console-", 0).factory());
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).executor(worker).build();
    private final ArrayBlockingQueue<String> outgoing = new ArrayBlockingQueue<>(256);
    private final ConcurrentHashMap<Integer, ArrayBlockingQueue<String>> instanceResults = new ConcurrentHashMap<>();
    private final AtomicReference<ConsoleViewSnapshot> snapshot =
            new AtomicReference<>(ConsoleViewSnapshot.from(null, "{}", new JsonObject()));
    private final AtomicReference<String> sharedConsolesJson = new AtomicReference<>("[]");
    private final AtomicLong sharedConsolesVersion = new AtomicLong(1);
    private final AtomicInteger statusVersion = new AtomicInteger(1);
    private volatile long serverSharedVersion = -1;
    private volatile long sharedSavedAt = 0L;
    private volatile String sharedSavedBy = "";
    private volatile String sharedLeaderSession = "";
    private volatile int sharedSessionCount = 0;
    private volatile boolean hasReceivedState = false;
    private volatile boolean serverSupportsShared = false;
    private volatile boolean serverSupportsSessionOrder = false;
    private volatile int sharedCount = 0;
    private volatile int sharedRememberedCount = 0;
    private volatile boolean userEndpointOverride = false;
    private volatile String sessionId = "";
    private volatile String status = "disconnected";
    private volatile String endpoint = "ws://127.0.0.1:2500/ws";
    private volatile String authKey = "";
    private volatile BiConsumer<String, String> onAuthenticated;
    private volatile WebSocket socket;
    private volatile CompletableFuture<WebSocket> sent = CompletableFuture.completedFuture(null);
    private volatile long generation;
    private volatile long lastReceived;
    private volatile long lastPing;
    private volatile boolean autoReconnect = true;
    private volatile boolean closed;
    private ScheduledFuture<?> reconnectTask;
    private long reconnectDelayMs = RECONNECT_INITIAL_MS;
    private long requestId;

    public ConsoleConnection() {
        worker.scheduleWithFixedDelay(this::flush, 40, 40, TimeUnit.MILLISECONDS);
        worker.scheduleWithFixedDelay(this::keepalive, 5, 5, TimeUnit.SECONDS);
    }

    public void registerInstance(int instanceId) {
        instanceResults.computeIfAbsent(instanceId, ignored -> new ArrayBlockingQueue<>(128));
    }

    public void unregisterInstance(int instanceId) {
        instanceResults.remove(instanceId);
    }

    public String endpoint() { return endpoint; }
    public String authKey() { return authKey; }

    public synchronized void setAuthKey(String key) {
        authKey = key == null ? "" : key.trim();
    }

    public void setOnAuthenticated(BiConsumer<String, String> listener) {
        onAuthenticated = listener;
    }

    public synchronized void endpoint(String value) {
        if (value == null || value.isBlank()) return;
        if (!status.equals("connected") && !status.equals("connecting") && !status.equals("authenticating")) {
            endpoint = value.trim();
        }
    }

    public synchronized void updateServerEndpoint(String value) {
        updateServerEndpoint(value, authKey);
    }

    public synchronized void updateServerEndpoint(String value, String rememberedKey) {
        if (value == null || value.isBlank()) return;
        String trimmed = value.trim();
        if (userEndpointOverride) return;
        String nextKey = rememberedKey == null ? "" : rememberedKey.trim();
        if (trimmed.equals(endpoint)) {
            if (authKey.isBlank() && !nextKey.isBlank()) {
                authKey = nextKey;
            }
            if ("connect_failed".equals(status) || "invalid_connection".equals(status)
                    || "disconnected".equals(status) || "auth_required".equals(status)) {
                if (!authKey.isBlank()) {
                    autoReconnect = true;
                    connectInternal(trimmed);
                } else {
                    setStatus("auth_required");
                }
            }
            return;
        }
        endpoint = trimmed;
        authKey = nextKey;
        autoReconnect = !authKey.isBlank();
        reconnectDelayMs = RECONNECT_INITIAL_MS;
        connectInternal(trimmed);
    }

    public String sessionId() { return sessionId; }
    public String status() { return status; }
    public int statusVersion() { return statusVersion.get(); }
    public String renderStatus() { return ClientBridgeHook.renderStatus(); }
    public String snapshot() { return snapshot.get().raw(); }
    public long snapshotVersion() { return snapshot.get().version(); }
    public ConsoleViewSnapshot uiSnapshot() { return snapshot.get(); }
    public String sharedConsolesJson() { return sharedConsolesJson.get(); }
    public long sharedConsolesVersion() { return sharedConsolesVersion.get(); }
    public long sharedSavedAt() { return sharedSavedAt; }
    public String sharedSavedBy() { return sharedSavedBy; }
    public String sharedLeaderSession() { return sharedLeaderSession; }
    public int sharedSessionCount() { return sharedSessionCount; }
    public boolean hasReceivedState() { return hasReceivedState; }
    public boolean serverSupportsShared() { return serverSupportsShared; }
    public boolean serverSupportsSessionOrder() { return serverSupportsSessionOrder; }
    public int sharedCount() { return sharedCount; }
    public int sharedRememberedCount() { return sharedRememberedCount; }

    public boolean hasResultsFor(int instanceId) {
        var queue = instanceResults.get(instanceId);
        return queue != null && !queue.isEmpty();
    }

    public String pollFor(int instanceId) {
        var queue = instanceResults.get(instanceId);
        if (queue == null) return "";
        String result = queue.poll();
        return result == null ? "" : result;
    }

    public boolean hasResults() { return hasResultsFor(1); }
    public String poll() { return pollFor(1); }

    private void setStatus(String next) {
        if (!next.equals(status)) {
            status = next;
            statusVersion.incrementAndGet();
        }
    }

    private void publishSnapshot(long connectionGeneration, String raw, JsonObject json) {
        var next = ConsoleViewSnapshot.from(snapshot.get(), raw, json);
        synchronized (this) {
            if (generation == connectionGeneration && !closed) snapshot.set(next);
        }
    }

    private void setSharedConsoles(String nextJson, long serverVer, long savedAt, String savedBy,
                                   String leaderSession, int sessionCount, boolean supportsSessionOrder,
                                   boolean received, boolean supportsShared, int count, int rememberedCount) {
        serverSharedVersion = serverVer;
        sharedSavedAt = savedAt;
        sharedSavedBy = savedBy == null ? "" : savedBy;
        sharedLeaderSession = leaderSession == null ? "" : leaderSession;
        sharedSessionCount = Math.max(0, sessionCount);
        serverSupportsSessionOrder = supportsSessionOrder;
        hasReceivedState = received;
        serverSupportsShared = supportsShared;
        sharedCount = Math.max(0, count);
        sharedRememberedCount = Math.max(0, rememberedCount);
        sharedConsolesJson.set(nextJson);
        sharedConsolesVersion.incrementAndGet();
    }

    public synchronized void ensureConnected() {
        if (closed) return;
        if (authKey == null || authKey.isBlank()) {
            autoReconnect = false;
            if (!status.equals("connected") && !status.equals("connecting") && !status.equals("authenticating")) {
                setStatus("auth_required");
            }
            return;
        }
        autoReconnect = true;
        if (status.equals("connected") || status.equals("connecting") || status.equals("authenticating")) return;
        connectInternal(endpoint);
    }

    public synchronized void connect(String address) {
        connect(address, authKey);
    }

    public synchronized void connect(String address, String key) {
        if (closed) return;
        if (address != null && !address.isBlank() && !address.trim().equals(endpoint)) {
            userEndpointOverride = true;
        }
        authKey = key == null ? "" : key.trim();
        autoReconnect = !authKey.isBlank();
        reconnectDelayMs = RECONNECT_INITIAL_MS;
        connectInternal(address);
    }

    private synchronized void connectInternal(String address) {
        cancelReconnect();
        abortSocket("disconnected", false);
        try {
            String target = (address == null || address.isBlank()) ? endpoint : address.trim();
            var uri = URI.create(target);
            if (!("ws".equals(uri.getScheme()) || "wss".equals(uri.getScheme()))
                    || uri.getHost() == null || !"/ws".equals(uri.getPath()) || uri.getUserInfo() != null) {
                setStatus("invalid_connection");
                return;
            }
            endpoint = target;
            if (authKey == null || authKey.isBlank()) {
                autoReconnect = false;
                setStatus("auth_required");
                return;
            }
            setStatus("connecting");
            long id = generation;
            client.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(8))
                    .buildAsync(uri, new Listener(id))
                    .whenComplete((opened, error) -> {
                        synchronized (ConsoleConnection.this) {
                            if (error != null && id == generation) {
                                setStatus("connect_failed");
                                scheduleReconnect(id);
                            }
                        }
                    });
        } catch (IllegalArgumentException exception) {
            setStatus("invalid_connection");
        }
    }

    public synchronized String send(String operation, String data) {
        return sendFor(1, operation, data);
    }

    public synchronized String sendFor(int instanceId, String operation, String data) {
        if (!status.equals("connected")) return "";
        registerInstance(instanceId);
        var message = new JsonObject();
        String id = instanceId + ":" + (++requestId);
        message.addProperty("version", 1);
        message.addProperty("requestId", id);
        message.addProperty("op", operation);
        message.add("data", JsonParser.parseString(data));
        if (!outgoing.offer(message.toString())) return "";
        return id;
    }

    public synchronized boolean sendSystem(String operation, String data) {
        if (!status.equals("connected")) return false;
        var message = new JsonObject();
        String id = "0:" + (++requestId);
        message.addProperty("version", 1);
        message.addProperty("requestId", id);
        message.addProperty("op", operation);
        message.add("data", JsonParser.parseString(data));
        return outgoing.offer(message.toString());
    }

    private void flush() {
        synchronized (this) {
            var current = socket;
            if (current == null || !status.equals("connected") || !sent.isDone()) return;
            String message = outgoing.poll();
            if (message == null) return;
            long id = generation;
            try {
                sent = current.sendText(message, true);
                sent.exceptionally(error -> {
                    onConnectionLost(id, current);
                    return null;
                });
            } catch (RuntimeException exception) {
                onConnectionLost(id, current);
            }
        }
    }

    private void keepalive() {
        if (closed) return;
        long now = System.currentTimeMillis();
        synchronized (this) {
            WebSocket current = socket;
            long id = generation;
            if (current == null || !status.equals("connected")) return;
            if (lastReceived > 0 && now - lastReceived > IDLE_TIMEOUT_MS) {
                onConnectionLost(id, current);
                return;
            }
            if (now - lastPing < PING_INTERVAL_MS || !sent.isDone()) return;
            lastPing = now;
            try {
                sent = current.sendPing(EMPTY_PING.asReadOnlyBuffer());
                sent.exceptionally(error -> {
                    onConnectionLost(id, current);
                    return null;
                });
            } catch (RuntimeException exception) {
                onConnectionLost(id, current);
            }
        }
    }

    private synchronized void onAuthFailed(long id, WebSocket failed) {
        if (id != generation || closed) return;
        autoReconnect = false;
        cancelReconnect();
        if (failed != null && socket == failed) {
            socket = null;
            try { failed.abort(); } catch (RuntimeException ignored) {}
        }
        sessionId = "";
        outgoing.clear();
        setSharedConsoles("[]", -1, 0L, "", "", 0, false, false, false, 0, 0);
        setStatus("auth_failed");
    }

    private synchronized void onInvalidResponse(long id, WebSocket failed) {
        if (id != generation || closed) return;
        if (failed != null && socket == failed) {
            socket = null;
            try { failed.abort(); } catch (RuntimeException ignored) {}
        }
        sessionId = "";
        outgoing.clear();
        setSharedConsoles("[]", -1, 0L, "", "", 0, false, false, false, 0, 0);
        setStatus("invalid_response");
    }

    private synchronized void onConnectionLost(long id, WebSocket failed) {
        if (id != generation || closed) return;
        if (failed != null && socket == failed) {
            socket = null;
            try { failed.abort(); } catch (RuntimeException ignored) {}
        }
        sessionId = "";
        outgoing.clear();
        setSharedConsoles("[]", -1, 0L, "", "", 0, false, false, false, 0, 0);
        setStatus("connection_lost");
        scheduleReconnect(id);
    }

    private synchronized void scheduleReconnect(long id) {
        if (closed || !autoReconnect || id != generation) return;
        if (reconnectTask != null && !reconnectTask.isDone()) return;
        long delay = reconnectDelayMs;
        reconnectDelayMs = Math.min(RECONNECT_MAX_MS, Math.round(reconnectDelayMs * 1.5));
        reconnectTask = worker.schedule(() -> {
            synchronized (ConsoleConnection.this) {
                if (closed || !autoReconnect || id != generation) return;
                if (status.equals("connected") || status.equals("connecting") || status.equals("authenticating")) return;
                connectInternal(endpoint);
            }
        }, delay, TimeUnit.MILLISECONDS);
    }

    private void cancelReconnect() {
        if (reconnectTask != null) {
            reconnectTask.cancel(false);
            reconnectTask = null;
        }
    }

    private synchronized void abortSocket(String nextStatus, boolean clearSnap) {
        generation++;
        var current = socket;
        socket = null;
        sessionId = "";
        if (current != null) current.abort();
        outgoing.clear();
        for (var queue : instanceResults.values()) {
            queue.clear();
        }
        if (clearSnap) {
            snapshot.set(ConsoleViewSnapshot.from(snapshot.get(), "{}", new JsonObject()));
            setSharedConsoles("[]", -1, 0L, "", "", 0, false, false, false, 0, 0);
        }
        setStatus(nextStatus);
    }

    public synchronized void disconnect() {
        autoReconnect = false;
        cancelReconnect();
        abortSocket("disconnected", true);
    }

    @Override
    public void close() {
        closed = true;
        autoReconnect = false;
        cancelReconnect();
        abortSocket("disconnected", true);
        instanceResults.clear();
        worker.shutdownNow();
        client.shutdownNow();
    }

    private void routeResult(JsonObject json, String value) {
        int target = -1;
        if (json.has("requestId") && !json.get("requestId").isJsonNull()) {
            String rid = json.get("requestId").getAsString();
            int colon = rid.indexOf(':');
            if (colon > 0) {
                try {
                    target = Integer.parseInt(rid.substring(0, colon));
                } catch (NumberFormatException ignored) {}
            }
        }
        if (target == 0) {
            if (json.has("ok") && json.get("ok").isJsonPrimitive() && !json.get("ok").getAsBoolean()) {
                LOGGER.warn("Shared console command rejected: {}", value);
            }
            return;
        }
        if (target > 0) {
            var queue = instanceResults.get(target);
            if (queue != null) offerBounded(queue, value);
            return;
        }
        for (var queue : instanceResults.values()) {
            offerBounded(queue, value);
        }
    }

    private static void offerBounded(ArrayBlockingQueue<String> queue, String value) {
        if (!queue.offer(value)) {
            queue.poll();
            queue.offer(value);
        }
    }

    private final class Listener implements WebSocket.Listener {
        private final long id;
        private final StringBuilder message = new StringBuilder();

        private Listener(long id) {
            this.id = id;
        }

        @Override
        public void onOpen(WebSocket webSocket) {
            synchronized (ConsoleConnection.this) {
                if (id != generation || closed) { webSocket.abort(); return; }
                socket = webSocket;
                long now = System.currentTimeMillis();
                lastReceived = now;
                lastPing = now;
                reconnectDelayMs = RECONNECT_INITIAL_MS;
                setStatus("authenticating");
                var authMsg = new JsonObject();
                authMsg.addProperty("op", "auth");
                authMsg.addProperty("token", authKey);
                try {
                    sent = webSocket.sendText(authMsg.toString(), true);
                    sent.exceptionally(error -> {
                        onConnectionLost(id, webSocket);
                        return null;
                    });
                } catch (RuntimeException exception) {
                    onConnectionLost(id, webSocket);
                    return;
                }
            }
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onPing(WebSocket webSocket, ByteBuffer payload) {
            if (id == generation) lastReceived = System.currentTimeMillis();
            return WebSocket.Listener.super.onPing(webSocket, payload);
        }

        @Override
        public CompletionStage<?> onPong(WebSocket webSocket, ByteBuffer payload) {
            if (id == generation) lastReceived = System.currentTimeMillis();
            webSocket.request(1);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence text, boolean last) {
            if (id != generation) return CompletableFuture.completedFuture(null);
            lastReceived = System.currentTimeMillis();
            if (message.length() + text.length() > 4 * 1024 * 1024) {
                onInvalidResponse(id, webSocket);
                return CompletableFuture.completedFuture(null);
            }
            message.append(text);
            if (last) {
                String value = message.toString();
                message.setLength(0);
                try {
                    var json = JsonParser.parseString(value).getAsJsonObject();
                    switch (json.get("type").getAsString()) {
                        case "authenticated" -> {
                            String verifiedEp;
                            String verifiedKey;
                            synchronized (ConsoleConnection.this) {
                                if (id != generation || closed) return CompletableFuture.completedFuture(null);
                                if (json.has("sessionId") && json.get("sessionId").isJsonPrimitive()) {
                                    sessionId = json.get("sessionId").getAsString();
                                }
                                reconnectDelayMs = RECONNECT_INITIAL_MS;
                                setStatus("connected");
                                verifiedEp = endpoint;
                                verifiedKey = authKey;
                            }
                            BiConsumer<String, String> cb = onAuthenticated;
                            if (cb != null && !verifiedKey.isBlank()) {
                                cb.accept(verifiedEp, verifiedKey);
                            }
                        }
                        case "auth_failed" -> {
                            onAuthFailed(id, webSocket);
                            return CompletableFuture.completedFuture(null);
                        }
                        case "state" -> {
                            if (json.has("sharedVersion") && json.has("sharedConsoles")
                                    && json.get("sharedVersion").isJsonPrimitive()
                                    && json.get("sharedConsoles").isJsonArray()) {
                                long sv = json.get("sharedVersion").getAsLong();
                                long sAt = json.has("sharedSavedAt") && json.get("sharedSavedAt").isJsonPrimitive()
                                        ? json.get("sharedSavedAt").getAsLong() : 0L;
                                String sBy = json.has("sharedSavedBy") && json.get("sharedSavedBy").isJsonPrimitive()
                                        ? json.get("sharedSavedBy").getAsString() : "";
                                boolean hasSessionOrder = json.has("sharedLeaderSession") && json.get("sharedLeaderSession").isJsonPrimitive();
                                String leader = hasSessionOrder ? json.get("sharedLeaderSession").getAsString() : "";
                                int sCount = json.has("sharedSessionCount") && json.get("sharedSessionCount").isJsonPrimitive()
                                        ? json.get("sharedSessionCount").getAsInt() : 0;
                                var arr = json.getAsJsonArray("sharedConsoles");
                                int remCount = 0;
                                for (var el : arr) {
                                    if (!el.isJsonObject()) continue;
                                    var obj = el.getAsJsonObject();
                                    if (!obj.has("remembered") || (obj.get("remembered").isJsonPrimitive() && obj.get("remembered").getAsBoolean())) {
                                        remCount++;
                                    }
                                }
                                if (sv != serverSharedVersion || sAt != sharedSavedAt || !leader.equals(sharedLeaderSession)
                                        || sCount != sharedSessionCount || hasSessionOrder != serverSupportsSessionOrder
                                        || !hasReceivedState || !serverSupportsShared) {
                                    setSharedConsoles(arr.toString(), sv, sAt, sBy, leader, sCount, hasSessionOrder, true, true, arr.size(), remCount);
                                }
                            } else if (!hasReceivedState || serverSupportsShared) {
                                setSharedConsoles("[]", 0L, 0L, "", "", 0, false, true, false, 0, 0);
                            }
                            publishSnapshot(id, value, json);
                        }
                        case "result" -> routeResult(json, value);
                        default -> {}
                    }
                } catch (RuntimeException exception) {
                    onInvalidResponse(id, webSocket);
                    return CompletableFuture.completedFuture(null);
                }
            }
            webSocket.request(1);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int code, String reason) {
            if (code == 4001 || "auth_failed".equals(reason)) {
                onAuthFailed(id, webSocket);
            } else {
                onConnectionLost(id, webSocket);
            }
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            onConnectionLost(id, webSocket);
        }
    }
}

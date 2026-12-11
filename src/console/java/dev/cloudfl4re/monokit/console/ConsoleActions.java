package dev.cloudfl4re.monokit.console;

import static dev.cloudfl4re.monokit.console.ConsoleJson.*;

import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

final class ConsoleActions {
    private record Request(long timestamp, String label, boolean autoBind) {}
    private record Pending(String stage, List<String> ids, JsonObject patch) {}

    private final ConsoleConnection connection;
    private final int instance;
    private final BiConsumer<String, Boolean> notice;
    private final Map<String, Request> requests = new HashMap<>();
    private final Map<String, Pending> edits = new LinkedHashMap<>();
    private long flushAt;
    private JsonObject delay;
    private long delayAt;
    private String heldStage = "";
    private List<String> held = List.of();
    private String confirmation = "";
    private long confirmUntil;
    private long nextTimeoutCheck;

    ConsoleActions(ConsoleConnection connection, int instance, BiConsumer<String, Boolean> notice) {
        this.connection = connection;
        this.instance = instance;
        this.notice = notice;
    }

    void send(String operation, JsonObject data) { send(operation, data, "", false); }

    void send(String operation, JsonObject data, String label, boolean autoBind) {
        if (!"connected".equals(connection.status())) { notice.accept("未连接", true); return; }
        String id = connection.sendFor(instance, operation, data.toString());
        if (id.isEmpty()) { notice.accept("发送队列已满，稍后再试", true); return; }
        requests.put(id, new Request(System.currentTimeMillis(), label, autoBind));
    }

    void patch(String operation, String stage, List<String> ids, JsonObject patch, boolean immediate) {
        if (ids.isEmpty()) return;
        var pending = edits.get(operation);
        if (pending != null && (!pending.stage.equals(stage) || !pending.ids.equals(ids))) {
            flush();
            pending = null;
        }
        if (pending == null) {
            pending = new Pending(stage, List.copyOf(ids), new JsonObject());
            edits.put(operation, pending);
        }
        for (var entry : patch.entrySet()) {
            if ("effect".equals(entry.getKey()) && entry.getValue() instanceof JsonObject effect) {
                var merged = child(pending.patch, "effect");
                effect.entrySet().forEach(e -> merged.add(e.getKey(), e.getValue()));
                pending.patch.add("effect", merged);
            } else pending.patch.add(entry.getKey(), entry.getValue());
        }
        if (flushAt == 0) flushAt = System.currentTimeMillis() + 60;
        if (immediate) flush();
    }

    void groupDelay(String stage, String kind, int ticks) {
        delay = object("stageId", stage, "kind", kind, "ticks", ticks);
        if (delayAt == 0) delayAt = System.currentTimeMillis() + 80;
    }

    private void flushDelay() {
        if (delay != null) send("controller.groupDelay", delay);
        delay = null;
        delayAt = 0;
    }

    void flush() {
        edits.forEach((operation, pending) -> send(operation,
                object("stageId", pending.stage, "ids", pending.ids, "patch", pending.patch)));
        edits.clear();
        flushAt = 0;
        flushDelay();
    }

    void tick(long now, java.util.function.Consumer<String> bindStage, Runnable rejection) {
        if (flushAt != 0 && now >= flushAt) flush();
        if (delayAt != 0 && now >= delayAt) flushDelay();
        for (int i = 0; i < 32 && connection.hasResultsFor(instance); i++) {
            String raw = connection.pollFor(instance);
            if (raw.isEmpty()) break;
            var response = parse(raw);
            var request = requests.remove(str(response, "requestId"));
            if (!bool(response, "ok")) {
                notice.accept(str(response, "message", "操作失败"), true);
                rejection.run();
                continue;
            }
            String stage = str(response, "stageId");
            if (request != null && request.autoBind && !stage.isEmpty()) bindStage.accept(stage);
            String message = str(response, "message", request == null ? "" : request.label);
            if (!message.isEmpty()) notice.accept(message, false);
        }
        if (now >= nextTimeoutCheck) {
            nextTimeoutCheck = now + 500;
            if (requests.values().removeIf(request -> now - request.timestamp > 8000)) notice.accept("服务端无响应", true);
        }
    }

    boolean editing() { return !edits.isEmpty(); }
    boolean holding() { return !held.isEmpty(); }

    double pendingDelay(double current) { return delay == null ? current : num(delay, "ticks", current); }

    double pendingValue(String op, String fixture, String key, double current) {
        var pending = edits.get(op);
        if (pending == null || !pending.ids.contains(fixture)) return current;
        return key.startsWith("effect.") ? num(child(pending.patch, "effect"), key.substring(7), current)
                : num(pending.patch, key, current);
    }

    void hold(String stage, List<String> ids) {
        release();
        if (ids.isEmpty() || stage.isEmpty()) return;
        heldStage = stage;
        held = List.copyOf(ids);
        send("fixture.holdStrobe", object("stageId", stage, "ids", held, "on", true));
    }

    void release() {
        if (holding() && "connected".equals(connection.status())) {
            send("fixture.holdStrobe", object("stageId", heldStage, "ids", held, "on", false));
        }
        held = List.of();
    }

    void confirm(String key, String message, Runnable action) {
        long now = System.currentTimeMillis();
        if (key.equals(confirmation) && now <= confirmUntil) {
            confirmation = "";
            action.run();
        } else {
            confirmation = key;
            confirmUntil = now + 3000;
            notice.accept(message, true);
        }
    }

    void clear() {
        release();
        requests.clear();
        edits.clear();
        confirmation = "";
        delay = null;
        flushAt = delayAt = 0;
    }
}

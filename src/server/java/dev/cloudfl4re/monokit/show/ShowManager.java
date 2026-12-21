package dev.cloudfl4re.monokit.show;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.cloudfl4re.monokit.service.FixtureManager;
import dev.cloudfl4re.monokit.service.PyroBridgeClient;
import dev.cloudfl4re.monokit.service.SceneManager;
import dev.cloudfl4re.monokit.service.StageManager;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public final class ShowManager implements AutoCloseable {
    private final ShowLibrary library;
    private final FixtureManager fixtures;
    private final StageManager stages;
    private final SceneManager scenes;
    private final PyroBridgeClient pyroBridge;
    private final Map<String, StagePlayback> players = new HashMap<>();

    public ShowManager(ShowLibrary library, FixtureManager fixtures, StageManager stages, SceneManager scenes) {
        this(library, fixtures, stages, scenes, null);
    }

    public ShowManager(ShowLibrary library, FixtureManager fixtures, StageManager stages, SceneManager scenes,
                       PyroBridgeClient pyroBridge) {
        this.library = library;
        this.fixtures = fixtures;
        this.stages = stages;
        this.scenes = scenes;
        this.pyroBridge = pyroBridge;
    }

    public Collection<StageShow> all() { return library.all(); }

    public void request(String session, String op, JsonObject data, Consumer<String> reply) {
        String stage = data.get("stageId").getAsString();
        String id = data.get("id").getAsString();
        if (!id.matches("[a-zA-Z0-9_-]{1,128}")) throw new IllegalArgumentException("invalid");
        var key = new StageShow.Key(stage, id);
        if (op.equals("show.upload") || op.equals("show.delete")) {
            stages.require(stage);
            if (active(key) != null) throw new IllegalArgumentException("show_active");
            if (op.equals("show.delete")) library.delete(key, reply);
            else library.upload(session, key, data, () -> new ShowLibrary.StageTargets(
                    fixtures.inStage(stage).stream().map(f -> f.id).collect(Collectors.toUnmodifiableSet()),
                    scenes.ids(stage), pyroIds(stage)), reply);
            return;
        }
        Integer value = switch (op) {
            case "show.nudge" -> data.get("deltaMs").getAsBigDecimal().intValueExact();
            case "show.seek", "show.play" -> data.has("timeMs") ? Integer.valueOf(data.get("timeMs").getAsBigDecimal().intValueExact()) : null;
            default -> null;
        };
        control(key, op.substring(5), value);
        reply.accept(null);
    }

    private Set<UUID> pyroIds(String stage) {
        if (pyroBridge == null || !pyroBridge.available()) return Set.of();
        return pyroBridge.deviceIdsInStage(stage).stream().map(UUID::fromString).collect(Collectors.toUnmodifiableSet());
    }

    public void control(StageShow.Key key, String action, Integer value) {
        stages.require(key.stageId());
        if ((action.equals("seek") || action.equals("nudge")) && value == null) throw new IllegalArgumentException("invalid");
        var player = active(key);
        if (action.equals("stop")) {
            if (player == null) throw new IllegalArgumentException("show_idle");
            stop(key.stageId());
            return;
        }
        if (player == null) {
            if (action.equals("seek") && players.containsKey(key.stageId())) throw new IllegalArgumentException("show_idle");
            if (!action.equals("play") && !action.equals("seek")) throw new IllegalArgumentException("show_idle");
            player = new StagePlayback(library.require(key), fixtures, scenes, pyroBridge);
            stop(key.stageId());
            players.put(key.stageId(), player);
        }
        player.control(action, value);
    }

    private StagePlayback active(StageShow.Key key) {
        var player = players.get(key.stageId());
        return player != null && player.show().key().equals(key) ? player : null;
    }

    public void removeStage(String stageId) {
        stop(stageId);
        library.removeStage(stageId);
    }

    private void stop(String stageId) {
        var player = players.remove(stageId);
        if (player != null) player.stop();
    }

    public void tick() {
        long now = System.nanoTime();
        library.tick(now);
        for (var player : players.values()) player.tick(now);
    }

    public JsonArray snapshot() {
        var result = new JsonArray();
        for (var show : library.all()) {
            if (!stages.exists(show.key().stageId())) continue;
            var player = active(show.key());
            var item = new JsonObject();
            item.addProperty("stageId", show.key().stageId());
            item.addProperty("id", show.key().id());
            item.addProperty("name", show.name());
            item.addProperty("durationMs", show.durationMs());
            item.addProperty("status", player == null ? "stopped" : player.status());
            item.addProperty("timeMs", player == null ? 0 : player.timeMs());
            result.add(item);
        }
        return result;
    }

    public void disconnect(String session) { library.disconnect(session); }

    @Override public void close() {
        players.values().forEach(StagePlayback::stop);
        players.clear();
        library.close();
    }
}

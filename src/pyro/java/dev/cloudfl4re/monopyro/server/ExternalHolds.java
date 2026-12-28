package dev.cloudfl4re.monopyro.server;

import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.Settings;
import dev.cloudfl4re.monopyro.block.DeviceEntity;
import dev.cloudfl4re.monopyro.net.Shot;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;

final class ExternalHolds {
    private record HeldShot(String stageId, Settings settings, long seed) {
        Settings aimedAt(DeviceEntity device) {
            var pose = device.settings();
            return settings.withPose(pose.mount(), pose.yaw(), pose.tilt());
        }
    }

    private final Stage stage;
    private final ServerLevel level;
    private final Map<String, Map<UUID, HeldShot>> liveHolds = new LinkedHashMap<>();
    private final Map<String, Map<UUID, HeldShot>> showHolds = new LinkedHashMap<>();
    private final Map<UUID, HeldShot> mortars = new LinkedHashMap<>();
    private final Map<UUID, Long> lastFire = new HashMap<>();

    ExternalHolds(Stage stage, ServerLevel level) {
        this.stage = stage;
        this.level = level;
    }

    boolean holding(DeviceEntity device) {
        var show = showHolds.get(device.stageId());
        if (show != null && show.containsKey(device.id())) return true;
        for (var session : liveHolds.values()) {
            if (session.containsKey(device.id())) return true;
        }
        return false;
    }

    private void hold(Map<UUID, HeldShot> holds, DeviceEntity device, Settings settings) {
        var previous = holds.get(device.id());
        if (previous != null && previous.settings().equals(settings)) return;
        long seed = previous == null ? level.random.nextLong() : previous.seed();
        holds.put(device.id(), new HeldShot(device.stageId(), settings, seed));
        stage.jetsChanged();
    }

    void live(String sessionId, DeviceEntity device, boolean active, Settings settings) {
        if (active) {
            hold(liveHolds.computeIfAbsent(sessionId, ignored -> new LinkedHashMap<>()), device, settings);
        } else {
            var session = liveHolds.get(sessionId);
            if (session == null) return;
            if (session.remove(device.id()) != null) stage.jetsChanged();
            if (session.isEmpty()) liveHolds.remove(sessionId);
        }
    }

    void clearLive(String sessionId) {
        if (liveHolds.remove(sessionId) != null) stage.jetsChanged();
    }

    void stopLive(String stageId) {
        for (var session : liveHolds.values()) {
            if (session.values().removeIf(held -> held.stageId().equals(stageId))) stage.jetsChanged();
        }
        liveHolds.values().removeIf(Map::isEmpty);
    }

    void show(String stageId, Map<DeviceEntity, Settings> activeHolds) {
        if (activeHolds.isEmpty()) {
            if (showHolds.remove(stageId) != null) stage.jetsChanged();
            return;
        }
        var show = showHolds.computeIfAbsent(stageId, ignored -> new LinkedHashMap<>());
        if (show.keySet().removeIf(id -> !activeHolds.containsKey(stage.device(id)))) stage.jetsChanged();
        activeHolds.forEach((device, settings) -> hold(show, device, settings));
    }

    void release(UUID id) {
        for (var session : liveHolds.values()) session.remove(id);
        liveHolds.values().removeIf(Map::isEmpty);
        for (var show : showHolds.values()) show.remove(id);
        showHolds.values().removeIf(Map::isEmpty);
        mortars.remove(id);
        lastFire.remove(id);
    }

    void merge(Map<UUID, Shot> jets) {
        mortars.clear();
        for (var show : showHolds.values()) merge(show, jets);
        for (var session : liveHolds.values()) merge(session, jets);
        lastFire.keySet().retainAll(mortars.keySet());
    }

    private void merge(Map<UUID, HeldShot> holds, Map<UUID, Shot> jets) {
        holds.forEach((id, held) -> {
            var device = stage.device(id);
            if (device == null || device.isRemoved() || !device.stageId().equals(held.stageId())) return;
            if (device.kind() == DeviceKind.FIREWORK) mortars.put(id, held);
            else jets.put(id, device.shot(held.aimedAt(device), held.seed()));
        });
    }

    void fireworks() {
        long now = level.getGameTime();
        mortars.forEach((id, held) -> {
            int repeat = stage.channels().timing(held.stageId(), DeviceKind.FIREWORK).repeatTicks();
            Long last = lastFire.get(id);
            if (last != null && now - last < repeat) return;
            var device = stage.device(id);
            stage.cues().queue(device, held.aimedAt(device));
            lastFire.put(id, now);
        });
    }
}

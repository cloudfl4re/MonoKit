package dev.cloudfl4re.monopyro.bridge;

import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.ShowMode;
import dev.cloudfl4re.monopyro.server.Performance;
import dev.cloudfl4re.monopyro.server.Stage;
import dev.cloudfl4re.monopyro.server.StageRegistry;
import dev.cloudfl4re.monopyro.server.Stages;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class BridgeChannels {
    private static final Set<String> OPERATIONS = Set.of("stop_all", "stop", "fire", "loop", "start");

    private BridgeChannels() {}

    static Map<String, Map<String, Map<String, Object>>> snapshot() {
        var result = new LinkedHashMap<String, Map<String, Map<String, Object>>>();
        var dimensions = Stages.allActive();
        for (var info : StageRegistry.of(Stages.server()).all()) {
            String id = info.id().toString();
            var channels = new LinkedHashMap<String, Map<String, Object>>();
            for (var kind : DeviceKind.values()) channels.put(kind.id, snapshot(dimensions, id, kind));
            result.put(id, channels);
        }
        return result;
    }

    private static Map<String, Object> snapshot(List<Stage> dimensions, String id, DeviceKind kind) {
        var state = Performance.state(dimensions, id, kind);
        var timing = state.timing();
        return Map.of("mode", state.mode().name().toLowerCase(Locale.ROOT), "loop", state.loop(),
                "step", state.step(), "steps", state.count(), "timing", Map.of(
                        "speed", timing.halfStepsPerSecond(), "gap", timing.gapTicks(), "repeat", timing.repeatTicks()));
    }

    private static DeviceKind kind(String name) {
        for (var kind : DeviceKind.values()) {
            if (kind.id.equalsIgnoreCase(name) || kind.name().equalsIgnoreCase(name)) return kind;
        }
        return null;
    }

    static String perform(String stageId, String name, String op, String mode, boolean enabled) {
        if (op == null || !OPERATIONS.contains(op) || !StageRegistry.of(Stages.server()).exists(stageId)) return "invalid";
        var kind = kind(name);
        if (kind == null && !op.equals("stop_all")) return "invalid";
        ShowMode requested = null;
        if (op.equals("start")) {
            if (mode == null) return "invalid";
            try {
                requested = ShowMode.valueOf(mode.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException invalid) {
                return "invalid";
            }
            if (requested == ShowMode.IDLE) return "invalid";
        }
        return Performance.perform(stageId, kind, op, requested, enabled) ? null : "empty";
    }

    static String setTiming(String stageId, String name, String op, int value) {
        var kind = kind(name);
        if (kind == null || op == null || !StageRegistry.of(Stages.server()).exists(stageId)) return "invalid";
        try {
            Performance.timing(stageId, kind, op, value);
            return null;
        } catch (IllegalArgumentException invalid) {
            return "invalid";
        }
    }
}

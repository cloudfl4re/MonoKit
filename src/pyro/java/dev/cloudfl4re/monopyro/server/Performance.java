package dev.cloudfl4re.monopyro.server;

import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.ShowMode;
import dev.cloudfl4re.monopyro.api.ShowState;
import java.util.List;
import net.minecraft.nbt.CompoundTag;

public final class Performance {
    private Performance() {}

    public static ShowState state(List<Stage> dimensions, String stageId, DeviceKind kind) {
        ShowState state = ShowState.IDLE;
        for (var stage : dimensions) {
            var local = stage.channels().state(stageId, kind);
            if (state.mode() == ShowMode.IDLE && (!state.loop() || local.mode() != ShowMode.IDLE)
                    || local.count() > state.count()) state = local;
        }
        return state;
    }

    static CompoundTag snapshot(List<Stage> dimensions, String stageId, DeviceKind kind) {
        var tag = state(dimensions, stageId, kind).message(kind);
        tag.putString("stageId", stageId);
        return tag;
    }

    static void broadcast(List<Stage> dimensions, String stageId, DeviceKind kind) {
        var tag = snapshot(dimensions, stageId, kind);
        for (var stage : dimensions) stage.desks().broadcast(tag);
    }

    static void handle(String stageId, String action, CompoundTag request) {
        String op = request.getString("op");
        if (action.equals("timing")) {
            timing(stageId, DeviceKind.valueOf(request.getString("kind")), op, request.getInt("value"));
            return;
        }
        DeviceKind kind = op.equals("stop_all") ? null : DeviceKind.valueOf(request.getString("kind"));
        ShowMode mode = op.equals("start") ? ShowMode.valueOf(request.getString("mode")) : null;
        if (!perform(stageId, kind, op, mode, request.getBoolean("enabled"))) throw new StageError("empty");
    }

    public static boolean perform(String stageId, DeviceKind kind, String op, ShowMode mode, boolean enabled) {
        var dimensions = Stages.allActive();
        boolean handled = false;
        for (var stage : dimensions) {
            handled |= stage.channels().perform(stageId, kind, op, mode, enabled);
        }
        if (!handled) return false;
        if (op.equals("stop_all")) {
            for (var type : DeviceKind.values()) broadcast(dimensions, stageId, type);
        } else broadcast(dimensions, stageId, kind);
        return true;
    }

    public static void timing(String stageId, DeviceKind kind, String op, int value) {
        var dimensions = Stages.allActive();
        if (dimensions.isEmpty()) throw new IllegalArgumentException();
        dimensions.getFirst().channels().timing(stageId, kind, op, value);
        broadcast(dimensions, stageId, kind);
    }
}

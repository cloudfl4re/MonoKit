package dev.cloudfl4re.monopyro.server;

import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.Settings;
import dev.cloudfl4re.monopyro.api.ShowMode;
import dev.cloudfl4re.monopyro.api.ShowState;
import dev.cloudfl4re.monopyro.api.ShowTiming;
import dev.cloudfl4re.monopyro.block.DeviceEntity;
import dev.cloudfl4re.monopyro.net.Shot;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;

public final class StageChannels {
    private final Stage stage;
    private final ServerLevel level;
    private final StageData data;
    private final Map<String, EnumMap<DeviceKind, ShowChannel>> stageChannels = new LinkedHashMap<>();
    private final ExternalHolds holds;

    StageChannels(Stage stage, ServerLevel level) {
        this.stage = stage;
        this.level = level;
        data = StageData.shared(level);
        holds = new ExternalHolds(stage, level);
    }

    ShowTiming timing(String stageId, DeviceKind kind) {
        var timings = data.stageTiming.get(stageId);
        return timings == null ? ShowTiming.DEFAULT : timings.getOrDefault(kind, ShowTiming.DEFAULT);
    }

    private ShowChannel find(String stageId, DeviceKind kind) {
        var channels = stageChannels.get(stageId);
        return channels == null ? null : channels.get(kind);
    }

    ShowChannel channel(DeviceEntity device) {
        return find(device.stageId(), device.kind());
    }

    public ShowState state(String stageId, DeviceKind kind) {
        var channel = find(stageId, kind);
        return channel == null ? new ShowState(ShowMode.IDLE, false, 0, 0, timing(stageId, kind)) : channel.state();
    }

    public void timing(String stageId, DeviceKind kind, String op, int value) {
        StageRegistry.of(level.getServer()).requireStage(stageId);
        if (op.equals("repeat") && kind != DeviceKind.FIREWORK) throw new IllegalArgumentException();
        var next = timing(stageId, kind).change(op, value);
        data.stageTiming.computeIfAbsent(stageId, ignored -> new EnumMap<>(DeviceKind.class)).put(kind, next);
        data.setDirty();
    }

    public boolean perform(String stageId, DeviceKind kind, String op, ShowMode mode, boolean enabled) {
        StageRegistry.of(level.getServer()).requireStage(stageId);
        if (op.equals("stop_all")) {
            var channels = stageChannels.get(stageId);
            if (channels != null) channels.values().forEach(ShowChannel::stop);
            holds.stopLive(stageId);
            return true;
        }
        var channels = stageChannels.computeIfAbsent(stageId, ignored -> new EnumMap<>(DeviceKind.class));
        var channel = channels.computeIfAbsent(kind, key -> new ShowChannel(key, stage, stageId));
        return channel.perform(level, op, mode, enabled);
    }

    public void live(String sessionId, DeviceEntity device, boolean active, Settings settings) {
        holds.live(sessionId, device, active, settings);
    }

    public void clearLive(String sessionId) {
        holds.clearLive(sessionId);
    }

    public void show(String stageId, Map<DeviceEntity, Settings> activeHolds) {
        holds.show(stageId, activeHolds);
    }

    void delete(String stageId) {
        var channels = stageChannels.remove(stageId);
        if (channels != null) channels.values().forEach(ShowChannel::stop);
        holds.stopLive(stageId);
        holds.show(stageId, Map.of());
    }

    void release(DeviceEntity device) {
        var channel = channel(device);
        if (channel != null) channel.release(device.id());
        holds.release(device.id());
    }

    boolean holding(DeviceEntity device) {
        var channel = channel(device);
        return (channel != null && channel.holding(device)) || holds.holding(device);
    }

    void tick(boolean inventoryChanged) {
        long now = level.getGameTime();
        for (var entry : stageChannels.entrySet()) {
            for (var channel : entry.getValue().entrySet()) {
                if (channel.getValue().tick(now, inventoryChanged)) {
                    Performance.broadcast(Stages.allActive(), entry.getKey(), channel.getKey());
                }
            }
        }
    }

    void unloaded() {
        var remaining = Stages.allActive();
        stageChannels.forEach((id, channels) -> channels.forEach((kind, channel) -> {
            var state = channel.state();
            if (state.mode() != ShowMode.IDLE || state.loop()) Performance.broadcast(remaining, id, kind);
        }));
    }

    void merge(Map<UUID, Shot> jets) {
        holds.merge(jets);
    }

    void fireworkHolds() {
        holds.fireworks();
    }
}

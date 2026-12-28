package dev.cloudfl4re.monopyro.server;

import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.ShowMode;
import dev.cloudfl4re.monopyro.api.ShowState;
import dev.cloudfl4re.monopyro.api.ShowTiming;
import dev.cloudfl4re.monopyro.block.DeviceEntity;
import dev.cloudfl4re.monopyro.net.Shot;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;

final class ShowChannel {
    private final DeviceKind kind;
    private final Stage stage;
    private final String stageId;
    private ShowMode mode = ShowMode.IDLE;
    private boolean loop;
    private List<List<UUID>> rows = List.of();
    private int step;
    private double next;
    private long seed;

    ShowChannel(DeviceKind kind, Stage stage, String stageId) {
        this.kind = kind;
        this.stage = stage;
        this.stageId = stageId;
    }

    private ShowTiming timing() {
        return stage.channels().timing(stageId, kind);
    }

    ShowState state() {
        return new ShowState(mode, loop, step, rows.size(), timing());
    }

    boolean sustained() {
        return mode == ShowMode.HOLD && kind != DeviceKind.FIREWORK;
    }

    boolean holding(DeviceEntity device) {
        return mode == ShowMode.HOLD && matches(device);
    }

    Shot jet(DeviceEntity device) {
        return device.shot(device.settings(), seed ^ device.id().getLeastSignificantBits());
    }

    private void loop(boolean enabled) {
        loop = enabled;
        if (!loop && mode.flow() && step >= rows.size()) stop();
    }

    void stop() {
        if (sustained()) stage.jetsChanged();
        mode = ShowMode.IDLE;
        rows = List.of();
        step = 0;
    }

    boolean perform(ServerLevel level, String op, ShowMode requested, boolean enabled) {
        switch (op) {
            case "loop" -> loop(enabled);
            case "stop" -> stop();
            case "fire", "start" -> {
                boolean start = op.equals("start");
                if (start && (requested == null || requested == ShowMode.IDLE)) throw new StageError("invalid");
                var devices = targets();
                if (devices.isEmpty()) return false;
                stop();
                if (start) {
                    mode = requested;
                    seed = level.random.nextLong();
                    next = level.getGameTime();
                    if (mode.flow()) rows = FlowOrder.steps(devices, mode);
                    if (sustained()) stage.jetsChanged();
                } else fire(devices);
            }
            default -> throw new StageError("invalid");
        }
        return true;
    }

    void release(UUID id) {
        for (var row : rows) row.remove(id);
    }

    boolean tick(long now, boolean inventoryChanged) {
        if (mode == ShowMode.IDLE) return false;
        if (inventoryChanged && stage.devices().stream().noneMatch(this::matches)) {
            stop();
            return true;
        }
        if (sustained() || now < Math.round(next)) return false;
        var timing = timing();
        if (mode == ShowMode.HOLD) {
            fire(targets());
            next = now + timing.repeatTicks();
            return false;
        }
        if (step == rows.size()) {
            if (!loop) {
                stop();
                return true;
            }
            rows = FlowOrder.steps(targets(), mode);
            step = 0;
            if (rows.isEmpty()) {
                stop();
                return true;
            }
        }
        for (UUID id : rows.get(step++)) {
            var device = stage.device(id);
            if (device != null && matches(device)) stage.cues().queue(device, device.settings());
        }
        if (step < rows.size()) next += timing.ticksPerStep();
        else next = now + (loop ? timing.gapTicks() : 1);
        return true;
    }

    private void fire(List<DeviceEntity> devices) {
        for (var device : devices) stage.cues().queue(device, device.settings());
    }

    private List<DeviceEntity> targets() {
        return stage.devices().stream().filter(this::matches).toList();
    }

    private boolean matches(DeviceEntity device) {
        return device.kind() == kind && !device.isRemoved() && stageId.equals(device.stageId());
    }
}

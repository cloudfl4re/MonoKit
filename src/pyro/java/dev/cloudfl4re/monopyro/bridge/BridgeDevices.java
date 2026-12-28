package dev.cloudfl4re.monopyro.bridge;

import dev.cloudfl4re.monopyro.api.Parameter;
import dev.cloudfl4re.monopyro.api.Settings;
import dev.cloudfl4re.monopyro.block.DeviceBlock;
import dev.cloudfl4re.monopyro.block.DeviceEntity;
import dev.cloudfl4re.monopyro.server.Stage;
import dev.cloudfl4re.monopyro.server.StageError;
import dev.cloudfl4re.monopyro.server.StageRegistry;
import dev.cloudfl4re.monopyro.server.Stages;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.nbt.CompoundTag;

final class BridgeDevices {
    private BridgeDevices() {}

    private record Target(Stage stage, DeviceEntity device) {}

    interface Operation {
        void accept(Stage stage, DeviceEntity device, Settings settings);
    }

    static List<Map<String, Object>> snapshot() {
        var result = new ArrayList<Map<String, Object>>();
        for (var stage : Stages.allActive()) {
            for (var device : stage.devices()) {
                if (device.isRemoved()) continue;
                var row = new LinkedHashMap<String, Object>();
                row.put("id", device.id().toString());
                row.put("name", device.name());
                row.put("kind", device.kind().id);
                row.put("stageId", device.stageId());
                row.put("groups", stage.groups(device.id()));
                row.put("dimension", device.getLevel().dimension().location().toString());
                var pos = device.getBlockPos();
                row.put("x", pos.getX());
                row.put("y", pos.getY());
                row.put("z", pos.getZ());
                var devSettings = device.settings();
                row.put("mount", devSettings.mount().getSerializedName());
                row.put("facing", device.getBlockState().getValue(DeviceBlock.FACING).getSerializedName());
                row.put("yaw", (double) devSettings.yaw());
                row.put("tilt", (double) devSettings.tilt());
                row.put("loaded", true);
                row.put("active", stage.active(device));
                row.put("settings", settings(devSettings));
                result.add(row);
            }
        }
        return result;
    }

    private static Map<String, Object> settings(Settings settings) {
        var values = new LinkedHashMap<String, Object>();
        values.put("length", (double) settings.length());
        values.put("duration", settings.ticks() / 20.0);
        values.put("diameter", (double) settings.diameter());
        values.put("color", settings.value(Parameter.COLOR));
        values.put("shape", settings.shape().id());
        values.put("width", (double) settings.width());
        values.put("dissipation", settings.dissipationTicks() / 20.0);
        values.put("light", settings.light());
        values.put("density", settings.density());
        values.put("spread", (double) settings.spread());
        values.put("fall", settings.fallTicks() / 20.0);
        values.put("linger", settings.lingerTicks() / 20.0);
        return values;
    }

    static Set<String> ids(String stageId) {
        var result = new LinkedHashSet<String>();
        if (stageId == null || stageId.isBlank()) return result;
        for (var stage : Stages.allActive()) {
            for (var device : stage.devices()) {
                if (!device.isRemoved() && stageId.equals(device.stageId())) result.add(device.id().toString());
            }
        }
        return result;
    }

    private static Target find(List<Stage> dimensions, String id) {
        if (id == null) return null;
        UUID key;
        try {
            key = UUID.fromString(id);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
        for (var stage : dimensions) {
            var device = stage.device(key);
            if (device != null && !device.isRemoved()) return new Target(stage, device);
        }
        return null;
    }

    private static String withTargets(String stageId, List<String> ids, Function<List<Target>, String> operation) {
        if (ids == null || ids.isEmpty()) return "invalid";
        var dimensions = Stages.allActive();
        var targets = new ArrayList<Target>();
        for (String id : new LinkedHashSet<>(ids)) {
            var target = find(dimensions, id);
            if (target == null) return "not_found";
            String bound = target.device.stageId();
            if (bound.isEmpty()) return "fixture_unbound";
            if (!bound.equals(stageId)) return "stage_mismatch";
            targets.add(target);
        }
        if (!StageRegistry.of(Stages.server()).exists(stageId)) return "not_found";
        return operation.apply(targets);
    }

    private static boolean direction(String key) {
        return "yaw".equalsIgnoreCase(key) || "tilt".equalsIgnoreCase(key)
                || "mount".equalsIgnoreCase(key) || "facing".equalsIgnoreCase(key);
    }

    static boolean directionLocked(Map<String, String> patch) {
        return patch != null && patch.keySet().stream().anyMatch(BridgeDevices::direction);
    }

    private static CompoundTag parameters(Map<String, String> patch) {
        var changes = new CompoundTag();
        if (patch == null) return changes;
        patch.forEach((key, value) -> {
            if (direction(key)) return;
            if (key == null || value == null) throw new IllegalArgumentException();
            changes.putString(key, value);
        });
        return changes;
    }

    static String apply(String stageId, List<String> ids, Map<String, String> patch, Operation operation) {
        if (directionLocked(patch)) return "direction_locked";
        return withTargets(stageId, ids, targets -> {
            var prepared = new LinkedHashMap<Target, Settings>();
            try {
                var changes = parameters(patch);
                for (var target : targets) {
                    var device = target.device;
                    prepared.put(target, device.settings().patch(device.kind(), changes));
                }
            } catch (IllegalArgumentException invalid) {
                return "parameter";
            }
            prepared.forEach((target, settings) -> operation.accept(target.stage, target.device, settings));
            return null;
        });
    }

    static String rename(String stageId, String id, String name) {
        if (id == null || name == null) return "invalid";
        return withTargets(stageId, List.of(id), targets -> {
            var target = targets.getFirst();
            try {
                target.stage.rename(List.of(target.device), name);
                return null;
            } catch (StageError invalid) {
                return "invalid";
            }
        });
    }

    static String setGroup(String stageId, List<String> ids, String group) {
        if (group == null) return "invalid";
        return withTargets(stageId, ids, targets -> {
            var grouped = new LinkedHashMap<Stage, List<DeviceEntity>>();
            for (var target : targets) {
                grouped.computeIfAbsent(target.stage, ignored -> new ArrayList<>()).add(target.device);
            }
            if (grouped.keySet().stream().anyMatch(stage -> !stage.canAssignGroup(group))) return "invalid";
            grouped.forEach((stage, devices) -> stage.assignGroup(devices, group));
            return null;
        });
    }

    static void showFire(String stageId, List<String> ids, Map<String, String> patch) {
        if (ids == null || !StageRegistry.of(Stages.server()).exists(stageId)) return;
        var dimensions = Stages.allActive();
        for (String id : ids) {
            var target = find(dimensions, id);
            if (target == null || !stageId.equals(target.device.stageId())) continue;
            var shot = showSettings(target.device, patch);
            if (shot != null) target.stage.cues().queue(target.device, shot);
        }
    }

    static void showHolds(String stageId, Map<String, Map<String, String>> activeHolds) {
        if (!StageRegistry.of(Stages.server()).exists(stageId)) return;
        var dimensions = Stages.allActive();
        var byDimension = new LinkedHashMap<Stage, Map<DeviceEntity, Settings>>();
        for (var hold : activeHolds.entrySet()) {
            var target = find(dimensions, hold.getKey());
            if (target == null || !stageId.equals(target.device.stageId())) continue;
            var shot = showSettings(target.device, hold.getValue());
            if (shot != null) byDimension.computeIfAbsent(target.stage, ignored -> new LinkedHashMap<>()).put(target.device, shot);
        }
        for (var stage : dimensions) stage.channels().show(stageId, byDimension.getOrDefault(stage, Map.of()));
    }

    private static Settings showSettings(DeviceEntity device, Map<String, String> patch) {
        try {
            return device.settings().patch(device.kind(), parameters(patch));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
}

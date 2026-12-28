package dev.cloudfl4re.monopyro.server;

import dev.cloudfl4re.monopyro.api.StageInfo;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.server.MinecraftServer;

public final class StageRegistry {
    private static StageRegistry current = new StageRegistry();

    private StageData local;
    private boolean bridged;
    private Map<String, StageInfo> synced = new LinkedHashMap<>();
    private Function<Object[], Object[]> stageMutator;

    private StageRegistry() {}

    public static StageRegistry of(MinecraftServer server) {
        if (server != null && current.local == null) {
            var level = server.overworld();
            if (level == null) {
                var levels = server.getAllLevels().iterator();
                if (levels.hasNext()) level = levels.next();
            }
            if (level != null) current.local = StageData.shared(level);
        }
        return current;
    }

    static void clear() {
        current = new StageRegistry();
    }

    private Map<String, StageInfo> directory() {
        return bridged || local == null ? synced : local.stages;
    }

    public Collection<StageInfo> all() {
        return List.copyOf(directory().values());
    }

    public StageInfo byId(String id) {
        return directory().get(id);
    }

    public StageInfo findByNameOrId(String query) {
        if (query == null) return null;
        String key = query.strip();
        var exact = byId(key.toLowerCase(Locale.ROOT));
        if (exact != null) return exact;
        for (var stage : directory().values()) {
            if (stage.name().equalsIgnoreCase(key)) return stage;
        }
        return null;
    }

    public boolean exists(String id) {
        return byId(id) != null;
    }

    public StageInfo requireStage(String id) {
        var stage = byId(id);
        if (stage == null) throw new StageError("stage_required");
        return stage;
    }

    public void registerStageMutator(Function<Object[], Object[]> mutator) {
        stageMutator = mutator;
    }

    private static StageInfo fromRow(Object[] row) {
        return new StageInfo(UUID.fromString((String) row[0]), (String) row[1], (Long) row[2]);
    }

    public void syncStages(List<Object[]> stages) {
        if (stages.size() > StageInfo.LIMIT) throw new IllegalArgumentException();
        var next = new LinkedHashMap<String, StageInfo>();
        for (var row : stages) {
            var info = fromRow(row);
            next.put(info.id().toString(), info);
        }
        if (bridged && List.copyOf(synced.values()).equals(List.copyOf(next.values()))) return;
        var previous = directory();
        synced = next;
        bridged = true;
        for (String id : previous.keySet()) {
            if (!next.containsKey(id)) onStageDeleted(Stages.server(), id);
        }
        Stages.directoryChanged();
    }

    public StageInfo create(String name) {
        if (directory().size() >= StageInfo.LIMIT) throw new StageError("stage_limit");
        String checked = checkedName(name, "");
        if (bridged) return mutate("create", "", checked);
        var stage = new StageInfo(UUID.randomUUID(), checked, System.currentTimeMillis());
        return save(stage);
    }

    public StageInfo rename(String stageId, String name) {
        var previous = byId(stageId);
        if (previous == null) throw new StageError("stage_not_found");
        String checked = checkedName(name, stageId);
        if (bridged) return mutate("rename", stageId, checked);
        return save(new StageInfo(previous.id(), checked, previous.createdAt()));
    }

    private String checkedName(String raw, String stageId) {
        String checked;
        try {
            checked = StageInfo.validateName(raw);
        } catch (IllegalArgumentException invalid) {
            throw new StageError("stage_name");
        }
        var conflict = findByNameOrId(checked);
        if (conflict != null && !conflict.id().toString().equals(stageId)) throw new StageError("stage_exists");
        return checked;
    }

    private StageInfo save(StageInfo stage) {
        if (!bridged && local == null) throw new StageError("not_ready");
        directory().put(stage.id().toString(), stage);
        if (!bridged) local.setDirty();
        Stages.directoryChanged();
        return stage;
    }

    public void delete(String stageId) {
        if (!exists(stageId)) throw new StageError("stage_not_found");
        if (bridged) {
            mutate("delete", stageId, "");
            if (!exists(stageId)) return;
        }
        onStageDeleted(Stages.server(), stageId);
    }

    private StageInfo mutate(String op, String id, String name) {
        if (stageMutator == null) throw new StageError("stage_mutator");
        Object[] result;
        try {
            result = stageMutator.apply(new Object[] {op, id, name});
        } catch (RuntimeException failure) {
            throw new StageError("stage_mutator");
        }
        if (result != null && result.length == 3 && result[0] instanceof Boolean success) {
            if (!success) throw new StageError(switch (String.valueOf(result[2])) {
                case "stage_duplicate" -> "stage_exists";
                case "stage_limit" -> "stage_limit";
                case "stage_not_found" -> "stage_not_found";
                default -> "stage_mutator";
            });
            if (!id.isEmpty() && !id.equals(result[1])) throw new StageError("stage_mutator");
            if (op.equals("delete")) return null;
            var updated = byId(String.valueOf(result[1]));
            if (updated == null || !updated.name().equals(name)) throw new StageError("stage_mutator");
            return updated;
        }
        if (result != null && result.length == 1 && result[0] instanceof String error && !error.isEmpty()) {
            throw new StageError(switch (error) {
                case "stage_name", "stage_exists", "stage_limit", "stage_not_found", "denied" -> error;
                default -> "stage_mutator";
            });
        }
        if (op.equals("delete")) {
            if (exists(id) && (result == null || result.length != 3 || !id.equals(result[0]))) {
                throw new StageError("stage_mutator");
            }
            return null;
        }
        var updated = id.isEmpty() ? findByNameOrId(name) : byId(id);
        if (updated != null && updated.name().equals(name)) return updated;
        if (result == null || result.length != 3) throw new StageError("stage_mutator");
        StageInfo stage;
        try {
            stage = fromRow(result);
        } catch (IllegalArgumentException | ClassCastException | NullPointerException invalid) {
            throw new StageError("stage_mutator");
        }
        if (!id.isEmpty() && !stage.id().toString().equals(id)) throw new StageError("stage_mutator");
        return save(stage);
    }

    public static void onStageDeleted(MinecraftServer server, String stageId) {
        if (stageId == null || stageId.isBlank()) return;
        var registry = of(server);
        boolean removed = registry.directory().remove(stageId) != null;
        if (registry.local != null && (registry.local.stageTiming.remove(stageId) != null || removed && !registry.bridged))
            registry.local.setDirty();
        for (var stage : Stages.allActive()) {
            stage.deleteStage(stageId);
            for (var device : stage.devices()) {
                if (stageId.equals(device.stageId())) device.bindStage("");
            }
            stage.desks().directoryChanged();
        }
    }

}

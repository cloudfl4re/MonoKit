package dev.cloudfl4re.monokit.service;

import dev.cloudfl4re.monokit.model.Stage;
import dev.cloudfl4re.monokit.persistence.ShowDocument;
import java.util.List;
import java.util.UUID;

public final class StageManager {
    public static final int MAX_STAGES = 64;

    private final ShowDocument document;
    private final FixtureManager fixtures;
    private final SceneManager scenes;
    private final SharedConsoleRegistry sharedConsoles;
    private java.util.function.Consumer<String> onDeleteStage;
    private long revision;

    public StageManager(ShowDocument document, FixtureManager fixtures, SceneManager scenes,
                        SharedConsoleRegistry sharedConsoles) {
        this.document = document;
        this.fixtures = fixtures;
        this.scenes = scenes;
        this.sharedConsoles = sharedConsoles;
    }

    public void setOnDeleteStage(java.util.function.Consumer<String> listener) {
        this.onDeleteStage = listener;
    }

    public List<Stage> all() {
        return List.copyOf(document.stages);
    }

    public long revision() { return revision; }

    public Stage find(String stageId) {
        if (stageId == null || stageId.isEmpty()) return null;
        for (var stage : document.stages) {
            if (stage.id().toString().equals(stageId)) return stage;
        }
        return null;
    }

    public Stage require(String stageId) {
        Stage found = find(stageId);
        if (found == null) throw new IllegalArgumentException("stage_not_found");
        return found;
    }

    public boolean exists(String stageId) {
        return find(stageId) != null;
    }

    public Stage create(String rawName) {
        String name = Names.validate(rawName);
        if (document.stages.size() >= MAX_STAGES) throw new IllegalArgumentException("stage_limit");
        for (var existing : document.stages) {
            if (existing.name().equalsIgnoreCase(name)) throw new IllegalArgumentException("stage_duplicate");
        }
        var stage = new Stage(UUID.randomUUID(), name, System.currentTimeMillis());
        document.stages.add(stage);
        revision++;
        fixtures.ensureStageControllers(stage.id().toString());
        return stage;
    }

    public Stage rename(UUID id, String rawName) {
        String name = Names.validate(rawName);
        int idx = -1;
        Stage target = null;
        for (int i = 0; i < document.stages.size(); i++) {
            var s = document.stages.get(i);
            if (s.id().equals(id)) {
                idx = i;
                target = s;
            } else if (s.name().equalsIgnoreCase(name)) {
                throw new IllegalArgumentException("stage_duplicate");
            }
        }
        if (target == null) throw new IllegalArgumentException("stage_not_found");
        var updated = new Stage(target.id(), name, target.createdAt());
        document.stages.set(idx, updated);
        revision++;
        return updated;
    }

    public DeleteOutcome delete(UUID id) {
        if (id == null) throw new IllegalArgumentException("stage_not_found");
        int idx = -1;
        Stage target = null;
        for (int i = 0; i < document.stages.size(); i++) {
            if (document.stages.get(i).id().equals(id)) {
                idx = i;
                target = document.stages.get(i);
                break;
            }
        }
        if (target == null) throw new IllegalArgumentException("stage_not_found");
        String stageId = target.id().toString();
        document.stages.remove(idx);
        revision++;
        int unbound = fixtures.unbindStage(stageId);
        if (onDeleteStage != null) onDeleteStage.accept(stageId);
        scenes.deleteByStage(stageId);
        sharedConsoles.clearStage(stageId);
        return new DeleteOutcome(target, unbound);
    }

    public record DeleteOutcome(Stage stage, int unboundFixtures) {}
}

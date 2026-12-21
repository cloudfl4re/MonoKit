package dev.cloudfl4re.monokit.service;

import dev.cloudfl4re.monokit.model.FixtureGroup;
import dev.cloudfl4re.monokit.model.LightingState;
import dev.cloudfl4re.monokit.model.Scene;
import dev.cloudfl4re.monokit.persistence.ShowDocument;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

public final class SceneManager {
    private static final int MAX_SCENES_PER_STAGE = 128;
    private final ShowDocument document;
    private final FixtureManager fixtures;

    public SceneManager(ShowDocument document, FixtureManager fixtures) {
        this.document = document;
        this.fixtures = fixtures;
    }

    public void save(String stageId, String name) {
        if (stageId == null || stageId.isEmpty()) throw new IllegalArgumentException("stage_not_found");
        long stageCount = document.scenes.stream().filter(s -> stageId.equals(s.stageId())).count();
        if (stageCount >= MAX_SCENES_PER_STAGE) throw new IllegalArgumentException("scene_limit");
        var states = new LinkedHashMap<UUID, LightingState>();
        fixtures.inStage(stageId).forEach(fixture -> states.put(fixture.id, fixture.state));
        document.scenes.add(new Scene(UUID.randomUUID(), Names.validate(name), stageId,
                System.currentTimeMillis(), states, List.of()));
    }

    public int apply(UUID id, String expectedStageId) {
        Scene scene = require(id);
        String targetStage = scene.stageId();
        if (targetStage.isEmpty()) throw new IllegalArgumentException("not_found");
        if (expectedStageId != null && !expectedStageId.isEmpty() && !expectedStageId.equals(targetStage)) {
            throw new IllegalArgumentException("not_found");
        }
        long start = System.currentTimeMillis() + 100;
        int missing = 0;
        var updates = new LinkedHashMap<UUID, LightingState>();
        for (var entry : scene.states().entrySet()) {
            UUID fid = entry.getKey();
            if (!fixtures.contains(fid)) {
                missing++;
                continue;
            }
            var record = fixtures.require(fid);
            if (!targetStage.equals(record.stageId)) {
                missing++;
                continue;
            }
            record.instantSwitch = false;
            record.streamSmooth = false;
            var state = entry.getValue().normalized(record.type());
            updates.put(fid, state.withEffect(state.effect().restart(start), state.revision()));
        }
        fixtures.setBatch(updates);
        return missing;
    }

    public void rename(UUID id, String name, String expectedStageId) {
        Scene scene = requireForStage(id, expectedStageId);
        Scene replacement = new Scene(id, Names.validate(name), scene.stageId(), scene.savedAt(), scene.states(), scene.groups());
        document.scenes.set(document.scenes.indexOf(scene), replacement);
    }

    public void delete(UUID id, String expectedStageId) {
        document.scenes.remove(requireForStage(id, expectedStageId));
    }

    public void deleteByStage(String stageId) {
        if (stageId == null || stageId.isEmpty()) return;
        document.scenes.removeIf(scene -> stageId.equals(scene.stageId()));
    }

    public java.util.Set<UUID> ids(String stageId) {
        return document.scenes.stream().filter(scene -> stageId.equals(scene.stageId()))
                .map(Scene::id).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    public Scene requireForStage(UUID id, String expectedStageId) {
        Scene scene = require(id);
        if (expectedStageId != null && !expectedStageId.isEmpty() && !expectedStageId.equals(scene.stageId())) {
            throw new IllegalArgumentException("not_found");
        }
        return scene;
    }

    private Scene require(UUID id) {
        return document.scenes.stream()
                .filter(scene -> scene.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("not_found"));
    }
}

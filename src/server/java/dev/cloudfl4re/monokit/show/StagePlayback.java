package dev.cloudfl4re.monokit.show;

import dev.cloudfl4re.monokit.model.LightingState;
import dev.cloudfl4re.monokit.model.Scene;
import dev.cloudfl4re.monokit.service.FixtureManager;
import dev.cloudfl4re.monokit.service.PyroBridgeClient;
import dev.cloudfl4re.monokit.service.SceneManager;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

final class StagePlayback {
    private final StageShow show;
    private final FixtureManager fixtures;
    private final PyroBridgeClient pyroBridge;
    private final Map<UUID, Scene> scenes = new HashMap<>();
    private final Map<UUID, StageShow.Cue> sceneStates = new HashMap<>();
    private final Map<UUID, LightingState> output = new HashMap<>();
    private final Map<UUID, Map<String, String>> activePyroHolds = new LinkedHashMap<>();
    private int sceneIndex = -1;
    private int pyroIndex = -1;
    private boolean pyroPlayingState;
    private boolean playing;
    private long startNanos;
    private int timeMs;
    private int prevRenderTimeMs = -1;

    StagePlayback(StageShow show, FixtureManager fixtures, SceneManager sceneManager) {
        this(show, fixtures, sceneManager, null);
    }

    StagePlayback(StageShow show, FixtureManager fixtures, SceneManager sceneManager, PyroBridgeClient pyroBridge) {
        this.show = show;
        this.fixtures = fixtures;
        this.pyroBridge = show.pyroDevices().isEmpty() ? null : pyroBridge;
        if (!show.pyroDevices().isEmpty()) {
            if (pyroBridge == null || !pyroBridge.available()) throw new IllegalArgumentException("pyro_unavailable");
            var ids = pyroBridge.deviceIdsInStage(show.key().stageId());
            for (var id : show.pyroDevices()) {
                if (!ids.contains(id.toString())) throw new IllegalArgumentException("show_targets");
            }
        }
        for (var event : show.scenes()) {
            scenes.computeIfAbsent(event.id(), id -> sceneManager.requireForStage(id, show.key().stageId()));
        }
        for (var id : show.tracks().keySet()) {
            if (!fixtures.contains(id) || !show.key().stageId().equals(fixtures.require(id).stageId)) {
                throw new IllegalArgumentException("show_targets");
            }
        }
    }

    StageShow show() { return show; }
    int timeMs() { return timeMs; }
    String status() { return playing ? "playing" : timeMs == show.durationMs() ? "ended" : "paused"; }

    void control(String action, Integer value) {
        long now = System.nanoTime();
        int position = position(now);
        switch (action) {
            case "play" -> {
                if (value != null) position = value;
                else if (position == show.durationMs()) position = 0;
                playing = true;
            }
            case "pause" -> playing = false;
            case "seek" -> position = value;
            case "nudge" -> position = Math.clamp((long) position + value, 0, show.durationMs());
            default -> throw new IllegalArgumentException("invalid");
        }
        timeMs = Math.clamp(position, 0, show.durationMs());
        if (timeMs == show.durationMs()) playing = false;
        startNanos = now - TimeUnit.MILLISECONDS.toNanos(timeMs);
        if (pyroBridge != null) {
            if (action.equals("pause") || timeMs == show.durationMs()) {
                clearPyro();
            } else {
                pyroPlayingState = playing;
                updatePyro(action.equals("play") && timeMs == 0 && pyroIndex == -1);
            }
        }
        prevRenderTimeMs = -1;
        render(true);
    }

    void tick(long now) {
        if (!playing) return;
        int next = position(now);
        if (next == timeMs) return;
        timeMs = next;
        if (timeMs == show.durationMs()) playing = false;
        if (pyroPlayingState) {
            updatePyro(true);
            if (!playing) clearPyro();
        }
        render(false);
    }

    void stop() {
        playing = false;
        prevRenderTimeMs = -1;
        if (pyroBridge != null) clearPyro();
        output.replaceAll((id, state) -> null);
        fixtures.showFrame(show.key().stageId(), output, 0, true);
    }

    private void updatePyro(boolean forward) {
        if (!forward) {
            pyroIndex = -1;
            activePyroHolds.clear();
        }
        var events = show.pyroEvents();
        String stageId = show.key().stageId();
        boolean holdsDirty = false;
        while (pyroIndex + 1 < events.size() && events.get(pyroIndex + 1).timeMs() <= timeMs) {
            var event = events.get(++pyroIndex);
            switch (event.action()) {
                case "fire" -> {
                    if (forward) pyroBridge.showFire(stageId, event.targets().stream().map(UUID::toString).toList(), event.patch());
                }
                case "hold_on" -> {
                    for (var id : event.targets()) activePyroHolds.put(id, event.patch());
                    holdsDirty = true;
                }
                case "hold_off" -> {
                    for (var id : event.targets()) activePyroHolds.remove(id);
                    holdsDirty = true;
                }
            }
        }
        if (!pyroPlayingState) {
            pyroBridge.showClear(stageId);
        } else if (!forward || holdsDirty) {
            var holds = new LinkedHashMap<String, Map<String, String>>();
            activePyroHolds.forEach((id, patch) -> holds.put(id.toString(), patch));
            pyroBridge.showHolds(stageId, holds);
        }
    }

    private void clearPyro() {
        pyroPlayingState = false;
        if (timeMs == show.durationMs()) pyroIndex = -1;
        activePyroHolds.clear();
        pyroBridge.showClear(show.key().stageId());
    }

    private int position(long now) {
        return playing ? Math.clamp(TimeUnit.NANOSECONDS.toMillis(now - startNanos), 0, show.durationMs()) : timeMs;
    }

    private void render(boolean snap) {
        updateScenes();
        int prevMs = snap ? -1 : prevRenderTimeMs;
        for (var entry : show.tracks().entrySet()) {
            var id = entry.getKey();
            var cue = StageShow.sample(entry.getValue(), timeMs, show.stepMs(), prevMs);
            var scene = sceneStates.get(id);
            if (scene != null && (cue == null || scene.timeMs() > cue.timeMs())) {
                output.put(id, withSceneTiming(scene, snap || prevMs < 0 || scene.timeMs() > prevMs));
            } else if (cue != null) {
                output.put(id, cue.state());
            }
        }
        for (var entry : sceneStates.entrySet()) {
            var id = entry.getKey();
            if (show.tracks().containsKey(id)) continue;
            var scene = entry.getValue();
            output.put(id, withSceneTiming(scene, snap || prevMs < 0 || scene.timeMs() > prevMs));
        }
        fixtures.showFrame(show.key().stageId(), output, timeMs, snap);
        prevRenderTimeMs = timeMs;
    }

    private static LightingState withSceneTiming(StageShow.Cue scene, boolean instant) {
        var state = scene.state();
        var eff = state.effect();
        var nextEff = eff.withRuntime(false, eff.delayTicks(), -1, 0, 5, 0, 0, instant, !instant);
        return state.withEffect(nextEff, 0);
    }

    private void updateScenes() {
        var events = show.scenes();
        int index = sceneIndex;
        while (index >= 0 && events.get(index).timeMs() > timeMs) index--;
        while (index + 1 < events.size() && events.get(index + 1).timeMs() <= timeMs) index++;
        if (index == sceneIndex) return;
        sceneIndex = index;
        sceneStates.clear();
        output.replaceAll((id, state) -> null);
        var seen = new HashSet<UUID>();
        for (int i = index; i >= 0 && seen.size() < scenes.size(); i--) {
            var event = events.get(i);
            if (!seen.add(event.id())) continue;
            for (var entry : scenes.get(event.id()).states().entrySet()) {
                var id = entry.getKey();
                if (sceneStates.containsKey(id)) continue;
                sceneStates.put(id, new StageShow.Cue(event.timeMs(), entry.getValue()));
                output.put(id, entry.getValue());
            }
        }
    }
}

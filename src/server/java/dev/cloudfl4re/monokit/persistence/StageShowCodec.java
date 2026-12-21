package dev.cloudfl4re.monokit.persistence;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.cloudfl4re.monokit.model.FixtureKind;
import dev.cloudfl4re.monokit.service.Names;
import dev.cloudfl4re.monokit.service.PyroPatch;
import dev.cloudfl4re.monokit.service.StateEditor;
import dev.cloudfl4re.monokit.show.StageShow;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.GZIPInputStream;

public final class StageShowCodec implements AutoCloseable {
    public static final int MAX_BYTES = 16 << 20;
    public static final long MAX_WEIGHT = 256L << 20;
    private static final Gson GSON = new Gson();
    private final StateEditor editor = new StateEditor();
    private volatile boolean closed;

    @Override public void close() { closed = true; }
    boolean closed() { return closed || Thread.currentThread().isInterrupted(); }

    public StageShow decode(byte[] data, long budget) throws IOException {
        if (data.length > MAX_BYTES) throw new IllegalArgumentException("show_limit");
        try (var input = new DataInputStream(new BufferedInputStream(new GZIPInputStream(new ByteArrayInputStream(data))))) {
            Header header = read(input, input.readInt(), Header.class);
            if (!"monokit-stage-v1".equals(header.format) || header.durationMs <= 0 || header.durationMs > 21_600_000
                    || !header.id.matches("[a-zA-Z0-9_-]{1,128}")) {
                throw new IllegalArgumentException("invalid");
            }
            var key = new StageShow.Key(UUID.fromString(header.stageId).toString(), header.id);
            String name = Names.validate(header.name);
            var tracks = new HashMap<UUID, List<StageShow.Cue>>();
            for (var id : deviceIds(header.fixtures)) tracks.put(id, new ArrayList<>());
            var pyroDevices = deviceIds(header.pyroDevices);
            var pyroEvents = new ArrayList<StageShow.PyroCue>();
            var scenes = new ArrayList<StageShow.SceneCue>();
            var base = FixtureKind.FOLLOW.defaults();
            int last = 0;
            long weight = 256L * tracks.size();
            long decoded = 0;
            for (int length; (length = input.readInt()) != 0;) {
                if (closed()) throw new IOException();
                if ((decoded += length) > 384L << 20) throw new IllegalArgumentException("show_limit");
                Entry entry = read(input, length, Entry.class);
                if (entry.t < last || entry.t > header.durationMs) throw new IllegalArgumentException("invalid");
                last = entry.t;
                if (entry.pyroTargets != null || entry.pyroAction != null || entry.pyroPatch != null) {
                    if (pyroEvents.size() >= 65536) throw new IllegalArgumentException("show_limit");
                    var pyro = pyroCue(entry, header.pyroDevices);
                    weight += 128L + 16L * pyro.targets().size();
                    for (var field : pyro.patch().entrySet()) {
                        weight += 128L + 2L * (field.getKey().length() + field.getValue().length());
                    }
                    if (weight > budget) throw new IllegalArgumentException("show_limit");
                    pyroEvents.add(pyro);
                    if (entry.sceneId == null && entry.targets == null && entry.patch == null) continue;
                }
                if (entry.sceneId != null) {
                    if (scenes.size() >= 4096) throw new IllegalArgumentException("show_limit");
                    scenes.add(new StageShow.SceneCue(last, entry.sceneId));
                    weight += 96;
                    continue;
                }
                if (entry.targets == null || entry.targets.length == 0 || entry.targets.length > tracks.size()
                        || entry.delay < 0 || entry.delay > 4096 * 40 || entry.patch == null || entry.patch.size() == 0) {
                    throw new IllegalArgumentException("invalid");
                }
                weight += 512L + 8L * entry.targets.length;
                if (weight > budget) throw new IllegalArgumentException("show_limit");
                var state = editor.apply(base, entry.patch, 0);
                boolean hasInstant = entry.patch.has("instant") && entry.patch.get("instant").isJsonPrimitive();
                boolean instant = hasInstant ? entry.patch.get("instant").getAsBoolean() : (last == 0);
                var effect = state.effect().withRuntime(false, entry.delay, -1, 0, 5, 0, 0, instant, !instant);
                var cue = new StageShow.Cue(last, state.withEffect(effect, 0));
                for (int index : entry.targets) {
                    if (index < 0 || index >= header.fixtures.length) throw new IllegalArgumentException("invalid");
                    var track = tracks.get(header.fixtures[index]);
                    if (track.isEmpty() ? last != 0 : track.getLast().timeMs() >= last) throw new IllegalArgumentException("invalid");
                    track.add(cue);
                }
            }
            if (input.read() != -1 || (tracks.isEmpty() && scenes.isEmpty() && pyroEvents.isEmpty())
                    || tracks.values().stream().anyMatch(List::isEmpty)) {
                throw new IllegalArgumentException("invalid");
            }
            if (weight > budget) throw new IllegalArgumentException("show_limit");
            tracks.replaceAll((id, track) -> List.copyOf(track));
            return new StageShow(key, name, header.durationMs, header.resolvedStepMs(), Map.copyOf(tracks), List.copyOf(scenes),
                    Set.copyOf(pyroDevices), List.copyOf(pyroEvents), weight);
        }
    }

    private static Set<UUID> deviceIds(UUID[] ids) {
        if (ids.length > 4096) throw new IllegalArgumentException("invalid");
        var result = new HashSet<UUID>();
        for (var id : ids) {
            if (id == null || !result.add(id)) throw new IllegalArgumentException("invalid");
        }
        return result;
    }

    private static StageShow.PyroCue pyroCue(Entry entry, UUID[] devices) {
        var patch = PyroPatch.parse(entry.pyroPatch);
        if (entry.pyroTargets == null || entry.pyroTargets.length == 0 || entry.pyroTargets.length > devices.length
                || !("fire".equals(entry.pyroAction) || "hold_on".equals(entry.pyroAction) || "hold_off".equals(entry.pyroAction))) {
            throw new IllegalArgumentException("invalid");
        }
        var targets = new ArrayList<UUID>(entry.pyroTargets.length);
        for (int index : entry.pyroTargets) {
            if (index < 0 || index >= devices.length) throw new IllegalArgumentException("invalid");
            targets.add(devices[index]);
        }
        return new StageShow.PyroCue(entry.t, List.copyOf(targets), entry.pyroAction, patch);
    }

    private <T> T read(DataInputStream input, int length, Class<T> type) throws IOException {
        if (length <= 0 || length > 256 << 10) throw new IllegalArgumentException("invalid");
        byte[] bytes = new byte[length];
        input.readFully(bytes);
        return GSON.fromJson(new String(bytes, StandardCharsets.UTF_8), type);
    }

    private record Header(String format, String id, String stageId, String name, int durationMs,
                          Integer stepMs, UUID[] fixtures, UUID[] pyroDevices) {
        private Header {
            if (fixtures == null) fixtures = new UUID[0];
            if (pyroDevices == null) pyroDevices = new UUID[0];
        }

        int resolvedStepMs() {
            return stepMs == null ? 50 : Math.clamp(stepMs, 10, 500);
        }
    }
    private record Entry(int t, UUID sceneId, int[] targets, int delay, JsonObject patch,
                         int[] pyroTargets, String pyroAction, JsonObject pyroPatch) {}
}

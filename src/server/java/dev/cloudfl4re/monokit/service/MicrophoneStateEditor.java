package dev.cloudfl4re.monokit.service;

import com.google.gson.JsonObject;
import dev.cloudfl4re.monokit.model.FixtureKind;
import dev.cloudfl4re.monokit.model.MicrophoneState;
import java.util.Set;

public final class MicrophoneStateEditor {
    private static final Set<String> FIELDS = Set.of("enabled", "locked", "earMonitor", "gain");

    public MicrophoneState apply(MicrophoneState old, FixtureKind kind, JsonObject patch) {
        if (patch == null || !FIELDS.containsAll(patch.keySet())) {
            throw new IllegalArgumentException("invalid");
        }
        MicrophoneState base = (old == null ? MicrophoneState.defaults(kind) : old).normalized();
        boolean enabled = bool(patch, "enabled", base.enabled());
        boolean locked = bool(patch, "locked", base.locked());
        boolean earMonitor = bool(patch, "earMonitor", base.earMonitor());
        double gain = number(patch, "gain", base.gain(), MicrophoneState.MIN_GAIN, MicrophoneState.MAX_GAIN);
        return new MicrophoneState(enabled, locked, earMonitor, gain, base.revision()).normalized();
    }

    private double number(JsonObject patch, String key, double old, double min, double max) {
        if (!patch.has(key)) return old;
        var el = patch.get(key);
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("invalid");
        }
        double value = el.getAsDouble();
        if (!Double.isFinite(value) || value < min - 1e-4 || value > max + 1e-4) {
            throw new IllegalArgumentException("invalid");
        }
        return Math.clamp(value, min, max);
    }

    private boolean bool(JsonObject patch, String key, boolean old) {
        if (!patch.has(key)) return old;
        var el = patch.get(key);
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException("invalid");
        }
        return el.getAsBoolean();
    }
}

package dev.cloudfl4re.monokit.service;

import com.google.gson.JsonObject;
import dev.cloudfl4re.monokit.model.FixtureKind;
import dev.cloudfl4re.monokit.model.SpeakerChannel;
import dev.cloudfl4re.monokit.model.SpeakerState;
import java.util.Set;

public final class SpeakerStateEditor {
    private static final Set<String> FIELDS = Set.of(
            "enabled", "channel", "gain", "maxDistance", "videoTarget");

    public SpeakerState apply(SpeakerState old, FixtureKind kind, JsonObject patch) {
        if (patch == null || !FIELDS.containsAll(patch.keySet())) {
            throw new IllegalArgumentException("invalid");
        }
        SpeakerState base = (old == null ? SpeakerState.defaults(kind) : old).normalized(kind);
        boolean enabled = bool(patch, "enabled", base.enabled());
        SpeakerChannel channel = channel(patch, base.channel());
        double gain = number(patch, "gain", base.gain(), SpeakerState.MIN_GAIN, SpeakerState.MAX_GAIN);
        double maxDistance = number(patch, "maxDistance", base.maxDistance(),
                SpeakerState.MIN_DISTANCE, SpeakerState.MAX_DISTANCE);
        String videoTarget = videoTarget(patch, base.videoTarget());
        return new SpeakerState(enabled, channel, gain, maxDistance, videoTarget, base.revision()).normalized(kind);
    }

    private SpeakerChannel channel(JsonObject patch, SpeakerChannel old) {
        if (!patch.has("channel")) return old;
        var el = patch.get("channel");
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("invalid");
        }
        return SpeakerChannel.parseStrict(el.getAsString());
    }

    private String videoTarget(JsonObject patch, String old) {
        if (!patch.has("videoTarget")) return old;
        var el = patch.get("videoTarget");
        if (el == null || el.isJsonNull()) return "";
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("invalid");
        }
        String raw = el.getAsString().trim();
        if (raw.isEmpty()) return "";
        if (raw.length() > SpeakerState.MAX_TARGET_LENGTH) {
            throw new IllegalArgumentException("invalid");
        }
        for (int i = 0; i < raw.length(); i++) {
            if (Character.isISOControl(raw.charAt(i))) {
                throw new IllegalArgumentException("invalid");
            }
        }
        int slash = raw.indexOf('/');
        if (slash <= 0 || slash >= raw.length() - 1) {
            throw new IllegalArgumentException("invalid");
        }
        return raw;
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

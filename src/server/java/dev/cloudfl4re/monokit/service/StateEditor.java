package dev.cloudfl4re.monokit.service;

import com.google.gson.JsonObject;
import dev.cloudfl4re.monokit.model.EffectSpec;
import dev.cloudfl4re.monokit.model.LightingState;
import java.util.Set;

public final class StateEditor {
    private static final Set<String> FIELDS = Set.of(
            "enabled", "instant", "stream", "color", "red", "green", "blue", "intensity", "alpha",
            "pan", "tilt", "angle", "length",
            "beamCount", "fanAngle", "fanRoll", "thickness", "laserSheet", "followTarget", "effect");
    private static final Set<String> EFFECT_FIELDS = Set.of(
            "movement", "amplitude", "freq", "rotateSpeed",
            "colorMode", "hsvSpeed", "phase", "saturation", "value",
            "strobe", "strobeTicks", "breathe", "breathePeriod",
            "flow", "flowDirection", "flowReverse", "flowSpeed", "flowWidth", "flowGap",
            "brightness", "period", "frequency", "rainbow", "swing", "panAmplitude", "tiltAmplitude");

    public LightingState apply(LightingState old, JsonObject patch, long now) {
        if (!FIELDS.containsAll(patch.keySet())) throw new IllegalArgumentException("invalid");
        EffectSpec effect = old.effect();
        if (patch.has("effect")) {
            var value = patch.getAsJsonObject("effect");
            if (!EFFECT_FIELDS.containsAll(value.keySet())) throw new IllegalArgumentException("invalid");
            String movement = value.has("movement") ? value.get("movement").getAsString() : effect.movement();
            if (value.has("swing")) {
                boolean swing = bool(value, "swing", !"STATIC".equals(movement));
                if (!swing) movement = "STATIC";
                else if ("STATIC".equals(movement)) movement = "SWING_YAW";
            }
            if (!EffectSpec.MOVEMENTS.contains(movement)) throw new IllegalArgumentException("invalid");
            String colorMode = value.has("colorMode") ? value.get("colorMode").getAsString() : effect.colorMode();
            if (value.has("rainbow")) {
                colorMode = bool(value, "rainbow", "HSV_GRADIENT".equals(colorMode)) ? "HSV_GRADIENT" : "MANUAL";
            }
            if (!EffectSpec.COLOR_MODES.contains(colorMode)) throw new IllegalArgumentException("invalid");
            double amplitude = number(value, "amplitude", effect.amplitude(), 0, 180);
            if (value.has("panAmplitude")) amplitude = number(value, "panAmplitude", amplitude, 0, 180);
            else if (value.has("tiltAmplitude")) amplitude = number(value, "tiltAmplitude", amplitude, 0, 90);
            double freq = number(value, "freq", effect.freq(), 0, 6.283);
            if (value.has("period")) {
                double period = number(value, "period", 4.0, 0.2, 60);
                freq = Math.clamp((2.0 * Math.PI) / (period * 20.0), 0, 6.283);
            }
            boolean strobe = bool(value, "strobe", effect.strobe());
            boolean breathe = bool(value, "breathe", effect.breathe());
            double breathePeriod = number(value, "breathePeriod", effect.breathePeriod(), 0.3, 20.0);
            boolean flow = bool(value, "flow", effect.flow());
            String flowDirection = value.has("flowDirection") ? value.get("flowDirection").getAsString()
                    : (effect.flowDirection() == null ? "FORWARD" : effect.flowDirection());
            if (value.has("flowReverse")) {
                flowDirection = bool(value, "flowReverse", "REVERSE".equals(flowDirection)) ? "REVERSE" : "FORWARD";
            }
            if (!EffectSpec.FLOW_DIRECTIONS.contains(flowDirection)) throw new IllegalArgumentException("invalid");
            double flowSpeed = number(value, "flowSpeed", effect.flowSpeed(), 0.5, 20.0);
            double flowWidth = number(value, "flowWidth", effect.flowWidth(), 1.0, 12.0);
            double flowGap = number(value, "flowGap", effect.flowGap(), 0.5, 12.0);
            if (value.has("brightness")) {
                String mode = value.get("brightness").getAsString();
                strobe = "strobe".equals(mode);
                breathe = "breathe".equals(mode);
                flow = "chase".equals(mode);
            }
            if (value.has("period") && breathe) {
                breathePeriod = number(value, "period", breathePeriod, 0.3, 20.0);
            }
            int strobeTicks = integer(value, "strobeTicks", effect.strobeTicks(), 1, 100);
            if (value.has("frequency")) {
                double hz = number(value, "frequency", 3.0, 0.1, 20);
                strobeTicks = Math.clamp((int) Math.round(10.0 / hz), 1, 100);
            }
            long startTime = effect.startTime() > 0 ? effect.startTime() : now;
            effect = new EffectSpec(
                    movement,
                    amplitude,
                    freq,
                    number(value, "rotateSpeed", effect.rotateSpeed(), -45, 45),
                    colorMode,
                    number(value, "hsvSpeed", effect.hsvSpeed(), 0, 60),
                    number(value, "phase", effect.phase(), 0, 360),
                    number(value, "saturation", effect.saturation(), 0, 1),
                    number(value, "value", effect.value(), 0, 1),
                    strobe,
                    strobeTicks,
                    effect.holdStrobe(),
                    breathe,
                    breathePeriod,
                    flow,
                    flowDirection,
                    flowSpeed,
                    flowWidth,
                    flowGap,
                    effect.flowSlot(),
                    effect.flowCount(),
                    effect.delayTicks(),
                    effect.carouselSlot(),
                    effect.carouselCount(),
                    effect.carouselTicks(),
                    effect.instantSwitch(),
                    effect.streamSmooth(),
                    startTime);
        }

        int color = old.color();
        if (patch.has("color")) {
            color = integer(patch, "color", color, 0, 0xffffff);
        }
        if (patch.has("red") || patch.has("green") || patch.has("blue")) {
            int r = integer(patch, "red", (color >> 16) & 255, 0, 255);
            int g = integer(patch, "green", (color >> 8) & 255, 0, 255);
            int b = integer(patch, "blue", color & 255, 0, 255);
            color = (r << 16) | (g << 8) | b;
        }

        double intensity = old.intensity();
        if (patch.has("intensity")) intensity = number(patch, "intensity", intensity, 0, 1);
        if (patch.has("alpha")) intensity = number(patch, "alpha", intensity * 255, 0, 255) / 255.0;

        if (patch.has("instant")) bool(patch, "instant", false);
        if (patch.has("stream")) bool(patch, "stream", false);
        String followTarget = followTarget(patch, old.followTarget());
        return new LightingState(
                bool(patch, "enabled", old.enabled()),
                color,
                intensity,
                number(patch, "pan", old.pan(), -180, 180),
                number(patch, "tilt", old.tilt(), -90, 90),
                number(patch, "angle", old.angle(), 0.1, 90),
                number(patch, "length", old.length(), 1, 64),
                integer(patch, "beamCount", old.beamCount(), 1, 32),
                number(patch, "fanAngle", old.fanAngle(), 0, 180),
                number(patch, "fanRoll", old.fanRoll(), -360, 360),
                number(patch, "thickness", old.thickness(), 0.005, 2.0),
                bool(patch, "laserSheet", old.laserSheet()),
                effect,
                old.revision(),
                followTarget);
    }

    private String followTarget(JsonObject object, String old) {
        if (!object.has("followTarget")) return old == null ? "" : old;
        var el = object.get("followTarget");
        if (el == null || el.isJsonNull()) return "";
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("invalid");
        }
        String value = el.getAsString();
        if (value.length() > 32) throw new IllegalArgumentException("invalid");
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (Character.isWhitespace(ch) || Character.isISOControl(ch)) {
                throw new IllegalArgumentException("invalid");
            }
        }
        return value;
    }

    private double number(JsonObject object, String key, double old, double min, double max) {
        if (!object.has(key)) return old;
        var el = object.get(key);
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException("invalid");
        double value = el.getAsDouble();
        if (!Double.isFinite(value) || value < min - 1e-4 || value > max + 1e-4) throw new IllegalArgumentException("invalid");
        return Math.clamp(value, min, max);
    }

    private int integer(JsonObject object, String key, int old, int min, int max) {
        if (!object.has(key)) return old;
        var el = object.get(key);
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException("invalid");
        double value = el.getAsDouble();
        if (!Double.isFinite(value) || Math.abs(value - Math.rint(value)) > 1e-3 || value < min - 1e-3 || value > max + 1e-3) {
            throw new IllegalArgumentException("invalid");
        }
        return Math.clamp((int) Math.round(value), min, max);
    }

    private boolean bool(JsonObject object, String key, boolean old) {
        if (!object.has(key)) return old;
        if (!object.get(key).isJsonPrimitive() || !object.getAsJsonPrimitive(key).isBoolean()) {
            throw new IllegalArgumentException("invalid");
        }
        return object.get(key).getAsBoolean();
    }
}

package dev.cloudfl4re.monokit.model;

import com.google.gson.Gson;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public final class FixtureOptics {
    private static final Map<String, Geometry> MODELS = load();

    private FixtureOptics() {}

    private static Map<String, Geometry> load() {
        try (var input = FixtureOptics.class.getResourceAsStream("/monokit-optics.json")) {
            if (input == null) throw new IllegalStateException("monokit-optics.json");
            var type = new com.google.gson.reflect.TypeToken<Map<String, Geometry>>() {}.getType();
            return Map.copyOf(new Gson().fromJson(new InputStreamReader(input, StandardCharsets.UTF_8), type));
        } catch (java.io.IOException exception) { throw new IllegalStateException(exception); }
    }

    public static int count(String kind) { return MODELS.get(kind).emitters().length; }
    public static double[] pivot(String kind) { return MODELS.get(kind).pivot(); }
    public static double neutralTilt(String kind) { return MODELS.get(kind).neutralTilt(); }
    public static double[] rawEmitter(String kind, int emitter) { return MODELS.get(kind).emitters()[emitter]; }

    public static double yaw(String facing, double pan) {
        return pan + switch (facing) { case "east" -> 90; case "south" -> 180; case "west" -> 270; default -> 0; };
    }

    public static Point direction(String facing, EffectEvaluator.Output state) {
        double yaw = Math.toRadians(yaw(facing, state.pan()));
        double tilt = Math.toRadians(state.tilt());
        return new Point(Math.sin(yaw) * Math.cos(tilt), Math.sin(tilt), -Math.cos(yaw) * Math.cos(tilt));
    }

    public static Point origin(String kind, String facing, double x, double y, double z, EffectEvaluator.Output state, int emitter) {
        var model = MODELS.get(kind);
        double[] source = model.emitters()[emitter], pivot = model.pivot();
        double tilt = Math.toRadians(state.tilt() + model.neutralTilt());
        double localX = source[0];
        double localY = (source[1] - pivot[1]) * Math.cos(tilt) - (source[2] - pivot[2]) * Math.sin(tilt) + pivot[1];
        double localZ = (source[1] - pivot[1]) * Math.sin(tilt) + (source[2] - pivot[2]) * Math.cos(tilt) + pivot[2];
        double yaw = -Math.toRadians(yaw(facing, state.pan()));
        return new Point(x + .5 + localX * Math.cos(yaw) + localZ * Math.sin(yaw), y + localY,
                z + .5 - localX * Math.sin(yaw) + localZ * Math.cos(yaw));
    }

    private record Geometry(double[] pivot, double neutralTilt, double[][] emitters) {}
    public record Point(double x, double y, double z) {}
}

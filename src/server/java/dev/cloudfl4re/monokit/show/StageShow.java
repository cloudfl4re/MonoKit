package dev.cloudfl4re.monokit.show;

import dev.cloudfl4re.monokit.model.EffectSpec;
import dev.cloudfl4re.monokit.model.LightingState;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public record StageShow(Key key, String name, int durationMs, int stepMs, Map<UUID, List<Cue>> tracks,
                        List<SceneCue> scenes, Set<UUID> pyroDevices, List<PyroCue> pyroEvents, long weight) {
    public StageShow(Key key, String name, int durationMs, Map<UUID, List<Cue>> tracks,
                     List<SceneCue> scenes, Set<UUID> pyroDevices, List<PyroCue> pyroEvents, long weight) {
        this(key, name, durationMs, 50, tracks, scenes, pyroDevices, pyroEvents, weight);
    }

    public StageShow(Key key, String name, int durationMs, Map<UUID, List<Cue>> tracks,
                     List<SceneCue> scenes, long weight) {
        this(key, name, durationMs, 50, tracks, scenes, Set.of(), List.of(), weight);
    }

    public record Key(String stageId, String id) {}
    public record Cue(int timeMs, LightingState state) {}
    public record SceneCue(int timeMs, UUID id) {}
    public record PyroCue(int timeMs, List<UUID> targets, String action, Map<String, String> patch) {}

    public static Cue at(List<Cue> track, int timeMs) {
        int index = floorIndex(track, timeMs);
        return index < 0 ? null : track.get(index);
    }

    public static Cue sample(List<Cue> track, int timeMs, int stepMs, int prevTimeMs) {
        int index = floorIndex(track, timeMs);
        if (index < 0) return null;
        Cue c0 = track.get(index);
        boolean justCrossed = prevTimeMs < 0 || c0.timeMs() > prevTimeMs;
        boolean c0Instant = justCrossed && c0.state().effect().instantSwitch();
        if (c0.timeMs() == timeMs || index + 1 >= track.size()) {
            return withTimingCue(c0, c0Instant);
        }
        Cue c1 = track.get(index + 1);
        int dt = c1.timeMs() - c0.timeMs();
        int maxGap = Math.max(stepMs, 50) + 10;
        if (dt > 0 && dt <= maxGap && canInterpolate(c0.state(), c1.state())) {
            double t = Math.clamp((timeMs - c0.timeMs()) / (double) dt, 0.0, 1.0);
            return new Cue(c0.timeMs(), interpolate(c0.state(), c1.state(), t, c0Instant));
        }
        return withTimingCue(c0, c0Instant);
    }

    private static int floorIndex(List<Cue> track, int timeMs) {
        int low = 0;
        int high = track.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (track.get(mid).timeMs() <= timeMs) low = mid + 1;
            else high = mid;
        }
        return low - 1;
    }

    private static Cue withTimingCue(Cue cue, boolean instant) {
        var state = cue.state();
        var eff = state.effect();
        boolean smooth = !instant;
        if (eff.instantSwitch() == instant && eff.streamSmooth() == smooth) return cue;
        var nextEff = eff.withRuntime(eff.holdStrobe(), eff.delayTicks(), eff.carouselSlot(), eff.carouselCount(),
                eff.carouselTicks(), eff.flowSlot(), eff.flowCount(), instant, smooth);
        return new Cue(cue.timeMs(), state.withEffect(nextEff, state.revision()));
    }

    private static boolean canInterpolate(LightingState a, LightingState b) {
        if (!a.enabled() && !b.enabled()) return false;
        var ea = a.effect();
        var eb = b.effect();
        if (eb.instantSwitch() || ea.strobe() || eb.strobe()) return false;
        return a.beamCount() == b.beamCount()
                && a.laserSheet() == b.laserSheet()
                && ea.movement().equals(eb.movement())
                && ea.colorMode().equals(eb.colorMode())
                && ea.breathe() == eb.breathe()
                && ea.flow() == eb.flow()
                && ea.delayTicks() == eb.delayTicks()
                && a.followTarget().equals(b.followTarget());
    }

    private static LightingState interpolate(LightingState a, LightingState b, double t, boolean instant) {
        double fromI = a.enabled() ? a.intensity() : 0.0;
        double toI = b.enabled() ? b.intensity() : 0.0;
        double intensity = lerp(fromI, toI, t);
        boolean enabled = (a.enabled() || b.enabled()) && intensity > 0.0005;
        int color;
        if (fromI <= 0.001 && toI > 0.001) {
            color = b.color();
        } else if (toI <= 0.001 && fromI > 0.001) {
            color = a.color();
        } else {
            int r = Math.clamp((int) Math.round(lerp((a.color() >> 16) & 255, (b.color() >> 16) & 255, t)), 0, 255);
            int g = Math.clamp((int) Math.round(lerp((a.color() >> 8) & 255, (b.color() >> 8) & 255, t)), 0, 255);
            int bl = Math.clamp((int) Math.round(lerp(a.color() & 255, b.color() & 255, t)), 0, 255);
            color = (r << 16) | (g << 8) | bl;
        }
        var ea = a.effect();
        var eb = b.effect();
        var effect = new EffectSpec(
                ea.movement(),
                lerp(ea.amplitude(), eb.amplitude(), t),
                lerp(ea.freq(), eb.freq(), t),
                lerp(ea.rotateSpeed(), eb.rotateSpeed(), t),
                ea.colorMode(),
                lerp(ea.hsvSpeed(), eb.hsvSpeed(), t),
                lerpPhase360(ea.phase(), eb.phase(), t),
                lerp(ea.saturation(), eb.saturation(), t),
                lerp(ea.value(), eb.value(), t),
                ea.strobe(),
                ea.strobeTicks(),
                ea.holdStrobe(),
                ea.breathe(),
                lerp(ea.breathePeriod(), eb.breathePeriod(), t),
                ea.flow(),
                ea.flowDirection(),
                lerp(ea.flowSpeed(), eb.flowSpeed(), t),
                lerp(ea.flowWidth(), eb.flowWidth(), t),
                lerp(ea.flowGap(), eb.flowGap(), t),
                ea.flowSlot(),
                ea.flowCount(),
                ea.delayTicks(),
                ea.carouselSlot(),
                ea.carouselCount(),
                ea.carouselTicks(),
                instant,
                !instant,
                ea.startTime());
        return new LightingState(
                enabled,
                color,
                Math.clamp(intensity, 0.0, 1.0),
                lerpAngle180(a.pan(), b.pan(), t),
                Math.clamp(lerp(a.tilt(), b.tilt(), t), -90.0, 90.0),
                lerp(a.angle(), b.angle(), t),
                lerp(a.length(), b.length(), t),
                b.beamCount(),
                lerp(a.fanAngle(), b.fanAngle(), t),
                lerp(a.fanRoll(), b.fanRoll(), t),
                lerp(a.thickness(), b.thickness(), t),
                b.laserSheet(),
                effect,
                0,
                b.followTarget());
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    private static double wrap180(double deg) {
        double wrapped = ((deg + 180.0) % 360.0 + 360.0) % 360.0 - 180.0;
        return wrapped == -180.0 && deg > 0 ? 180.0 : wrapped;
    }

    private static double lerpAngle180(double from, double to, double t) {
        return wrap180(from + wrap180(to - from) * t);
    }

    private static double lerpPhase360(double from, double to, double t) {
        double delta = ((to - from + 540.0) % 360.0) - 180.0;
        return (((from + delta * t) % 360.0) + 360.0) % 360.0;
    }
}

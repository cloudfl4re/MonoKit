package dev.cloudfl4re.monokit.client;

import dev.cloudfl4re.monokit.model.EffectEvaluator;
import dev.cloudfl4re.monokit.model.FixtureKind;
import dev.cloudfl4re.monokit.model.FixtureOptics;
import dev.cloudfl4re.monokit.model.LightingState;
import java.util.HashMap;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

public final class FixtureAnimation {
    private static final double FOLLOW_MAX_RANGE = 64.0;
    private static final double FOLLOW_SMOOTH_TAU = 0.055;
    private static final double FOLLOW_PIVOT_Y = 0.5278;
    private static final double STREAM_TRANSITION_MS = 65.0;
    private static final double MANUAL_TRANSITION_MS = 120.0;

    private static final HashMap<UUID, Transition> TRANSITIONS = new HashMap<>();
    private static final HashMap<UUID, EffectEvaluator.Output> FRAME_OUTPUTS = new HashMap<>();
    private static final HashMap<UUID, FollowSmooth> FOLLOW_SMOOTH = new HashMap<>();
    private static double frameTime;
    private static long lastFrameNanos;
    private static double frameDeltaSec = 1.0 / 60.0;
    private static float partialTick = 1.0f;
    private static double serverTime;
    private static double visibility;

    private FixtureAnimation() {}

    public static void beginFrame() {
        FRAME_OUTPUTS.clear();
        frameTime = ClientTransport.smoothNowMs();
        long nowNanos = System.nanoTime();
        if (lastFrameNanos == 0L) {
            frameDeltaSec = 1.0 / 60.0;
        } else {
            frameDeltaSec = Math.clamp((nowNanos - lastFrameNanos) / 1_000_000_000.0, 0.001, 0.1);
        }
        lastFrameNanos = nowNanos;
        var minecraft = Minecraft.getInstance();
        partialTick = minecraft != null ? minecraft.getTimer().getGameTimeDeltaPartialTick(true) : 1.0f;
        var connection = ClientConnection.current();
        serverTime = connection == null ? frameTime : connection.serverTime();
        visibility = connection == null ? 0 : connection.visibility();
    }

    public static EffectEvaluator.Output evaluate(UUID id) {
        var cached = FRAME_OUTPUTS.get(id);
        if (cached != null) return cached;
        var connection = ClientConnection.current();
        if (connection == null || id == null) return null;
        var received = connection.states().get(id);
        if (received == null) {
            TRANSITIONS.remove(id);
            FOLLOW_SMOOTH.remove(id);
            return null;
        }
        double now = frameTime;
        var transition = TRANSITIONS.get(id);
        if (transition == null) {
            transition = new Transition(received.state(), received.state(), now, 0.0);
            TRANSITIONS.put(id, transition);
        } else if (transition.target().revision() != received.state().revision()) {
            var current = interpolate(transition, now);
            boolean snap = transition.target().effect().holdStrobe() != received.state().effect().holdStrobe()
                    || received.state().effect().instantSwitch();
            double durationMs = snap ? 0.0
                    : (received.state().effect().streamSmooth() ? STREAM_TRANSITION_MS : MANUAL_TRANSITION_MS);
            transition = new Transition(snap ? received.state() : current, received.state(), now, durationMs);
            TRANSITIONS.put(id, transition);
        }
        var interpolated = interpolate(transition, now);
        var output = EffectEvaluator.evaluate(interpolated, serverTime);
        double effBrightness = output.brightness() * visibility;
        double outPan = output.pan();
        double outTilt = output.tilt();
        double outLen = output.length();

        var cf = ClientFixtures.byId(id);
        boolean followActive = cf != null && cf.kind() == FixtureKind.FOLLOW
                && !cf.followTarget().isEmpty()
                && visibility > 0
                && ((received.state().enabled() && received.state().intensity() > 0.001)
                        || received.state().effect().holdStrobe()
                        || effBrightness > 0.001);
        if (followActive) {
            var smooth = FOLLOW_SMOOTH.computeIfAbsent(id, ignored -> new FollowSmooth());
            double targetPan = outPan;
            double targetTilt = outTilt;
            double targetLen = outLen;

            var targetPlayer = findLocalPlayer(cf.followTarget());
            if (targetPlayer != null) {
                var targetPos = targetPlayer.getPosition(partialTick);
                double tx = targetPos.x;
                double ty = targetPos.y + targetPlayer.getBbHeight() * 0.52;
                double tz = targetPos.z;
                var pos = cf.pos();
                var mount = FixtureGeometry.mountAt(pos);
                double px = pos.getX() + 0.5;
                double py = switch (mount) {
                    case CEILING -> pos.getY() + (1.0 - FOLLOW_PIVOT_Y);
                    case WALL -> pos.getY() + 0.5;
                    case FLOOR -> pos.getY() + FOLLOW_PIVOT_Y;
                };
                double pz = pos.getZ() + 0.5;
                double dx = tx - px;
                double dy = ty - py;
                double dz = tz - pz;
                double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (dist > 1e-4 && dist <= FOLLOW_MAX_RANGE) {
                    double horiz = Math.hypot(dx, dz);
                    targetTilt = Math.clamp(Math.toDegrees(Math.atan2(dy, horiz)), -90.0, 90.0);
                    if (horiz > 1e-5) {
                        String facing = cf.facing() == null ? "north" : cf.facing();
                        double worldYaw = Math.toDegrees(Math.atan2(dx, -dz));
                        targetPan = wrap180(worldYaw - FixtureOptics.yaw(facing, 0.0));
                    } else if (smooth.initialized) {
                        targetPan = smooth.pan;
                    }
                    targetLen = Math.clamp(Math.max(outLen, dist + 8.0), 1.0, FOLLOW_MAX_RANGE);
                }
            }

            if (!smooth.initialized) {
                smooth.pan = wrap180(targetPan);
                smooth.tilt = Math.clamp(targetTilt, -90.0, 90.0);
                smooth.length = Math.clamp(targetLen, 1.0, FOLLOW_MAX_RANGE);
                smooth.initialized = true;
            } else {
                double alpha = 1.0 - Math.exp(-frameDeltaSec / FOLLOW_SMOOTH_TAU);
                smooth.pan = wrap180(smooth.pan + wrap180(targetPan - smooth.pan) * alpha);
                smooth.tilt = Math.clamp(smooth.tilt + (targetTilt - smooth.tilt) * alpha, -90.0, 90.0);
                smooth.length = smooth.length + (targetLen - smooth.length) * alpha;
            }
            outPan = smooth.pan;
            outTilt = smooth.tilt;
            outLen = smooth.length;
        } else {
            FOLLOW_SMOOTH.remove(id);
        }

        EffectEvaluator.Output result = (effBrightness == output.brightness()
                && outPan == output.pan() && outTilt == output.tilt() && outLen == output.length())
                ? output
                : new EffectEvaluator.Output(output.color(), effBrightness,
                        outPan, outTilt, output.angle(), outLen,
                        output.beamCount(), output.fanAngle(), output.fanRoll(), output.thickness(),
                        output.laserSheet(), output.flow());
        FRAME_OUTPUTS.put(id, result);
        return result;
    }

    private static Player findLocalPlayer(String targetName) {
        var minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.level == null) return null;
        for (var player : minecraft.level.players()) {
            if (player == null || player.isRemoved()) continue;
            var profile = player.getGameProfile();
            if (profile != null && targetName.equalsIgnoreCase(profile.getName())) {
                return player;
            }
        }
        return null;
    }

    private static LightingState interpolate(Transition transition, double now) {
        var from = transition.from();
        var to = transition.target();
        if (transition.durationMs() <= 0.0 || from == to) return to;
        double t = Math.clamp((now - transition.start()) / transition.durationMs(), 0, 1);
        if (t >= 1) return to;
        double fromIntensity = from.enabled()
                ? from.intensity()
                : (from.effect().holdStrobe() ? (from.intensity() > 0.001 ? from.intensity() : 1.0) : 0);
        double toIntensity = to.enabled()
                ? to.intensity()
                : (to.effect().holdStrobe() ? (to.intensity() > 0.001 ? to.intensity() : 1.0) : 0);
        int color;
        if (fromIntensity <= 0.001 && toIntensity > 0.001) {
            color = to.color();
        } else if (toIntensity <= 0.001 && fromIntensity > 0.001) {
            color = from.color();
        } else {
            int red = Math.clamp((int) Math.round(lerp((from.color() >> 16) & 255, (to.color() >> 16) & 255, t)), 0, 255);
            int green = Math.clamp((int) Math.round(lerp((from.color() >> 8) & 255, (to.color() >> 8) & 255, t)), 0, 255);
            int blue = Math.clamp((int) Math.round(lerp(from.color() & 255, to.color() & 255, t)), 0, 255);
            color = (red << 16) | (green << 8) | blue;
        }
        double intensity = lerp(fromIntensity, toIntensity, t);
        boolean enabled = (from.enabled() || to.enabled()) && (intensity > 0.0005 || to.effect().holdStrobe());
        return new LightingState(enabled, color, intensity,
                lerpAngle(from.pan(), to.pan(), t), lerp(from.tilt(), to.tilt(), t),
                lerp(from.angle(), to.angle(), t), lerp(from.length(), to.length(), t),
                to.beamCount(), lerp(from.fanAngle(), to.fanAngle(), t),
                lerp(from.fanRoll(), to.fanRoll(), t), lerp(from.thickness(), to.thickness(), t),
                to.laserSheet(), to.effect(), to.revision(), to.followTarget());
    }

    private static double lerp(double a, double b, double t) { return a + (b - a) * t; }

    public static double wrap180(double deg) {
        if (!Double.isFinite(deg)) return 0.0;
        double wrapped = ((deg + 180.0) % 360.0 + 360.0) % 360.0 - 180.0;
        return wrapped == -180.0 && deg > 0 ? 180.0 : wrapped;
    }

    public static double lerpAngle(double from, double to, double t) {
        return wrap180(from + wrap180(to - from) * t);
    }

    static void clearFollowSmooth(UUID id) { FOLLOW_SMOOTH.remove(id); }

    public static void remove(UUID id) {
        TRANSITIONS.remove(id);
        FRAME_OUTPUTS.remove(id);
        FOLLOW_SMOOTH.remove(id);
    }

    public static void clear() {
        TRANSITIONS.clear();
        FRAME_OUTPUTS.clear();
        FOLLOW_SMOOTH.clear();
        lastFrameNanos = 0L;
    }

    private record Transition(LightingState from, LightingState target, double start, double durationMs) {}

    private static final class FollowSmooth {
        double pan;
        double tilt;
        double length;
        boolean initialized;
    }
}

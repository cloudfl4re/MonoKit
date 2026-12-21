package dev.cloudfl4re.monokit.model;

public final class EffectEvaluator {
    private static final double EPOCH_MS = 1_700_000_000_000.0;

    private EffectEvaluator() {}

    public static Output evaluate(LightingState state, double timeMs) {
        return evaluateElapsed(state, timeMs - EPOCH_MS);
    }

    public static Output evaluateElapsed(LightingState state, double elapsedMs) {
        var effect = state.effect();
        double ticks = elapsedMs / 50.0;
        double effTick = ticks + effect.delayTicks();

        boolean visible = state.enabled() || effect.holdStrobe();
        if (visible && (effect.strobe() || effect.holdStrobe())) {
            int st = effect.holdStrobe() ? 1 : Math.max(1, effect.strobeTicks());
            long step = (long) Math.floor(effTick);
            if (Math.floorMod(step, 2L * st) >= st) visible = false;
        }
        if (visible && !effect.holdStrobe() && effect.carouselCount() > 0) {
            int ct = Math.max(1, effect.carouselTicks());
            long slot = Math.floorMod(Math.floorDiv((long) Math.floor(ticks), ct), effect.carouselCount());
            if (slot != effect.carouselSlot()) visible = false;
        }
        double baseIntensity = effect.holdStrobe() && state.intensity() <= 0.001 ? 1.0 : state.intensity();
        double brightness = visible ? baseIntensity : 0;
        if (visible && effect.breathe() && !effect.holdStrobe()) {
            double periodTicks = Math.max(0.3, effect.breathePeriod()) * 20.0;
            double wave = 0.5 - 0.5 * Math.cos((effTick / periodTicks) * (2.0 * Math.PI));
            double smooth = wave * wave * (3.0 - 2.0 * wave);
            brightness *= 0.06 + 0.94 * smooth;
        }
        double flowPos = 0.0;
        double flowPeriod = 5.0;
        boolean hasFlowRow = effect.flow() && effect.flowCount() > 1;
        if (hasFlowRow) {
            int n = effect.flowCount();
            int slot = Math.clamp(effect.flowSlot(), 0, n - 1);
            double lit = Math.clamp(effect.flowWidth(), 1.0, 12.0);
            double gap = Math.clamp(effect.flowGap(), 0.5, 12.0);
            flowPeriod = lit + gap;
            double half = (n - 1) * 0.5;
            String dir = effect.flowDirection() == null ? "FORWARD" : effect.flowDirection();
            flowPos = switch (dir) {
                case "REVERSE" -> (n - 1) - slot;
                case "CENTER_OUT" -> Math.abs(slot - half);
                case "CENTER_IN" -> half - Math.abs(slot - half);
                default -> slot;
            };
        }

        boolean flowing = visible && effect.flow() && !effect.holdStrobe();
        if (flowing) {
            double tSec = ticks / 20.0;
            double speed = Math.clamp(effect.flowSpeed(), 0.5, 20.0);
            if (!hasFlowRow) {
                double pulse = 0.5 - 0.5 * Math.cos(tSec * speed * Math.PI);
                double shaped = Math.pow(pulse * pulse * (3.0 - 2.0 * pulse), 0.72);
                brightness *= 0.14 + 0.86 * shaped;
            } else {
                double lit = Math.clamp(effect.flowWidth(), 1.0, 12.0);
                double gap = Math.clamp(effect.flowGap(), 0.5, 12.0);
                double period = lit + gap;
                double head = tSec * speed;
                double behind = ((head - flowPos) % period + period) % period;
                double ahead = period - behind;
                double leadSpan = Math.min(0.55, gap * 0.5);
                double lead = ahead < leadSpan ? Math.pow(smoothstep(leadSpan, 0.0, ahead), 0.72) : 0.0;
                double tailSpan = Math.min(Math.max(0.55, lit * 0.32), 1.8);
                double core = Math.max(0.0, lit - tailSpan);
                double tail;
                if (behind <= core) {
                    tail = 1.0;
                } else if (behind < lit) {
                    double u = (behind - core) / Math.max(1e-4, lit - core);
                    tail = Math.pow(1.0 - u * u, 1.35);
                } else {
                    tail = 0.0;
                }
                brightness *= Math.max(lead, tail);
            }
        }

        int color = state.color();
        if ("HSV_GRADIENT".equals(effect.colorMode())) {
            double spatialOffset = 0.0;
            if (hasFlowRow) {
                double span = Math.max(4.0, Math.min(effect.flowCount(), flowPeriod * 2.0));
                spatialOffset = flowPos * (360.0 / span);
            }
            double hue = (((effTick * effect.hsvSpeed() - spatialOffset + effect.phase()) % 360.0) + 360.0) % 360.0;
            color = hsvToRgb(hue, effect.saturation(), effect.value());
        }

        double pan = state.pan();
        double tilt = state.tilt();
        String movement = effect.movement();
        if ("SWING_YAW".equals(movement)) {
            pan = wrap180(pan + effect.amplitude() * Math.sin(effTick * effect.freq()));
        } else if ("SWING_PITCH".equals(movement)) {
            tilt = Math.clamp(tilt + effect.amplitude() * Math.sin(effTick * effect.freq()), -90, 90);
        } else if ("ROTATE".equals(movement)) {
            double yawRad = Math.toRadians(pan);
            double tiltRad = Math.toRadians(tilt);
            double ax = Math.sin(yawRad) * Math.cos(tiltRad);
            double ay = Math.sin(tiltRad);
            double az = -Math.cos(yawRad) * Math.cos(tiltRad);

            double ux, uy, uz;
            if (Math.abs(ay) < 0.99) {
                ux = az; uy = 0; uz = -ax;
            } else {
                ux = -ay; uy = ax; uz = 0;
            }
            double uLen = Math.sqrt(ux * ux + uy * uy + uz * uz);
            ux /= uLen; uy /= uLen; uz /= uLen;
            double vx = ay * uz - az * uy;
            double vy = az * ux - ax * uz;
            double vz = ax * uy - ay * ux;

            double phi = Math.toRadians(((effTick * effect.rotateSpeed()) % 360.0 + 360.0) % 360.0);
            double theta = Math.toRadians(effect.amplitude());
            double ct = Math.cos(theta), st = Math.sin(theta);
            double cp = Math.cos(phi), sp = Math.sin(phi);
            double dx = ct * ax + st * (cp * ux + sp * vx);
            double dy = ct * ay + st * (cp * uy + sp * vy);
            double dz = ct * az + st * (cp * uz + sp * vz);
            double dLen = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dLen > 1e-6) {
                dx /= dLen; dy /= dLen; dz /= dLen;
                tilt = Math.toDegrees(Math.asin(Math.clamp(dy, -1, 1)));
                pan = Math.toDegrees(Math.atan2(dx, -dz));
            }
        }

        return new Output(color, brightness, pan, tilt, state.angle(), state.length(),
                state.beamCount(), state.fanAngle(), state.fanRoll(), state.thickness(), state.laserSheet(), flowing);
    }

    private static double smoothstep(double edge0, double edge1, double x) {
        double t = Math.clamp((x - edge0) / (edge1 - edge0), 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    private static double wrap180(double deg) {
        double wrapped = ((deg + 180.0) % 360.0 + 360.0) % 360.0 - 180.0;
        return wrapped == -180.0 && deg > 0 ? 180.0 : wrapped;
    }

    public static int hsvToRgb(double hDeg, double s, double v) {
        double h = ((hDeg % 360.0) + 360.0) % 360.0 / 60.0;
        double c = v * s;
        double x = c * (1 - Math.abs((h % 2) - 1));
        double r = 0, g = 0, b = 0;
        if (h < 1) { r = c; g = x; }
        else if (h < 2) { r = x; g = c; }
        else if (h < 3) { g = c; b = x; }
        else if (h < 4) { g = x; b = c; }
        else if (h < 5) { r = x; b = c; }
        else { r = c; b = x; }
        double m = v - c;
        int ri = Math.clamp((int) Math.round((r + m) * 255), 0, 255);
        int gi = Math.clamp((int) Math.round((g + m) * 255), 0, 255);
        int bi = Math.clamp((int) Math.round((b + m) * 255), 0, 255);
        return (ri << 16) | (gi << 8) | bi;
    }

    public record Output(
            int color, double brightness, double pan, double tilt,
            double angle, double length,
            int beamCount, double fanAngle, double fanRoll, double thickness, boolean laserSheet,
            boolean flow) {}
}

package dev.cloudfl4re.monokit.client;

import dev.cloudfl4re.monokit.items.FixturePlacement;
import dev.cloudfl4re.monokit.model.EffectEvaluator;
import dev.cloudfl4re.monokit.model.FixtureKind;
import dev.cloudfl4re.monokit.model.FixtureOptics;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

public final class FixtureGeometry {
    private static final EffectEvaluator.Output FIXED_ORIGIN_STATE =
            new EffectEvaluator.Output(0, 0, 0, 0, 0, 0, 1, 0, 0, 0, false, false);
    private static final String[] KIND_NAMES;
    private static final float[] ORIGIN_PT_SCRATCH = new float[2];

    static {
        var kinds = FixtureKind.values();
        KIND_NAMES = new String[kinds.length];
        for (int i = 0; i < kinds.length; i++) {
            KIND_NAMES[i] = kinds[i].name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    private FixtureGeometry() {}

    private static String kind(ClientFixture fixture) {
        return KIND_NAMES[fixture.kind().ordinal()];
    }

    public static Vec3 direction(ClientFixture fixture, EffectEvaluator.Output state) {
        var p = FixtureOptics.direction(fixture.facing(), state);
        return new Vec3(p.x(), p.y(), p.z());
    }

    public static int emitterCount(ClientFixture fixture) {
        return FixtureOptics.count(kind(fixture));
    }

    public static double beamRadiusAt(double apertureRadius, double angle, double distance) {
        return apertureRadius + distance * beamSlope(angle);
    }

    static double beamSlope(double angle) {
        return Math.tan(Math.toRadians(angle * 0.5));
    }

    public static void computeArticulation(FixturePlacement.Mount mount, EffectEvaluator.Output state,
                                           float neutralTilt, float[] outPanTilt) {
        double pan = state == null ? 0.0 : state.pan();
        double tilt = state == null ? 0.0 : state.tilt();
        if (mount == FixturePlacement.Mount.CEILING) {
            outPanTilt[0] = (float) -pan;
            outPanTilt[1] = neutralTilt - (float) tilt;
            return;
        }
        if (mount == FixturePlacement.Mount.WALL) {
            if (Math.abs(pan) < 1e-4 && Math.abs(tilt) < 1e-4) {
                outPanTilt[0] = 0f;
                outPanTilt[1] = 0f;
                return;
            }
            double pr = Math.toRadians(pan);
            double tr = Math.toRadians(tilt);
            double dx = Math.sin(pr) * Math.cos(tr);
            double dy = Math.sin(tr);
            double dz = -Math.cos(pr) * Math.cos(tr);
            if (Math.abs(dy) < 1e-4) {
                outPanTilt[0] = -90f;
                outPanTilt[1] = (float) Math.toDegrees(Math.atan2(dx, -dz));
            } else if (Math.abs(dx) < 1e-4) {
                outPanTilt[0] = 0f;
                outPanTilt[1] = (float) Math.toDegrees(Math.atan2(dy, -dz));
            } else {
                outPanTilt[1] = (float) Math.toDegrees(Math.acos(Math.clamp(-dz, -1.0, 1.0)));
                outPanTilt[0] = (float) Math.toDegrees(Math.atan2(-dx, dy));
            }
            return;
        }
        outPanTilt[0] = (float) pan;
        outPanTilt[1] = neutralTilt + (float) tilt;
    }

    public static Vec3 origin(ClientFixture fixture, EffectEvaluator.Output state, int emitter) {
        var pos = fixture.pos();
        var mount = mountAt(pos);
        String k = kind(fixture);
        if (mount == FixturePlacement.Mount.FLOOR) {
            var originState = fixture.kind() == FixtureKind.LASER ? FIXED_ORIGIN_STATE : state;
            var p = FixtureOptics.origin(k, fixture.facing(), pos.getX(), pos.getY(), pos.getZ(), originState, emitter);
            return new Vec3(p.x(), p.y(), p.z());
        }

        double[] source = FixtureOptics.rawEmitter(k, emitter);
        double[] pivot = FixtureOptics.pivot(k);
        double fx, fy, fz;
        if (fixture.kind() == FixtureKind.LASER) {
            double tilt = Math.toRadians(FixtureOptics.neutralTilt(k));
            double lx = source[0];
            double ly = (source[1] - pivot[1]) * Math.cos(tilt) - (source[2] - pivot[2]) * Math.sin(tilt) + pivot[1];
            double lz = (source[1] - pivot[1]) * Math.sin(tilt) + (source[2] - pivot[2]) * Math.cos(tilt) + pivot[2];
            fx = lx;
            if (mount == FixturePlacement.Mount.WALL) {
                fy = ly + FixturePlacement.LASER_WALL_DY;
                fz = lz + FixturePlacement.LASER_WALL_DZ;
            } else {
                fy = ly + FixturePlacement.LASER_CEILING_DY;
                fz = lz;
            }
        } else {
            float[] pt = ORIGIN_PT_SCRATCH;
            computeArticulation(mount, state, (float) FixtureOptics.neutralTilt(k), pt);
            double tiltRad = Math.toRadians(pt[1]);
            double lx = source[0];
            double ly = (source[1] - pivot[1]) * Math.cos(tiltRad) - (source[2] - pivot[2]) * Math.sin(tiltRad) + pivot[1];
            double lz = (source[1] - pivot[1]) * Math.sin(tiltRad) + (source[2] - pivot[2]) * Math.cos(tiltRad) + pivot[2];
            double panRad = Math.toRadians(-pt[0]);
            double mx = lx * Math.cos(panRad) + lz * Math.sin(panRad);
            double my = ly;
            double mz = -lx * Math.sin(panRad) + lz * Math.cos(panRad);
            if (mount == FixturePlacement.Mount.WALL) {
                fx = mx;
                fy = 0.5 + mz;
                fz = 0.5 - my;
            } else {
                fx = -mx;
                fy = 1.0 - my;
                fz = mz;
            }
        }

        double yaw = -Math.toRadians(FixtureOptics.yaw(fixture.facing(), 0));
        double wx = pos.getX() + 0.5 + fx * Math.cos(yaw) + fz * Math.sin(yaw);
        double wy = pos.getY() + fy;
        double wz = pos.getZ() + 0.5 - fx * Math.sin(yaw) + fz * Math.cos(yaw);
        return new Vec3(wx, wy, wz);
    }

    static FixturePlacement.Mount mountAt(BlockPos pos) {
        var level = Minecraft.getInstance().level;
        if (level == null) return FixturePlacement.Mount.FLOOR;
        var state = BeamOcclusion.getBlockStateFast(level, pos.getX(), pos.getY(), pos.getZ());
        return state != null && state.hasProperty(FixturePlacement.MOUNT)
                ? state.getValue(FixturePlacement.MOUNT)
                : FixturePlacement.Mount.FLOOR;
    }
}

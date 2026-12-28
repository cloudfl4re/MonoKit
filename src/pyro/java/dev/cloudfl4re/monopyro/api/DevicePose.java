package dev.cloudfl4re.monopyro.api;

import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;

public final class DevicePose {
    public record Articulation(Quaterniond mountRot, double baseLocalYawDeg, double panLocalYawDeg,
                               double headLocalTiltDeg) {}

    private static final Map<DeviceKind, Vec3> PIVOTS = Map.of(
            DeviceKind.FLAME, new Vec3(.5, 8.05 / 16.0, .5),
            DeviceKind.TRIPLE_FLAME, new Vec3(.5, 8.95 / 16.0, .5),
            DeviceKind.SPARK, new Vec3(.5, 8.85 / 16.0, .5),
            DeviceKind.SMOKE, new Vec3(.5, 14.30 / 16.0, .5),
            DeviceKind.CONFETTI, new Vec3(.5, 11.85 / 16.0, 5.55 / 16.0),
            DeviceKind.FIREWORK, new Vec3(.5, 9.05 / 16.0, .5));

    public static final double TRIPLE_SPACING = 0.68 * (8 - 2.73 + 1.34 * Math.sin(Math.toRadians(22.5))) / 16;
    public static final double TRIPLE_DROP = 0.68 * (14 - 11.81 - 1.34 * Math.cos(Math.toRadians(22.5))) / 16;

    private DevicePose() {}

    public static boolean hasPan(DeviceKind kind) {
        return kind != DeviceKind.CONFETTI;
    }

    public static Vec3 pivot(DeviceKind kind) {
        return PIVOTS.get(kind);
    }

    public static Vec3 muzzle(DeviceKind kind) {
        return new Vec3(kind == DeviceKind.FLAME ? 8.18 / 16.0 : .5, kind.outlet(), pivot(kind).z);
    }

    public static Articulation articulate(DeviceKind kind, DeviceMount mount, Direction facing, float yaw, float tilt) {
        Direction safeFacing = facing == null ? Direction.fromYRot(yaw) : facing;
        double baseYaw = safeFacing.toYRot();
        boolean fixedBase = hasPan(kind);
        return switch (mount) {
            case FLOOR -> {
                double pan = 180.0 - yaw;
                yield new Articulation(new Quaterniond(), fixedBase ? 180.0 - baseYaw : pan, pan, -tilt);
            }
            case CEILING -> new Articulation(new Quaterniond().rotateX(Math.PI),
                    fixedBase ? baseYaw : yaw, yaw, -(180.0 - tilt));
            case WALL -> {
                Quaterniond mountRot = new Quaterniond().rotationY(Math.toRadians(180.0 - baseYaw))
                        .rotateX(Math.toRadians(-90.0));
                double heading = Math.toRadians(yaw), inclination = Math.toRadians(tilt);
                Vector3d targetDir = new Vector3d(-Math.sin(heading) * Math.sin(inclination),
                        Math.cos(inclination), Math.cos(heading) * Math.sin(inclination));
                Vector3d localDir = new Vector3d(targetDir);
                mountRot.invert(new Quaterniond()).transform(localDir);
                double localTilt = Math.toDegrees(Math.acos(Math.clamp(localDir.y, -1.0, 1.0)));
                double horiz = Math.hypot(localDir.x, localDir.z);
                double localPan = horiz > 1e-5 ? Math.toDegrees(Math.atan2(-localDir.x, -localDir.z)) : 0.0;
                yield new Articulation(mountRot, fixedBase ? 0.0 : localPan, localPan, -localTilt);
            }
        };
    }

    public static Vec3 origin(BlockPos pos, DeviceKind kind, Settings settings) {
        return origin(pos, kind, settings.mount(), settings.facingFromYaw(), settings.yaw(), settings.tilt());
    }

    public static Vec3 origin(BlockPos pos, DeviceKind kind, DeviceMount mount, float yaw, float tilt) {
        return origin(pos, kind, mount, Direction.fromYRot(yaw), yaw, tilt);
    }

    public static Vec3 origin(BlockPos pos, DeviceKind kind, DeviceMount mount, Direction facing, float yaw, float tilt) {
        Articulation art = articulate(kind, mount, facing, yaw, tilt);
        Vec3 p = muzzle(kind);
        Vec3 pv = pivot(kind);
        Vector3d v = new Vector3d(p.x - pv.x, p.y - pv.y, p.z - pv.z);
        new Quaterniond().rotateX(Math.toRadians(art.headLocalTiltDeg())).transform(v);
        v.add(pv.x, pv.y, pv.z);
        v.sub(0.5, 0.0, 0.5);
        new Quaterniond().rotationY(Math.toRadians(art.panLocalYawDeg())).transform(v);
        v.add(0.5, 0.0, 0.5);
        v.sub(0.5, 0.5, 0.5);
        art.mountRot().transform(v);
        v.add(0.5, 0.5, 0.5);
        return new Vec3(pos.getX() + v.x, pos.getY() + v.y, pos.getZ() + v.z);
    }

    public static Vec3 headSide(DeviceKind kind, DeviceMount mount, Direction facing, float yaw, float tilt) {
        Articulation art = articulate(kind, mount, facing, yaw, tilt);
        Vector3d v = new Vector3d(1, 0, 0);
        new Quaterniond().rotateX(Math.toRadians(art.headLocalTiltDeg())).transform(v);
        new Quaterniond().rotationY(Math.toRadians(art.panLocalYawDeg())).transform(v);
        art.mountRot().transform(v);
        return new Vec3(v.x, v.y, v.z).normalize();
    }
}

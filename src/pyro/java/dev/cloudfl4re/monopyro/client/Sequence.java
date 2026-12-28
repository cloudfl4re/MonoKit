package dev.cloudfl4re.monopyro.client;

import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.DeviceMount;
import dev.cloudfl4re.monopyro.api.DevicePose;
import dev.cloudfl4re.monopyro.api.Settings;
import dev.cloudfl4re.monopyro.block.DeviceBlock;
import dev.cloudfl4re.monopyro.block.DeviceEntity;
import dev.cloudfl4re.monopyro.net.Shot;
import java.util.SplittableRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

abstract class Sequence {
    final Shot shot;
    Settings settings;
    final int detail;
    final PyroPool pool;
    Vec3 origin;
    Vec3 axis;
    Vec3 side;
    Vec3 wingSide;
    Vec3 transverse;
    private DeviceMount mount;
    private Direction facing;
    private float yaw;
    private float tilt;
    final SplittableRandom random;
    int age;

    Sequence(Shot shot, int detail, PyroPool pool) {
        this.shot = shot;
        this.pool = pool;
        this.detail = detail;
        settings = shot.settings();
        random = new SplittableRandom(shot.seed());
        alignMuzzle();
    }

    final void alignMuzzle() {
        var nextMount = settings.mount();
        var nextFacing = shot.facing();
        float nextYaw = settings.yaw(), nextTilt = settings.tilt();
        var level = Minecraft.getInstance().level;
        if (level.getBlockEntity(shot.pos()) instanceof DeviceEntity device && device.kind() == shot.kind()) {
            device.updatePose(0);
            nextMount = device.settings().mount();
            nextFacing = device.getBlockState().getValue(DeviceBlock.FACING);
            nextYaw = device.smoothYaw();
            nextTilt = device.smoothTilt();
        }
        if (mount == nextMount && facing == nextFacing && yaw == nextYaw && tilt == nextTilt) return;
        mount = nextMount;
        facing = nextFacing;
        yaw = nextYaw;
        tilt = nextTilt;
        origin = DevicePose.origin(shot.pos(), shot.kind(), mount, facing, yaw, tilt);
        if (shot.kind() == DeviceKind.TRIPLE_FLAME) {
            wingSide = DevicePose.headSide(shot.kind(), mount, facing, yaw, tilt);
        }
        orient(yaw, tilt);
    }

    final void orient(double degrees, double inclination) {
        double yaw = Math.toRadians(degrees), tilt = Math.toRadians(inclination);
        axis = new Vec3(-Math.sin(yaw) * Math.sin(tilt), Math.cos(tilt), Math.cos(yaw) * Math.sin(tilt));
        side = new Vec3(Math.cos(yaw), 0, Math.sin(yaw));
        transverse = (wingSide == null ? side : wingSide).cross(axis);
    }

    void emit(ParticleLayer layer, Vec3 localPos, Vec3 velocity, double size, double life,
              int rgb, double intensity, double alpha, long seed) {
        pool.emit(layer, origin, localPos, velocity, size, life, rgb, intensity, alpha, seed,
                this instanceof SmokeSequence smoke ? smoke : null);
    }

    Vec3 radial(double angle) {
        return side.scale(Math.cos(angle)).add(transverse.scale(Math.sin(angle)));
    }

    static int mix(int a, int b, double amount) {
        int result = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            int x = a >> shift & 255, y = b >> shift & 255;
            result |= (int) (x + (y - x) * amount) << shift;
        }
        return result;
    }

    boolean advance(PyroAudio audio) {
        if (!frame(age, audio)) return false;
        age++;
        return true;
    }

    abstract boolean frame(int age, PyroAudio audio);
}

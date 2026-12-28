package dev.cloudfl4re.monopyro.net;

import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.DeviceMount;
import dev.cloudfl4re.monopyro.api.DevicePose;
import dev.cloudfl4re.monopyro.api.Settings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;

public record Shot(BlockPos pos, DeviceKind kind, Settings settings, long seed, Direction facing, DeviceMount mount) {
    public Vec3 origin() {
        return DevicePose.origin(pos, kind, mount, facing, settings.yaw(), settings.tilt());
    }

    void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
        buf.writeEnum(kind);
        settings.write(buf);
        buf.writeLong(seed);
        buf.writeEnum(facing);
        buf.writeEnum(mount);
    }

    static Shot read(FriendlyByteBuf buf) {
        return new Shot(buf.readBlockPos(), buf.readEnum(DeviceKind.class), Settings.read(buf), buf.readLong(),
                buf.readEnum(Direction.class), buf.readEnum(DeviceMount.class));
    }
}

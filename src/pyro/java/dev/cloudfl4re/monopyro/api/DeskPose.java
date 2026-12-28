package dev.cloudfl4re.monopyro.api;

import net.minecraft.nbt.CompoundTag;
import org.joml.Quaternionf;

public record DeskPose(double x, double y, double z, float qx, float qy, float qz, float qw) {
    public CompoundTag tag() {
        var tag = new CompoundTag();
        tag.putDouble("x", x);
        tag.putDouble("y", y);
        tag.putDouble("z", z);
        tag.putFloat("qx", qx);
        tag.putFloat("qy", qy);
        tag.putFloat("qz", qz);
        tag.putFloat("qw", qw);
        return tag;
    }

    public static DeskPose read(CompoundTag tag) {
        double x = tag.getDouble("x"), y = tag.getDouble("y"), z = tag.getDouble("z");
        Quaternionf q = new Quaternionf(tag.getFloat("qx"), tag.getFloat("qy"), tag.getFloat("qz"), tag.getFloat("qw"));
        if (!Double.isFinite(x + y + z) || Math.abs(x) > 30000000 || Math.abs(z) > 30000000 || Math.abs(y) > 4096
                || !Float.isFinite(q.lengthSquared()) || q.lengthSquared() < .01f) throw new IllegalArgumentException();
        q.normalize();
        return new DeskPose(x, y, z, q.x, q.y, q.z, q.w);
    }
}

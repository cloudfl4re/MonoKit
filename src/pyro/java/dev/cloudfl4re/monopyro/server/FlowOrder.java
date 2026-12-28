package dev.cloudfl4re.monopyro.server;

import dev.cloudfl4re.monopyro.api.ShowMode;
import dev.cloudfl4re.monopyro.block.DeviceEntity;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;

final class FlowOrder {
    private FlowOrder() {}

    static List<List<UUID>> steps(List<DeviceEntity> devices, ShowMode mode) {
        if (devices.isEmpty()) return List.of();
        Vec3 axis = axis(devices);
        double[] positions = new double[devices.size()];
        for (int i = 0; i < devices.size(); i++) {
            positions[i] = Vec3.atCenterOf(devices.get(i).getBlockPos()).dot(axis);
        }
        double[] sorted = positions.clone();
        Arrays.sort(sorted);
        double min = sorted[0];
        double span = sorted[sorted.length - 1] - min;
        double[] gaps = new double[positions.length];
        int n = 0;
        double last = min;
        for (double distance : sorted) {
            if (distance - last > .25) {
                gaps[n++] = distance - last;
                last = distance;
            }
        }
        Arrays.sort(gaps, 0, n);
        int end = n == 0 ? 0 : Math.max(1, (int) Math.round(span / Math.max(.5, gaps[n / 2])));
        var rows = new TreeMap<Integer, List<UUID>>();
        for (int i = 0; i < devices.size(); i++) {
            int slot = end == 0 ? 0 : (int) Math.round((positions[i] - min) * end / span);
            int step = switch (mode) {
                case FORWARD -> slot;
                case REVERSE -> end - slot;
                case CENTER_OUT -> Math.abs(2 * slot - end);
                case CENTER_IN -> end - Math.abs(2 * slot - end);
                default -> throw new IllegalArgumentException();
            };
            rows.computeIfAbsent(step, ignored -> new ArrayList<>()).add(devices.get(i).id());
        }
        return List.copyOf(rows.values());
    }

    private static Vec3 axis(List<DeviceEntity> devices) {
        Vec3 sum = Vec3.ZERO;
        Vec3 min = Vec3.atCenterOf(devices.getFirst().getBlockPos()), max = min;
        for (var device : devices) {
            Vec3 pos = Vec3.atCenterOf(device.getBlockPos());
            sum = sum.add(pos);
            min = new Vec3(Math.min(min.x, pos.x), Math.min(min.y, pos.y), Math.min(min.z, pos.z));
            max = new Vec3(Math.max(max.x, pos.x), Math.max(max.y, pos.y), Math.max(max.z, pos.z));
        }
        Vec3 center = sum.scale(1.0 / devices.size());
        Vec3 span = max.subtract(min);
        double xx = 0, yy = 0, zz = 0, xy = 0, xz = 0, yz = 0;
        for (var device : devices) {
            Vec3 d = Vec3.atCenterOf(device.getBlockPos()).subtract(center);
            xx += d.x * d.x;
            yy += d.y * d.y;
            zz += d.z * d.z;
            xy += d.x * d.y;
            xz += d.x * d.z;
            yz += d.y * d.z;
        }
        Vec3 axis = dominant(span);
        for (int i = 0; i < 8; i++) {
            Vec3 next = new Vec3(xx * axis.x + xy * axis.y + xz * axis.z,
                    xy * axis.x + yy * axis.y + yz * axis.z, xz * axis.x + yz * axis.y + zz * axis.z);
            if (next.lengthSqr() < 1e-12) break;
            axis = next.normalize();
        }
        Vec3 direction = dominant(axis);
        double major = axis.dot(direction);
        if (Math.abs(major) >= .82) return direction;
        return major < 0 ? axis.reverse() : axis;
    }

    private static Vec3 dominant(Vec3 v) {
        double x = Math.abs(v.x), y = Math.abs(v.y), z = Math.abs(v.z);
        if (x >= y && x >= z) return new Vec3(1, 0, 0);
        return z >= y ? new Vec3(0, 0, 1) : new Vec3(0, 1, 0);
    }
}

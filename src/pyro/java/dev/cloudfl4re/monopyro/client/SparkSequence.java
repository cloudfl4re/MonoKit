package dev.cloudfl4re.monopyro.client;

import dev.cloudfl4re.monopyro.net.Shot;
import net.minecraft.world.phys.Vec3;

import static dev.cloudfl4re.monopyro.client.ParticleLayer.*;

final class SparkSequence extends JetSequence {
    private double streams = .5;
    private double flecks = .5;
    private double glints = .5;

    private record Trajectory(int ticks, double speed, double drop) {}

    SparkSequence(Shot shot, int detail, PyroPool pool) {
        super(shot, detail, pool);
    }

    @Override
    boolean jetFrame(int age) {
        Trajectory rain = trajectory(SPARK_FLECK);
        if (age >= sprayTicks + rain.ticks) return false;
        if (strength <= 0) return true;
        boolean classic = settings.color() < 0;
        int hot = classic ? 0xfffbe8 : mix(color, 0xffffff, .81);
        int bright = classic ? 0xffe082 : mix(color, 0xffffff, .27);
        int amber = classic ? 0xff8c1a : color;
        double rate = strength * (detail == 2 ? 1 : detail == 1 ? .62 : .32);
        if (age < sprayTicks) {
            double glow = Math.min(1, strength);
            emit(FLASH, axis.scale(.07), Vec3.ZERO, random.nextDouble(.39, .55), 2.5,
                    bright, 1.15, .52 * glow, random.nextLong());
            emit(CORE, Vec3.ZERO, axis.scale(.12), .115, 2.4, hot, 1.45, .86 * glow, random.nextLong());
            Trajectory stream = trajectory(SPARK_STREAM);
            streams += 12 * rate;
            int count = (int) streams;
            streams -= count;
            for (int i = 0; i < count; i++) {
                Vec3 outward = radial(random.nextDouble(Math.TAU));
                double speed = stream.speed * (i == 0 ? 1 : random.nextDouble(.81, 1));
                Vec3 velocity = diverge(outward, random.nextDouble(4, 8), speed);
                emit(SPARK_STREAM, outward.scale(random.nextDouble(.012, .054)), velocity,
                        random.nextDouble(.038, .062), stream.ticks * random.nextDouble(1.04, 1.30),
                        i % 4 == 0 ? bright : hot, random.nextDouble(1.48, 2.05), .92, random.nextLong());
            }
            flecks += 3.2 * rate;
            count = (int) flecks;
            flecks -= count;
            for (int i = 0; i < count; i++) {
                Vec3 outward = radial(random.nextDouble(Math.TAU));
                Vec3 velocity = diverge(outward, random.nextDouble(8, 17), rain.speed * random.nextDouble(.78, 1.10));
                double life = rain.ticks * random.nextDouble(1.52, 2.10);
                emit(SPARK_FLECK, outward.scale(.04), velocity, random.nextDouble(.045, .084), life,
                        random.nextBoolean() ? bright : color, random.nextDouble(1.35, 1.96), .94, random.nextLong());
            }
        }
        if (age >= rain.ticks) {
            glints += 1.65 * rate;
            int count = (int) glints;
            glints -= count;
            Vec3 crown = axis.scale(reach + rain.drop * axis.y).add(0, -rain.drop, 0);
            for (int i = 0; i < count; i++) {
                Vec3 outward = radial(random.nextDouble(Math.TAU));
                Vec3 point = crown.scale(random.nextDouble(.76, 1.03)).add(outward.scale(reach * random.nextDouble(.08, .34)));
                Vec3 velocity = outward.scale(random.nextDouble(.022, .072)).add(0, random.nextDouble(-.064, .055), 0);
                emit(random.nextBoolean() ? DUST : EMBER, point, velocity, random.nextDouble(.048, .102),
                        random.nextDouble(2.2, 5.2), random.nextBoolean() ? hot : amber, 1.95, .96, random.nextLong());
            }
        }
        return true;
    }

    private Vec3 diverge(Vec3 outward, double angle, double speed) {
        return axis.scale(speed).add(outward.scale(speed * Math.tan(Math.toRadians(angle))));
    }

    private Trajectory trajectory(ParticleLayer layer) {
        double friction = layer.friction;
        double terminal = layer.gravityPerTick * friction / (1 - friction);
        int ticks = 1;
        double drag = friction, distanceFactor = 1;
        while ((reach + terminal * ticks) * drag > terminal * distanceFactor) {
            ticks++;
            distanceFactor += drag;
            drag *= friction;
        }
        if (axis.y < 1) {
            ticks = (int) Math.round(ticks * (.54 + .46 * Math.max(0, axis.y)));
            distanceFactor = (1 - Math.pow(friction, ticks)) / (1 - friction);
        }
        double drop = terminal * (ticks - distanceFactor);
        double speed = (reach + drop * axis.y) / distanceFactor;
        return new Trajectory(ticks, speed, drop);
    }
}

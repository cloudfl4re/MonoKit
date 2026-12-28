package dev.cloudfl4re.monopyro.client;

import dev.cloudfl4re.monopyro.api.BurstShape;
import dev.cloudfl4re.monopyro.audio.StageSounds;
import dev.cloudfl4re.monopyro.net.Shot;
import java.util.SplittableRandom;
import net.minecraft.world.phys.Vec3;

import static dev.cloudfl4re.monopyro.client.ParticleLayer.*;

final class FireworkSequence extends Sequence {
    private static final int[] PALETTE = {0xffbe53, 0xffdc8c, 0xffebce, 0xffcb68, 0xfffaf0, 0xffbf66, 0xff5669, 0x72bdff, 0xdb9fff};
    private final int flight;
    static final float DRAG = .976f;
    private final Vec3 initialVelocity;
    private final Vec3 apex;
    private final int primary;
    private final int secondary;
    private final BurstShape shape;
    private final double radius;
    private final double ringAngle;
    private final Vec3 ringX;
    private final Vec3 ringY;

    FireworkSequence(Shot shot, int detail, PyroPool pool) {
        super(shot, detail, pool);
        double distance = settings.length() * random.nextDouble(.96, 1.04);
        flight = (int) Math.round((10 + Math.sqrt(distance) * 2.9) * random.nextDouble(.95, 1.05));
        apex = axis.scale(distance).add(radial(random.nextDouble(6.284)).scale(distance * random.nextDouble(.004, .033)));
        initialVelocity = apex.scale((1 - DRAG) / (1 - Math.pow(DRAG, flight)));
        primary = settings.color() < 0 ? PALETTE[random.nextInt(PALETTE.length)] : settings.color();
        secondary = mix(primary, 0xfffaed, random.nextDouble(.34, .83));
        shape = settings.shape() == BurstShape.RANDOM ? BurstShape.values()[random.nextInt(1, 4)] : settings.shape();
        radius = settings.diameter() * random.nextDouble(.46, .54);
        ringAngle = random.nextDouble(Math.PI * 2);
        double azimuth = Math.toRadians(settings.yaw()) + random.nextDouble(-.38, .38);
        double tilt = random.nextDouble(.31, .70);
        ringX = new Vec3(Math.cos(azimuth), 0, Math.sin(azimuth));
        ringY = new Vec3(-Math.sin(azimuth) * Math.sin(tilt), Math.cos(tilt), Math.cos(azimuth) * Math.sin(tilt));
    }

    @Override
    boolean frame(int age, PyroAudio audio) {
        if (age == 0) {
            audio.hit(StageSounds.FIREWORK_LAUNCH.get(), origin, .85f, shot.seed());
            emit(COMET, Vec3.ZERO, initialVelocity, .39, flight + .5, mix(primary, secondary, .36), 1.7, .95, random.nextLong());
            emit(FLASH, Vec3.ZERO, axis.scale(.15), 1.65, 5, secondary, 1.50, .74, random.nextLong());
        }
        if (age < flight) {
            ascent(age);
        } else if (age == flight) {
            audio.hit(StageSounds.FIREWORK_BURST.get(), origin.add(apex), .95f, ~shot.seed());
            burst();
        }
        return age <= flight;
    }

    private void ascent(int age) {
        SplittableRandom r = new SplittableRandom(shot.seed() + age * 731L);
        double u = age / (double) flight;
        double drag = Math.pow(DRAG, age);
        Vec3 position = initialVelocity.scale((1 - drag) / (1 - DRAG));
        Vec3 velocity = initialVelocity.scale(drag);
        emit(FLASH, position, velocity.scale(.62), .92 * (1 - u * .35), 4, primary, 1.10, .38, r.nextLong());
        for (int i = 0; i < 2 + detail * 2; i++) {
            var scatter = radial(age * 1.37 + i * 2.4).scale(r.nextDouble(.01, .08));
            emit(DUST, position.add(velocity.scale(r.nextDouble())), scatter.add(velocity.scale(.08)),
                    r.nextDouble(.078, .15), r.nextDouble(5, 14), secondary, 1.8, 1, r.nextLong());
        }
        if (detail == 2 && age % 3 == 0) {
            emit(PLUME, position, axis.scale(.045), .94, 17, 0x9d9b98, .93, .13, r.nextLong());
        }
    }

    private void burst() {
        emit(FLASH, apex, Vec3.ZERO, radius * .63, 6, secondary, 1.8, .84, random.nextLong());
        emit(FLASH, apex, Vec3.ZERO, radius * 1.6, 13, primary, .69, .27, random.nextLong());
        boolean willow = shape == BurstShape.WILLOW;
        boolean ring = shape == BurstShape.RING;
        int count = ring ? 102 : willow ? 132 : 186;
        int stride = detail == 2 ? 1 : detail == 1 ? 2 : 3;
        double speed = radius * .045 / (1 - Math.pow(.955, willow ? 42 : 26));
        for (int i = 0; i < count; i++) {
            if (i % stride != 0) continue;
            SplittableRandom r = new SplittableRandom(shot.seed() ^ (i + 7L) * 0xd6e8feb86659fd93L);
            Vec3 direction = direction(i, count, r);
            double lifespan = willow ? r.nextDouble(39, 57) : r.nextDouble(20, 33);
            int color = i % 5 == 0 || r.nextDouble() < .13 ? secondary : mix(primary, secondary, r.nextDouble(.0, .18));
            var v = direction.scale(speed * r.nextDouble(ring ? .96 : .88, 1.08));
            if (willow) v = v.add(0, .12, 0);
            emit(willow ? WILLOW : STAR, apex, v, r.nextDouble(.20, .33) * (1 + (2 - detail) * .27),
                    lifespan, color, r.nextDouble(1.1, 1.72), .96, r.nextLong());
            if (detail > 0 && i % 3 == 0) {
                emit(DUST, apex, v.scale(r.nextDouble(.3, .97)), r.nextDouble(.14, .27),
                        lifespan * r.nextDouble(.48, 1.05), secondary, 1.5, 1, r.nextLong());
            }
        }
        if (detail == 2) {
            for (int i = 0; i < 5; i++) {
                Vec3 v = direction(i, 5, random).scale(.12);
                emit(PLUME, apex, v, radius * .52, 32, 0xb6a9a2, .85, .09, random.nextLong());
            }
        }
    }

    private Vec3 direction(int i, int count, SplittableRandom r) {
        if (shape == BurstShape.RING) {
            double a = ringAngle + 2 * Math.PI * (i + r.nextDouble(-.2, .2)) / count;
            return ringX.scale(Math.cos(a)).add(ringY.scale(Math.sin(a)))
                    .add(ringX.cross(ringY).scale(r.nextDouble(-.05, .05))).normalize();
        }
        double y = 1 - 2 * (i + .5) / count;
        if (shape == BurstShape.WILLOW) y = .4 + .6 * y;
        double a = ringAngle + i * 2.39996323 + r.nextDouble(-.085, .085);
        double horizontal = Math.sqrt(1 - y * y);
        return new Vec3(Math.cos(a) * horizontal, y, Math.sin(a) * horizontal);
    }
}

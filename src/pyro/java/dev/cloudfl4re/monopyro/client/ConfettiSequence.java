package dev.cloudfl4re.monopyro.client;

import dev.cloudfl4re.monopyro.net.Shot;
import net.minecraft.util.Mth;

import static dev.cloudfl4re.monopyro.client.ParticleLayer.*;

final class ConfettiSequence extends JetSequence {
    private static final int[] PALETTE = {
            0xff385e, 0xff872c, 0xffd523, 0x85ed38, 0x18e59b, 0x24d9ff, 0x426aff, 0xb55aff, 0xff47bf
    };
    private double ribbons = .5;
    private double pieces = .5;

    ConfettiSequence(Shot shot, int detail, PyroPool pool) {
        super(shot, detail, pool);
    }

    @Override
    boolean jetFrame(int age) {
        if (age == 0) puff();
        if (age < sprayTicks && strength > 0) {
            double lod = detail == 2 ? 1 : detail == 1 ? .62 : .32;
            double rate = (held() ? 1.35 : 55.0 / sprayTicks) * lod * strength;
            ribbons += rate;
            pieces += rate * 2;
            double cone = Math.cos(Math.toRadians(spread));
            spray(RIBBON, (int) ribbons, cone);
            spray(CONFETTI, (int) pieces, cone);
            ribbons -= (int) ribbons;
            pieces -= (int) pieces;
        }
        return age <= sprayTicks;
    }

    private void puff() {
        for (int i = 0; i < 6 + detail; i++) {
            double angle = phase + i * 2.4;
            double u = Math.cos(angle) * .085, v = Math.sin(angle) * .085;
            double speed = random.nextDouble(.16, .46);
            pool.emit(VAPOR, origin, 0, 0, 0,
                    axis.x * speed + side.x * u + transverse.x * v,
                    axis.y * speed + transverse.y * v,
                    axis.z * speed + side.z * u + transverse.z * v,
                    random.nextDouble(.26, .5), random.nextDouble(5, 9), 0xeaf6ff, 1, .36, random.nextLong(), null);
        }
    }

    private void spray(ParticleLayer layer, int count, double cone) {
        boolean ribbon = layer == RIBBON;
        double compensation = (ribbon ? .92 : .57) * Math.log1p(reach * .8);
        double launch = (reach + compensation) * (1 - layer.friction) / layer.friction;
        for (int i = 0; i < count; i++) {
            double forward = random.nextDouble(cone, 1);
            double radial = Math.sqrt(1 - forward * forward);
            float angle = random.nextFloat() * Mth.TWO_PI;
            double cos = Mth.cos(angle), sin = Mth.sin(angle);
            double u = cos * radial, v = sin * radial;
            double x = axis.x * forward + side.x * u + transverse.x * v;
            double y = axis.y * forward + transverse.y * v;
            double z = axis.z * forward + side.z * u + transverse.z * v;
            double speed = launch * random.nextDouble(.82, 1.09);
            double radius = random.nextDouble(.025, .16);
            double width = ribbon ? random.nextDouble(.032, .046) : random.nextDouble(.042, .062);
            double aspect = ribbon ? random.nextDouble(10, 18) : random.nextDouble(1.5, 2.7);
            double life = 18 + fallTicks * random.nextDouble(.86, 1.14);
            boolean foil = random.nextDouble() < (ribbon ? .68 : .32);
            float twist = ribbon ? random.nextFloat(1.6f, 4.2f) : random.nextFloat(.15f, .8f);
            float wave = ribbon ? random.nextFloat(.10f, .22f) : random.nextFloat(.05f, .16f);
            pool.emitConfetti(layer, origin, (side.x * cos + transverse.x * sin) * radius, transverse.y * sin * radius,
                    (side.z * cos + transverse.z * sin) * radius, x * speed, y * speed, z * speed,
                    width, aspect, life, lingerTicks, shade(foil), 1, random.nextLong(),
                    (float) Math.acos(Math.clamp(y, -1, 1)), (float) Math.atan2(x, z), random.nextFloat() * Mth.TWO_PI,
                    spin(ribbon ? .085f : .19f), spin(.095f), spin(ribbon ? .16f : .28f), wave, foil ? twist : -twist);
        }
    }

    private float spin(float speed) {
        return random.nextFloat(.45f, 1f) * (random.nextBoolean() ? speed : -speed);
    }

    private int shade(boolean foil) {
        if (color < 0) return PALETTE[random.nextInt(PALETTE.length)];
        return switch (random.nextInt(10)) {
            case 0 -> 0xffda93;
            case 1, 2 -> mix(color, 0xffffff, foil ? .48 : .22);
            case 3, 4 -> mix(color, 0x000000, .22);
            default -> color;
        };
    }
}

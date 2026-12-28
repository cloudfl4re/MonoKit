package dev.cloudfl4re.monopyro.client;

import dev.cloudfl4re.monopyro.net.Shot;
import java.util.SplittableRandom;
import net.minecraft.world.phys.Vec3;

import static dev.cloudfl4re.monopyro.client.ParticleLayer.*;

final class FlameSequence extends JetSequence {
    private final double turn;

    FlameSequence(Shot shot, int detail, PyroPool pool) {
        super(shot, detail, pool);
        turn = random.nextDouble(.38, .82) * (random.nextBoolean() ? 1 : -1);
    }

    @Override
    boolean jetFrame(int age) {
        int duration = sprayTicks;
        if (age >= duration + 3) return age < duration + flight;
        double length = reach;
        int primary = color;
        int hot = mix(primary, 0xfff8e5, .72);
        int rim = 0xff5506;
        var r = new SplittableRandom(shot.seed() + age * 0x9e3779b97f4a7c15L);
        double angle = phase + turn * age;
        if (age < duration) {
            double pressure = (.97 + .055 * Math.cos(angle * 1.7)) * Math.min(1, .60 + (duration - age) * .205);
            double advance = length / flight * pressure;
            double wobble = .03 + .05 * Math.sin(angle * .48);
            Vec3 jet = axis.scale(advance).add(radial(angle).scale(width * wobble));
            int cores = Math.max(2, (int) Math.ceil(advance / (.47 * width)));
            for (int i = 0; i < cores; i++) {
                double u = (i + r.nextDouble(.07, .94)) / cores;
                Vec3 v = jet.add(radial(angle + i).scale(.014 * width));
                emit(CORE, v.scale(u), v, width * r.nextDouble(.32, .51),
                        flight * r.nextDouble(.45, .69), i == 0 ? 0xfff7cf : hot, 1.05, .57, r.nextLong());
            }
            int ribbons = 4 + detail;
            for (int i = 0; i < ribbons; i++) {
                double curl = angle + 2.399963 * i + r.nextDouble(-.22, .22);
                var arc = radial(curl);
                double speed = i == 0 ? 1 : r.nextDouble(.67, 1.05);
                Vec3 v = jet.scale(speed).add(arc.scale(width * r.nextDouble(.022, .11)));
                Vec3 start = v.scale(r.nextDouble()).add(arc.scale(.04 * width));
                int shade = mix(primary, rim, r.nextDouble(.04, .72));
                emit(TONGUE, start, v, width * r.nextDouble(1.0, 1.72),
                        flight * r.nextDouble(.93, 1.26), shade, .56, .96, r.nextLong());
            }
            emit(HAZE, jet.scale(.45), jet.scale(.61), width * 2.1, flight * .90, primary, .46, .11, r.nextLong());
            if (detail != 0) {
                int count = r.nextInt(1, 2 + detail * 2);
                for (int i = 0; i < count; i++) {
                    var scatter = radial(r.nextDouble(6.284)).scale(width * r.nextDouble(.025, .16));
                    emit(EMBER, jet.scale(r.nextDouble(.05, 1)), jet.scale(r.nextDouble(.42, 1.16)).add(scatter),
                            r.nextDouble(.050, .105), r.nextDouble(7, 17), i % 2 == 0 ? hot : primary, 1.65, .88, r.nextLong());
                }
            }
        }
        if (age >= duration - 1 || (age % 4 == 2 && detail > 0)) {
            var wind = radial(phase).scale(.026 * width);
            Vec3 base = axis.scale(length * r.nextDouble(.36, .64)).add(radial(angle).scale(.18 * width));
            if (age >= duration) {
                emit(TONGUE, base, axis.scale(.065 * length).add(wind), width * r.nextDouble(.58, 1.48),
                        r.nextDouble(3, 7), primary, .51, .78, r.nextLong());
            }
            if (detail == 2 || detail == 1 && age == duration) {
                emit(PLUME, base, wind.add(0, .07 + length * .009, 0), width * 2.35,
                        r.nextDouble(13, 25), 0xbcafa8, .8, .10, r.nextLong());
            }
        }
        return true;
    }
}

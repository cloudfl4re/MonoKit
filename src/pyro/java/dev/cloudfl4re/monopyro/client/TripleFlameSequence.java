package dev.cloudfl4re.monopyro.client;

import dev.cloudfl4re.monopyro.api.DevicePose;
import dev.cloudfl4re.monopyro.net.Shot;
import net.minecraft.world.phys.Vec3;

import static dev.cloudfl4re.monopyro.client.ParticleLayer.*;

final class TripleFlameSequence extends JetSequence {
    TripleFlameSequence(Shot shot, int detail, PyroPool pool) {
        super(shot, detail, pool);
    }

    @Override
    boolean jetFrame(int age) {
        if (age >= sprayTicks + 2) return age < sprayTicks + flight;
        double angle = Math.toRadians(spread);
        Vec3 forward = axis.scale(Math.cos(angle));
        Vec3 outward = wingSide.scale(Math.sin(angle));
        Vec3 base = axis.scale(-DevicePose.TRIPLE_DROP);
        Vec3 spacing = wingSide.scale(DevicePose.TRIPLE_SPACING);
        nozzle(Vec3.ZERO, axis, phase);
        nozzle(base.subtract(spacing), forward.subtract(outward), phase - 2.1);
        nozzle(base.add(spacing), forward.add(outward), phase + 2.1);
        return true;
    }

    private void nozzle(Vec3 offset, Vec3 direction, double turn) {
        Vec3 tangent = direction.cross(transverse);
        double w = width * .80;
        double angle = turn + age * .68;
        Vec3 curl = tangent.scale(Math.cos(angle)).add(transverse.scale(Math.sin(angle)));
        if (age < sprayTicks) {
            double pulse = (.98 + .045 * Math.sin(angle)) * Math.min(1, .6 + .21 * (sprayTicks - age));
            double speed = reach / flight * pulse;
            Vec3 jet = direction.scale(speed).add(curl.scale(.03 * w));
            int cores = Math.clamp((int) Math.ceil(speed / (.52 * w)), 2, 2 + detail);
            for (int i = 0; i < cores; i++) {
                Vec3 start = offset.add(jet.scale((i + random.nextDouble(.08, .92)) / cores));
                emit(CORE, start, jet, w * random.nextDouble(.36, .51), flight * random.nextDouble(.44, .67),
                        i == 0 ? 0xfff9e2 : 0xffd6a1, 1.12, .59, random.nextLong());
            }
            for (int i = 0; i < 2 + detail; i++) {
                double spin = angle + i * 2.4 + random.nextDouble(-.25, .25);
                Vec3 radial = tangent.scale(Math.cos(spin)).add(transverse.scale(Math.sin(spin)));
                Vec3 v = jet.scale(i == 0 ? 1 : random.nextDouble(.69, 1.04))
                        .add(radial.scale(w * random.nextDouble(.025, .092)));
                emit(TONGUE, offset.add(v.scale(random.nextDouble())), v, w * random.nextDouble(1, 1.52),
                        flight * random.nextDouble(.93, 1.2), mix(color, 0xff5006, random.nextDouble(.08, .65)),
                        .59, .95, random.nextLong());
            }
            if (detail > 0 || (age & 1) == 0) {
                emit(HAZE, offset.add(jet.scale(.4)), jet.scale(.60), w * 1.95, flight * .9, color, .44, .10, random.nextLong());
            }
            if (random.nextDouble() < .46 * detail) {
                emit(EMBER, offset.add(jet.scale(random.nextDouble())), jet.add(curl.scale(.14 * w)),
                        random.nextDouble(.05, .09), random.nextDouble(7, 15), 0xffcf85, 1.6, .82, random.nextLong());
            }
        }
        if (age >= sprayTicks || detail == 2 && age % 6 == 3) {
            Vec3 tip = offset.add(direction.scale(reach * random.nextDouble(.36, .65)));
            if (age >= sprayTicks) {
                emit(TONGUE, tip, direction.scale(.06 * reach), w, random.nextDouble(3, 6),
                        color, .48, .71, random.nextLong());
            }
            if (detail > 0 && age <= sprayTicks) {
                emit(PLUME, tip, curl.scale(.024 * w).add(0, .07 + reach * .009, 0), w * 2.2,
                        random.nextDouble(13, 23), 0xbcafa8, .8, .09, random.nextLong());
            }
        }
    }
}

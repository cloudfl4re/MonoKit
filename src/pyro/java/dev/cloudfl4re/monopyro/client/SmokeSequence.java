package dev.cloudfl4re.monopyro.client;

import dev.cloudfl4re.monopyro.net.Shot;
import java.util.SplittableRandom;
import net.minecraft.world.phys.Vec3;

import static dev.cloudfl4re.monopyro.client.ParticleLayer.*;

final class SmokeSequence extends JetSequence {
    private static final double VAPOR_DRAG = 0.78;
    private final double spin;
    private double launchSpeed;
    private int light, dissipationTicks, totalTicks, rise, handoff;
    private boolean colored;
    private Vec3 drift;
    float volumeMix;

    SmokeSequence(Shot shot, int detail, PyroPool pool) {
        super(shot, detail, pool);
        spin = random.nextDouble(.41, .71) * (random.nextBoolean() ? 1 : -1);
    }

    @Override
    boolean jetFrame(int age) {
        dissipationTicks = Math.max(4, settings.dissipationTicks());
        totalTicks = sprayTicks + dissipationTicks;
        if (age >= totalTicks) return false;
        double travelFactor = (1.0 - Math.pow(VAPOR_DRAG, flight)) / (1.0 - VAPOR_DRAG);
        launchSpeed = reach * .90 / travelFactor;
        colored = settings.color() >= 0;
        light = mix(color, 0xffffff, .08);
        double upDrift = Math.min(.021, .007 + reach * .0016);
        drift = new Vec3(Math.cos(phase), 0, Math.sin(phase)).scale(.011 * width).add(0, upDrift, 0);
        rise = Math.clamp((int) Math.round(flight * .52), 2, Math.max(2, totalTicks / 3));
        handoff = Math.clamp((int) Math.round(flight * .42), 1, Math.max(1, dissipationTicks / 4));
        int rollEnd = Math.min(totalTicks - 2, Math.max(sprayTicks + handoff, rise + 2));
        if (age >= Math.max(sprayTicks, rollEnd)) return true;
        if (age < sprayTicks) stream(age);
        if (age >= rise && age < rollEnd) roll(age, rollEnd);
        return true;
    }

    private void stream(int tick) {
        var r = new SplittableRandom(shot.seed() + tick * 0x9e3779b97f4a7c15L);
        double angle = phase + tick * spin;
        int left = sprayTicks - 1 - tick;
        double taper = sprayTicks >= 4 && left < 2 ? (left == 1 ? .82 : .64) : 1.0;
        double pressure = (1 + .035 * Math.cos(angle * 1.2)) * taper;
        Vec3 v = axis.scale(launchSpeed * pressure);
        double spread = Math.min(width, reach * .45);
        double rem = totalTicks - tick;
        nozzle(v.length(), taper, rem, r);

        double steadyVapor = flight * 1.48;
        double closingBoost = left == 0 ? 1.32 : left == 1 ? 1.15 : 1.0;
        double vaporBaseLife = Math.min(rem, steadyVapor * closingBoost);
        double jetLightLife = Math.min(rem, flight * .68);
        int samples = Math.clamp((int) Math.ceil(v.length() / (.24 * spread)), 3, 12);
        for (int i = 0; i < samples; i++) {
            double u = (i + r.nextDouble(.1, .9)) / samples;
            Vec3 radial = radial(angle + 2.4 * i);
            Vec3 velocity = v.add(radial.scale(spread / flight * r.nextDouble(.04, .22)));
            Vec3 pos = velocity.scale(u);
            int shade = mix(0xd4deec, 0xffffff, r.nextDouble(.45, 1));
            if (colored && u < .55) {
                shade = mix(shade, light, .28 * (1 - u / .55));
            }
            emit(VAPOR, pos, velocity, width * r.nextDouble(.54, .76),
                    Math.min(rem, vaporBaseLife * r.nextDouble(.92, 1.10)),
                    shade, 1.10, .88 * (0.72 + 0.28 * taper), r.nextLong());
            if (i % 2 == 0) {
                emit(JET_LIGHT, pos, velocity, width * .64,
                        Math.min(rem, jetLightLife * r.nextDouble(.90, 1.08)),
                        light, 1.16, .95 * taper, r.nextLong());
            }
        }
        for (int i = 0; i < detail * 2; i++) {
            Vec3 edge = radial(angle + i * 2.4);
            Vec3 velocity = v.scale(r.nextDouble(.58, .84))
                    .add(edge.scale(spread / flight * r.nextDouble(.26, .52)));
            Vec3 pos = velocity.scale(r.nextDouble(.2, .8));
            emit(VAPOR, pos, velocity, width * r.nextDouble(.32, .52),
                    Math.min(rem, vaporBaseLife * r.nextDouble(.86, 1.08)),
                    0xe1e7f0, .94, .60 * (0.75 + 0.25 * taper), r.nextLong());
        }

        int closingWindow = Math.min(4, Math.max(2, sprayTicks));
        boolean closing = left < closingWindow;
        if (closing || (detail > 0 && tick >= 2 && (tick & 1) == 0)) {
            int count = closing ? 1 + (detail > 0 ? 1 : 0) : 1;
            double steadyMist = Math.min(dissipationTicks, Math.max(10, flight * 1.9));
            double span = Math.min(width, reach * .55);
            double front = Math.min(1.0, (1.0 - Math.pow(VAPOR_DRAG, tick + 1)) / (1.0 - Math.pow(VAPOR_DRAG, flight)));
            double maxH = Math.min(.54, Math.max(.18, front * .75));
            double minH = Math.min(.14, maxH * .65);
            for (int i = 0; i < count; i++) {
                double h = r.nextDouble(minH, maxH);
                Vec3 dir = radial(angle + i * Math.PI + r.nextDouble(-.4, .4));
                Vec3 pos = axis.scale(reach * h).add(dir.scale(span * r.nextDouble(.08, .26)));
                Vec3 vel = axis.scale(launchSpeed * .07 * (.35 + h))
                        .add(dir.scale(span * .025))
                        .add(drift.scale(.7));
                double life = dissipationLife(tick, h, steadyMist) * r.nextDouble(.86, 1.0);
                int shade = colored && h < .38 ? mix(0xe6edf8, light, .22 * (1 - h / .38)) : 0xe6edf8;
                double alpha = (closing ? .44 : .28) * (.72 + .28 * h);
                emit(MIST, pos, vel, width * r.nextDouble(.36, .60),
                        Math.min(rem, life), shade, .96, alpha, r.nextLong());
            }
        }
    }

    private void nozzle(double step, double taper, double rem, SplittableRandom r) {
        double throat = Math.clamp(width * .08, .13, .20);
        Vec3 velocity = axis.scale(.05);
        double distance = .08;
        double nozzleLife = Math.min(rem, 3.2);
        while (distance < step * 1.08) {
            double radius = throat + width * .36 * distance / reach;
            emit(JET_LIGHT, axis.scale(distance), velocity, radius * 2.9, nozzleLife,
                    light, 1.18, .92 * taper, r.nextLong());
            distance += radius * 1.08;
        }
    }

    private void roll(int age, int rollEnd) {
        int tick = age - rise;
        var r = new SplittableRandom(~shot.seed() + tick * 0x632be59bd9b4e019L);
        double angle = phase + spin * tick;
        double rem = totalTicks - age;
        double intro = Math.clamp((tick + 1) / 3.0, .35, 1.0);
        double outro = age >= sprayTicks ? Math.clamp((rollEnd - age) / (double) Math.max(1, handoff), .35, 1.0) : 1.0;
        double pulseWeight = Math.clamp(sprayTicks / 4.0, .48, 1.0);
        double weight = intro * outro * pulseWeight;
        double span = Math.min(width, reach * .60);
        double steadyBillow = Math.min(dissipationTicks, Math.max(12, flight * 2.1));
        double steadyMist = Math.min(dissipationTicks, Math.max(11, flight * 1.9));

        Vec3 center = axis.scale(reach * (.76 + .05 * Math.sin(angle))).add(radial(angle).scale(.12 * span));
        int billows = Math.max(1, (int) Math.round((2 + detail) * (.55 + .45 * pulseWeight)));
        for (int i = 0; i < billows; i++) {
            Vec3 curl = radial(angle + 2.39996 * i + r.nextDouble(-.25, .25));
            double h = r.nextDouble(.78, 1.0);
            Vec3 pos = center.add(curl.scale(span * r.nextDouble(.08, .32)));
            double life = dissipationLife(age, h, steadyBillow) * r.nextDouble(.84, 1.0);
            Vec3 vel = axis.scale(reach * r.nextDouble(.028, .055))
                    .add(curl.scale(span * r.nextDouble(.024, .056)))
                    .add(drift);
            int shade = mix(0xc8d3e3, 0xffffff, r.nextDouble(.25, 1));
            emit(BILLOW, pos, vel, width * r.nextDouble(.44, .82),
                    Math.min(rem, life), shade, 1.08, .78 * weight, r.nextLong());
        }
        for (int i = 0; i < Math.max(1, detail); i++) {
            Vec3 edge = radial(angle + i * Math.PI + r.nextDouble(-.3, .3));
            double h = r.nextDouble(.38, .82);
            Vec3 pos = axis.scale(reach * h).add(edge.scale(span * .26));
            double life = dissipationLife(age, h, steadyMist) * r.nextDouble(.86, 1.0);
            Vec3 vel = drift.add(edge.scale(.038 * span)).add(axis.scale(.022 * reach));
            emit(MIST, pos, vel, width * r.nextDouble(.42, .68),
                    Math.min(rem, life), 0xe8effa, .96, .45 * weight, r.nextLong());
        }
    }

    private double dissipationLife(int age, double heightFrac, double steadyCap) {
        double rem = totalTicks - age;
        if (rem <= 1) return 1;
        double fadeFrac = .68 + .32 * Math.clamp(heightFrac, 0, 1);
        double targetEnd = Math.min(totalTicks, sprayTicks + dissipationTicks * fadeFrac);
        double targetLife = Math.max(2, targetEnd - age);
        double untilStop = Math.max(0, sprayTicks - age);
        double rampWindow = Math.max(4, flight);
        double blend = 1 - Math.clamp(untilStop / rampWindow, 0, 1);
        double base = Math.min(targetLife, steadyCap);
        double life = base + (targetLife - base) * blend;
        return Math.min(rem, Math.max(2, life));
    }
}

package dev.cloudfl4re.monopyro.client;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.joml.FrustumIntersection;

final class JetPass {
    private static final int MAX_LIGHTS = 48;
    private static final int MAX_VOLUMES = 32;
    private final List<JetSequence> lights = new ArrayList<>(MAX_LIGHTS);
    private final List<JetSequence> volumes = new ArrayList<>(MAX_VOLUMES);
    private int lightCount;
    private int volumeCount;

    int prepare(List<Sequence> active, FrustumIntersection frustum, Vec3 camera) {
        lights.clear();
        volumes.clear();
        for (var sequence : active) {
            if (!(sequence instanceof JetSequence jet) || jet instanceof ConfettiSequence) continue;
            if (jet instanceof SmokeSequence smoke) smoke.volumeMix = 0;
            else if (jet.light <= 0) continue;
            if (jet.strength <= 0 || jet.origin.distanceToSqr(camera) >= 112 * 112) continue;
            double half = jet.reach * .5;
            Vec3 center = jet.origin.subtract(camera).add(jet.axis.scale(half));
            boolean volume = jet instanceof SmokeSequence;
            float margin = volume ? (float) (jet.width * 1.7) : radius(jet);
            if (!frustum.testSphere((float) center.x, (float) center.y, (float) center.z, (float) half + margin)) continue;
            (volume ? volumes : lights).add(jet);
        }
        Comparator<JetSequence> nearest = Comparator.comparingDouble(jet -> jet.origin.distanceToSqr(camera));
        lights.sort(nearest);
        volumes.sort(nearest);
        lightCount = Math.min(MAX_LIGHTS, lights.size());
        volumeCount = Math.min(MAX_VOLUMES, volumes.size());
        return lightCount + volumeCount;
    }

    int lights() { return lightCount; }
    int volumes() { return volumeCount; }

    void pack(FloatBuffer buffer, Vec3 camera, float partial) {
        for (int i = 0; i < lightCount; i++) pack(buffer, lights.get(i), camera, partial);
        for (int i = volumeCount - 1; i >= 0; i--) pack(buffer, volumes.get(i), camera, partial);
    }

    void clear() {
        lights.clear();
        volumes.clear();
        lightCount = volumeCount = 0;
    }

    private static float radius(JetSequence jet) {
        if (jet instanceof SparkSequence) return (float) (1.95 + jet.reach * .18);
        float radius = (float) Math.min(9, 3.25 + jet.reach * .32);
        return jet instanceof TripleFlameSequence ? radius * 1.3f : radius;
    }

    private static void pack(FloatBuffer buffer, JetSequence jet, Vec3 camera, float partial) {
        var offset = jet.origin.subtract(camera);
        double age = Math.max(0, jet.age - 1.0 + partial);
        double tail = Math.max(0, age - jet.sprayTicks);
        double distance = offset.length();
        float fade = (float) Math.clamp((112 - distance) / 24, 0, 1);
        float power;
        float width;
        double head;
        double dissolve;
        if (jet instanceof SmokeSequence smoke) {
            power = jet.strength * fade;
            width = (float) jet.width;
            head = Math.min(1, (1 - Math.pow(.78, age + .3)) / (1 - Math.pow(.78, jet.flight)));
            dissolve = Math.min(1, tail / jet.settings.dissipationTicks());
            smoke.volumeMix = fade;
        } else {
            power = jet.light * fade;
            width = -radius(jet);
            head = Math.min(1, (age + .75) / jet.flight);
            if (jet instanceof TripleFlameSequence) power *= 1.3f;
            if (jet instanceof SparkSequence) {
                power *= .54f * Math.min(1f, jet.strength);
                head *= .36;
            }
            dissolve = Math.min(1, tail / jet.flight);
            double flicker = .95 + .075 * Math.sin(jet.phase + age * 1.35) + .045 * Math.sin(age * 2.25);
            power *= (float) (Math.min(1, (age + 1) * .52) * (1 - dissolve) * flicker);
        }
        buffer.put((float) offset.x).put((float) offset.y).put((float) offset.z).put((float) jet.reach);
        buffer.put((float) jet.axis.x).put((float) jet.axis.y).put((float) jet.axis.z).put(width);
        buffer.put((jet.color >> 16 & 255) / 255f).put((jet.color >> 8 & 255) / 255f)
                .put((jet.color & 255) / 255f).put(power);
        buffer.put((float) head).put((float) dissolve).put((float) (age * .05)).put((float) jet.phase);
    }
}

package dev.cloudfl4re.monokit.client;

import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

record BeamFootprint(Vec3 center, Vec3 direction, Vec3 normal, Vec3 right, Vec3 up, double incidence, double radius) {
    static final double HALO = 1.38;
    static final double RADIAL_FADE_START = 0.92;
    static final double RADIAL_DECAY = 1.55;
    static final double MAX_CAP_RADIUS = 4.0;
    static final double MAX_ENVELOPE_RADIUS = 11.0;
    static final int MAX_SCAN_RADIUS = 12;
    static final double RANGE_FADE_START = 0.75;
    static final double GRAZING_MIN_NDL = 0.03;
    static final double GRAZING_FULL_NDL = 0.22;

    record Envelope(double inner, double outer) {}

    static BeamFootprint at(BlockHitResult hit, Vec3 direction, double beamRadius, boolean planar) {
        var normal = Vec3.atLowerCornerOf(hit.getDirection().getNormal());
        double incidence = -direction.dot(normal);
        if (incidence <= 0.00001) return null;
        double radius = Math.clamp(beamRadius, 0.025, MAX_CAP_RADIUS);
        var right = rightOf(direction);
        return new BeamFootprint(hit.getLocation(), direction, normal, right, direction.cross(right).normalize(), incidence, radius);
    }

    static BeamFootprint at(BlockHitResult hit, Vec3 direction, double beamRadius) {
        return at(hit, direction, beamRadius, true);
    }

    static Vec3 rightOf(Vec3 direction) {
        return direction.cross(Math.abs(direction.y) > .98 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize();
    }

    static Envelope computeEnvelope(BeamOcclusion.Trace trace, double tanHalf) {
        var footprint = trace.footprint();
        double hitRadius = FixtureGeometry.beamRadiusAt(trace.aperture(), trace.state().angle(), trace.length());
        double probeSpread = Math.max(
                Math.abs(trace.length() - trace.minHitLength()),
                Math.abs(trace.maxHitLength() - trace.length()));
        return computeEnvelope(footprint.incidence(), hitRadius, tanHalf, trace.planar(), probeSpread);
    }

    static Envelope computeEnvelope(double incidence, double hitRadius, double tanHalf,
                                    boolean planar, double probeSpread) {
        double clampedInc = Math.clamp(incidence, 1e-4, 1.0);
        double cosInc = Math.sqrt(Math.max(0.0, 1.0 - clampedInc * clampedInc));
        double clampedHitR = Math.clamp(hitRadius, 0.025, MAX_CAP_RADIUS);
        double denom = clampedInc - cosInc * tanHalf * HALO;
        double capReach = (MAX_CAP_RADIUS * HALO) / Math.max(clampedInc, 0.05);
        double coneReach = denom > 0.05
                ? Math.min(capReach, (clampedHitR * HALO) / denom)
                : capReach;
        if (!planar) {
            double clampedSpread = Math.min(Math.max(0.0, probeSpread), clampedHitR * 2.0 + 2.0);
            double nonPlanarReach = clampedSpread + clampedHitR * HALO + 1.0;
            coneReach = Math.max(coneReach, nonPlanarReach);
        }
        double envOuter = Math.min(MAX_ENVELOPE_RADIUS, Math.max(2.0, coneReach + 0.75));
        double envInner = Math.min(Math.max(1.2, envOuter - 0.75), MAX_ENVELOPE_RADIUS * 0.66);
        return new Envelope(envInner, envOuter);
    }

    static double radialCoverage(double r) {
        if (r >= HALO) return 0.0;
        return Math.exp(-RADIAL_DECAY * r * r) * (1.0 - smoothstep(RADIAL_FADE_START, HALO, r));
    }

    static double rangeFade(double zNorm) {
        if (zNorm < 0.0 || zNorm >= 1.0) return 0.0;
        return 1.0 - smoothstep(RANGE_FADE_START, 1.0, zNorm);
    }

    static double grazingShade(double ndl) {
        if (ndl <= GRAZING_MIN_NDL) return 0.0;
        double grazing = smoothstep(GRAZING_MIN_NDL, GRAZING_FULL_NDL, ndl);
        return grazing * Math.clamp(0.20 + 0.80 * Math.pow(ndl, 0.65), 0.20, 1.0);
    }

    static double smoothstep(double edge0, double edge1, double x) {
        if (edge1 <= edge0) return x >= edge1 ? 1.0 : 0.0;
        double t = Math.clamp((x - edge0) / (edge1 - edge0), 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    double extent() { return radius / incidence; }
    double haloExtent() { return extent() * HALO; }

    double haloExtentOn(int axis) {
        double rN = right.dot(normal) / incidence;
        double uN = up.dot(normal) / incidence;
        double rx = component(right, axis) + component(direction, axis) * rN;
        double ux = component(up, axis) + component(direction, axis) * uN;
        return radius * HALO * Math.hypot(rx, ux);
    }

    boolean overlapsBlock(double blockCenterX, double blockCenterY, double blockCenterZ, double pad) {
        double dx = blockCenterX - center.x;
        double dy = blockCenterY - center.y;
        double dz = blockCenterZ - center.z;
        double rx = dx * right.x + dy * right.y + dz * right.z;
        double ry = dx * up.x + dy * up.y + dz * up.z;
        double limit = radius * HALO + pad * 1.42 + 0.75;
        return rx * rx + ry * ry <= limit * limit;
    }

    private static double component(Vec3 vector, int axis) {
        return axis == 0 ? vector.x : axis == 1 ? vector.y : vector.z;
    }

    Vec3 edge(Vec3 radial, Vec3 near, Vec3 origin, double maxLength) {
        var offset = radial.scale(radius);
        var endpoint = center.add(offset).add(direction.scale(offset.dot(normal) / incidence));
        double distance = endpoint.subtract(origin).dot(direction);
        if (distance <= 0) return near;
        return distance <= maxLength ? endpoint : near.lerp(endpoint, maxLength / distance);
    }
}

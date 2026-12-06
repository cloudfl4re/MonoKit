package dev.cloudfl4re.monokit.model;

public record LightingState(
        boolean enabled,
        int color,
        double intensity,
        double pan,
        double tilt,
        double angle,
        double length,
        int beamCount,
        double fanAngle,
        double fanRoll,
        double thickness,
        boolean laserSheet,
        EffectSpec effect,
        long revision,
        String followTarget) {

    public LightingState {
        if (followTarget == null) followTarget = "";
    }

    public LightingState(
            boolean enabled,
            int color,
            double intensity,
            double pan,
            double tilt,
            double angle,
            double length,
            int beamCount,
            double fanAngle,
            double fanRoll,
            double thickness,
            boolean laserSheet,
            EffectSpec effect,
            long revision) {
        this(enabled, color, intensity, pan, tilt, angle, length,
                beamCount, fanAngle, fanRoll, thickness, laserSheet, effect, revision, "");
    }

    public static String sanitizeFollowTarget(String raw) {
        if (raw == null) return "";
        String trimmed = raw.strip();
        if (trimmed.isEmpty() || trimmed.length() > 32) return "";
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (Character.isWhitespace(c) || Character.isISOControl(c)) {
                return "";
            }
        }
        return trimmed;
    }

    public LightingState revised(long value) {
        return new LightingState(enabled, color, intensity, pan, tilt, angle, length,
                beamCount, fanAngle, fanRoll, thickness, laserSheet, effect, value, followTarget);
    }

    public LightingState withEnabled(boolean nextEnabled, long version) {
        return new LightingState(nextEnabled, color, intensity, pan, tilt, angle, length,
                beamCount, fanAngle, fanRoll, thickness, laserSheet, effect, version, followTarget);
    }

    public LightingState withEffect(EffectSpec value, long version) {
        return new LightingState(enabled, color, intensity, pan, tilt, angle, length,
                beamCount, fanAngle, fanRoll, thickness, laserSheet, value, version, followTarget);
    }

    public LightingState withFollowRuntime(
            boolean runtimeEnabled,
            double runtimePan,
            double runtimeTilt,
            double runtimeLength,
            EffectSpec runtimeEffect,
            long runtimeRevision) {
        return new LightingState(runtimeEnabled, color, intensity, runtimePan, runtimeTilt, angle, runtimeLength,
                beamCount, fanAngle, fanRoll, thickness, laserSheet, runtimeEffect, runtimeRevision, followTarget);
    }

    public LightingState normalized(FixtureKind kind) {
        boolean legacyLaser = beamCount <= 0;
        int count = legacyLaser ? (kind == FixtureKind.LASER ? 7 : 1) : Math.clamp(beamCount, 1, 32);
        double fan = legacyLaser && fanAngle == 0 ? 60 : (Double.isFinite(fanAngle) ? Math.clamp(fanAngle, 0, 180) : 60);
        double roll = Double.isFinite(fanRoll) ? Math.clamp(fanRoll, -360, 360) : 0;
        double thick = thickness <= 0 || !Double.isFinite(thickness) ? 0.0625 : Math.clamp(thickness, 0.005, 2.0);
        double inten = Double.isFinite(intensity) ? Math.clamp(intensity, 0, 1) : 0.8;
        double ang = Double.isFinite(angle) ? Math.clamp(angle, 0.1, 90) : 8;
        double len = Double.isFinite(length) ? Math.clamp(length, 1, 64) : 24;
        double p = Double.isFinite(pan) ? Math.clamp(pan, -180, 180) : 0;
        double t = Double.isFinite(tilt) ? Math.clamp(tilt, -90, 90) : 0;
        var normEffect = (effect == null ? EffectSpec.none() : effect).normalized();
        String target = kind != null && kind.supportsFollow() ? sanitizeFollowTarget(followTarget) : "";
        var state = new LightingState(enabled, color & 0xffffff, inten, p, t, ang, len,
                count, fan, roll, thick, laserSheet, normEffect, revision, target);
        return kind != null && kind.hasFixedFacing() ? state.fixedForward() : state;
    }

    public LightingState fixedForward() {
        var fixedEffect = effect == null ? EffectSpec.none() : effect.fixedForward();
        if (pan == 0 && tilt == 0 && fixedEffect == effect && "".equals(followTarget)) return this;
        return new LightingState(enabled, color, intensity, 0, 0, angle, length,
                beamCount, fanAngle, fanRoll, thickness, laserSheet, fixedEffect, revision, "");
    }
}

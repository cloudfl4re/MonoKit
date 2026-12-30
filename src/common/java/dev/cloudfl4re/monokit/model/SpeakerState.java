package dev.cloudfl4re.monokit.model;

public record SpeakerState(
        boolean enabled,
        SpeakerChannel channel,
        double gain,
        double maxDistance,
        String videoTarget,
        long revision) {

    public static final double MIN_GAIN = 0.0;
    public static final double MAX_GAIN = 2.0;
    public static final double MIN_DISTANCE = 8.0;
    public static final double MAX_DISTANCE = 192.0;
    public static final int MAX_TARGET_LENGTH = 128;

    public SpeakerState {
        channel = channel == null ? SpeakerChannel.MONO : channel;
        videoTarget = sanitizeVideoTarget(videoTarget);
    }

    public static SpeakerState defaults(FixtureKind kind) {
        return new SpeakerState(true, SpeakerChannel.MONO, 1.0, defaultMaxDistance(kind), "", 0L);
    }

    public static double defaultMaxDistance(FixtureKind kind) {
        if (kind == null) return 64.0;
        return switch (kind) {
            case LONG_SPEAKER -> 96.0;
            case SUB_SPEAKER -> 88.0;
            case STACK_SPEAKER -> 72.0;
            case SHORT_SPEAKER -> 64.0;
            case SPEAKER -> 28.0;
            default -> 64.0;
        };
    }

    public static double defaultReferenceDistance(FixtureKind kind) {
        if (kind == null) return 16.0;
        return switch (kind) {
            case LONG_SPEAKER -> 24.0;
            case SUB_SPEAKER -> 22.0;
            case STACK_SPEAKER -> 18.0;
            case SHORT_SPEAKER -> 16.0;
            case SPEAKER -> 10.0;
            default -> 16.0;
        };
    }

    public static float defaultInnerConeAngle(FixtureKind kind) {
        if (kind == null) return 120f;
        return switch (kind) {
            case LONG_SPEAKER -> 115f;
            case SUB_SPEAKER -> 210f;
            case STACK_SPEAKER -> 125f;
            case SHORT_SPEAKER -> 120f;
            case SPEAKER -> 160f;
            default -> 120f;
        };
    }

    public static float defaultOuterConeAngle(FixtureKind kind) {
        if (kind == null) return 240f;
        return switch (kind) {
            case LONG_SPEAKER -> 235f;
            case SUB_SPEAKER -> 360f;
            case STACK_SPEAKER -> 245f;
            case SHORT_SPEAKER -> 240f;
            case SPEAKER -> 285f;
            default -> 240f;
        };
    }

    public static float defaultOuterConeGain(FixtureKind kind) {
        if (kind == null) return 0.52f;
        return switch (kind) {
            case STACK_SPEAKER -> 0.55f;
            case SUB_SPEAKER, SPEAKER -> 0.72f;
            case LONG_SPEAKER, SHORT_SPEAKER -> 0.52f;
            default -> 0.52f;
        };
    }

    public static String sanitizeVideoTarget(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return "";
        if (trimmed.length() > MAX_TARGET_LENGTH) {
            trimmed = trimmed.substring(0, MAX_TARGET_LENGTH);
        }
        for (int i = 0; i < trimmed.length(); i++) {
            if (Character.isISOControl(trimmed.charAt(i))) {
                return "";
            }
        }
        return trimmed;
    }

    public SpeakerState normalized(FixtureKind kind) {
        SpeakerChannel ch = channel == null ? SpeakerChannel.MONO : channel;
        double g = Double.isFinite(gain) ? Math.clamp(gain, MIN_GAIN, MAX_GAIN) : 1.0;
        double dist = Double.isFinite(maxDistance) && maxDistance > 0
                ? Math.clamp(maxDistance, MIN_DISTANCE, MAX_DISTANCE)
                : defaultMaxDistance(kind);
        return new SpeakerState(enabled, ch, g, dist, sanitizeVideoTarget(videoTarget), revision);
    }

    public SpeakerState revised(long nextRevision) {
        return new SpeakerState(enabled, channel, gain, maxDistance, videoTarget, nextRevision);
    }

    public SpeakerState withEnabled(boolean nextEnabled, long nextRevision) {
        return new SpeakerState(nextEnabled, channel, gain, maxDistance, videoTarget, nextRevision);
    }

    public SpeakerState withChannel(SpeakerChannel nextChannel, long nextRevision) {
        return new SpeakerState(enabled, nextChannel == null ? SpeakerChannel.MONO : nextChannel,
                gain, maxDistance, videoTarget, nextRevision);
    }

    public SpeakerState withVideoTarget(String nextTarget, long nextRevision) {
        return new SpeakerState(enabled, channel, gain, maxDistance, sanitizeVideoTarget(nextTarget), nextRevision);
    }
}

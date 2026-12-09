package dev.cloudfl4re.monokit.model;

public record MicrophoneState(
        boolean enabled,
        boolean locked,
        boolean earMonitor,
        double gain,
        long revision) {

    public static final double MIN_GAIN = 0.0;
    public static final double MAX_GAIN = 2.0;

    public static MicrophoneState defaults(FixtureKind kind) {
        boolean defaultEnabled = kind == FixtureKind.MIC_STAND;
        return new MicrophoneState(defaultEnabled, false, false, 1.0, 0L);
    }

    public MicrophoneState normalized() {
        double g = Double.isFinite(gain) ? Math.clamp(gain, MIN_GAIN, MAX_GAIN) : 1.0;
        return new MicrophoneState(enabled, locked, earMonitor, g, revision);
    }

    public MicrophoneState revised(long nextRevision) {
        return new MicrophoneState(enabled, locked, earMonitor, gain, nextRevision);
    }

    public MicrophoneState withEnabled(boolean nextEnabled, long nextRevision) {
        return new MicrophoneState(nextEnabled, locked, earMonitor, gain, nextRevision);
    }

    public MicrophoneState withLocked(boolean nextLocked, long nextRevision) {
        return new MicrophoneState(enabled, nextLocked, earMonitor, gain, nextRevision);
    }

    public MicrophoneState withEarMonitor(boolean nextEarMonitor, long nextRevision) {
        return new MicrophoneState(enabled, locked, nextEarMonitor, gain, nextRevision);
    }

    public MicrophoneState withGain(double nextGain, long nextRevision) {
        double g = Double.isFinite(nextGain) ? Math.clamp(nextGain, MIN_GAIN, MAX_GAIN) : 1.0;
        return new MicrophoneState(enabled, locked, earMonitor, g, nextRevision);
    }
}

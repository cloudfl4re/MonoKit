package dev.cloudfl4re.monokit.model;

import java.util.UUID;

public final class FixtureRecord {
    public UUID id;
    public String name;
    public String group = "";
    public String stageId = "";
    public String dimension;
    public int x;
    public int y;
    public int z;
    public String kind;
    public String facing;
    public boolean vertical;
    public String mount = "floor";
    public String slot = "bottom";
    public LightingState state;
    public SpeakerState speaker;
    public MicrophoneState microphone;
    public boolean entityPlacement;
    public transient boolean loaded;
    public transient boolean holdStrobe;
    public transient boolean instantSwitch;
    public transient boolean streamSmooth;
    public transient LightingState showCue;
    public transient LightingState showOutput;
    public transient boolean showInstant;
    public transient boolean showStreamSmooth;
    public transient int seq;
    public transient boolean followActive;
    public transient boolean followSuppressed;
    public transient double followPan;
    public transient double followTilt;
    public transient double followLength;
    public transient long followRevision;
    public transient String lastBroadcastFollowTarget;
    public transient UUID activeUserId;
    public transient String activeUserName = "";

    public FixtureRecord(UUID id, String dimension, int x, int y, int z, FixtureKind kind, String facing) {
        this.id = id;
        String label = switch (kind) {
            case SPEAKER -> "音响";
            case MIC_STAND -> "落地麦克风";
            default -> kind.name().toLowerCase();
        };
        this.name = label + " · " + x + ", " + y + ", " + z;
        this.group = "";
        this.stageId = "";
        this.dimension = dimension;
        this.x = x;
        this.y = y;
        this.z = z;
        this.kind = kind.name().toLowerCase();
        this.facing = facing;
        this.vertical = false;
        this.mount = "floor";
        this.slot = "bottom";
        this.entityPlacement = false;
        setState(kind.defaults());
        if (kind.isSpeaker()) {
            setSpeaker(SpeakerState.defaults(kind));
        }
        if (kind.isMicStand()) {
            setMic(MicrophoneState.defaults(kind));
        }
    }

    public FixtureKind type() { return FixtureKind.valueOf(kind.toUpperCase(java.util.Locale.ROOT)); }

    public LightingState currentState() { return showOutput == null ? state : showOutput; }

    public void clearShow() {
        showCue = null;
        showOutput = null;
        showInstant = false;
        showStreamSmooth = false;
    }

    public void setState(LightingState value) {
        state = value.normalized(type());
    }

    public SpeakerState speakerState() {
        var t = type();
        if (!t.isSpeaker()) return null;
        if (speaker == null) speaker = SpeakerState.defaults(t);
        return speaker;
    }

    public void setSpeaker(SpeakerState value) {
        var t = type();
        if (!t.isSpeaker()) {
            speaker = null;
            return;
        }
        speaker = (value == null ? SpeakerState.defaults(t) : value).normalized(t);
    }

    public MicrophoneState micState() {
        var t = type();
        if (!t.isMicStand()) return null;
        if (microphone == null) microphone = MicrophoneState.defaults(t);
        return microphone;
    }

    public void setMic(MicrophoneState value) {
        var t = type();
        if (!t.isMicStand()) {
            microphone = null;
            return;
        }
        microphone = (value == null ? MicrophoneState.defaults(t) : value).normalized();
    }
}

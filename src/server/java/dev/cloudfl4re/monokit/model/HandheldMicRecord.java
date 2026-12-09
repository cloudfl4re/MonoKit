package dev.cloudfl4re.monokit.model;

import java.util.UUID;

public final class HandheldMicRecord {
    public UUID id;
    public String name;
    public String stageId = "";
    public MicrophoneState state;
    public transient UUID holderId;
    public transient String holderName = "";

    public HandheldMicRecord(UUID id, String name, String stageId, MicrophoneState state) {
        this.id = id;
        this.name = name == null || name.isBlank() ? "无线麦克风" : name;
        this.stageId = stageId == null ? "" : stageId;
        this.state = (state == null ? MicrophoneState.defaults(FixtureKind.HANDHELD_MIC) : state).normalized();
    }

    public MicrophoneState micState() {
        if (state == null) state = MicrophoneState.defaults(FixtureKind.HANDHELD_MIC);
        return state;
    }

    public void setMicState(MicrophoneState value) {
        state = (value == null ? MicrophoneState.defaults(FixtureKind.HANDHELD_MIC) : value).normalized();
    }
}

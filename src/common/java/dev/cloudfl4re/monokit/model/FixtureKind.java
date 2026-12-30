package dev.cloudfl4re.monokit.model;

public enum FixtureKind {
    PROFILE(12), FOLLOW(10), LASER(0.5), Q7(35), LINE(12),
    TRUSS_1(0), TRUSS_2(0), TRUSS_3(0), TRUSS(0), TRUSS_CORNER(0), TRUSS_VERTICAL(0),
    SHORT_SPEAKER(0), LONG_SPEAKER(0), STACK_SPEAKER(0), SUB_SPEAKER(0), SPEAKER(0),
    MIC_STAND(0), HANDHELD_MIC(0);

    private final double angle;

    FixtureKind(double angle) {
        this.angle = angle;
    }

    public LightingState defaults() {
        if (this == LASER) {
            return new LightingState(false, 0x00ff44, 0.85, 0, 0, angle, 24,
                    7, 60, 0, 0.0625, false, EffectSpec.none(), 0, "");
        }
        if (this == FOLLOW) {
            return new LightingState(false, 0xffffff, 0.85, 0, 0, angle, 36,
                    1, 60, 0, 0.0625, false, EffectSpec.none(), 0, "");
        }
        return new LightingState(false, 0xffffff, 0.8, 0, 0, angle, 28,
                1, 60, 0, 0.0625, false, EffectSpec.none(), 0, "");
    }

    public boolean isStraightTruss() {
        return this == TRUSS_1 || this == TRUSS_2 || this == TRUSS_3 || this == TRUSS || this == TRUSS_VERTICAL;
    }
    public boolean isTruss() { return isStraightTruss() || this == TRUSS_CORNER; }
    public boolean isSpeaker() { return this == SHORT_SPEAKER || this == LONG_SPEAKER || this == STACK_SPEAKER || this == SUB_SPEAKER || this == SPEAKER; }
    public boolean isSubwoofer() { return this == SUB_SPEAKER; }
    public boolean isRoomSpeaker() { return this == SPEAKER; }
    public boolean isHangingSpeaker() { return this == SHORT_SPEAKER || this == LONG_SPEAKER; }
    public boolean isMicStand() { return this == MIC_STAND; }
    public boolean isHandheldMic() { return this == HANDHELD_MIC; }
    public boolean isMicrophone() { return this == MIC_STAND || this == HANDHELD_MIC; }
    public int trussLength() {
        return switch (this) {
            case TRUSS_1 -> 1;
            case TRUSS_2 -> 2;
            case TRUSS_3 -> 3;
            case TRUSS, TRUSS_VERTICAL -> 4;
            default -> 1;
        };
    }
    public int speakerHeight() {
        return switch (this) {
            case LONG_SPEAKER -> 5;
            case SHORT_SPEAKER, STACK_SPEAKER -> 3;
            case SUB_SPEAKER, SPEAKER -> 1;
            default -> 1;
        };
    }
    public int speakerWidth() {
        return this == SUB_SPEAKER ? 2 : 1;
    }
    public int speakerBlockCount() {
        return speakerWidth() * speakerHeight();
    }
    public int micStandHeight() {
        return this == MIC_STAND ? 2 : 1;
    }
    public boolean emitsLight() { return !isTruss() && !isSpeaker() && !isMicrophone(); }
    public boolean isControllable() { return emitsLight() || isSpeaker() || isMicStand(); }
    public boolean hasBlockItem() { return this != TRUSS_VERTICAL && this != HANDHELD_MIC; }
    public boolean emitsBeam() { return this == PROFILE || this == FOLLOW || this == LASER; }
    public boolean isSpotlight() { return this == PROFILE || this == FOLLOW; }
    public boolean supportsFollow() { return this == FOLLOW; }
    public boolean hasFixedFacing() { return this == Q7 || this == LINE; }
    public boolean supportsVertical() { return this == Q7 || this == LINE; }
    public boolean supportsMount() { return emitsLight() || this == TRUSS_CORNER; }
}

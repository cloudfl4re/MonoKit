package dev.cloudfl4re.monokit.model;

import java.util.Locale;

public enum SpeakerChannel {
    MONO("mono"),
    LEFT("left"),
    RIGHT("right");

    private final String serialized;

    SpeakerChannel(String serialized) {
        this.serialized = serialized;
    }

    public String serialized() {
        return serialized;
    }

    public SpeakerChannel next() {
        return switch (this) {
            case MONO -> LEFT;
            case LEFT -> RIGHT;
            case RIGHT -> MONO;
        };
    }

    public static SpeakerChannel parse(String raw) {
        if (raw == null) return MONO;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "left", "l" -> LEFT;
            case "right", "r" -> RIGHT;
            default -> MONO;
        };
    }

    public static SpeakerChannel parseStrict(String raw) {
        if (raw == null) throw new IllegalArgumentException("invalid");
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "mono", "m" -> MONO;
            case "left", "l" -> LEFT;
            case "right", "r" -> RIGHT;
            default -> throw new IllegalArgumentException("invalid");
        };
    }
}

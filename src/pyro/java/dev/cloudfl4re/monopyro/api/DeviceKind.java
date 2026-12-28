package dev.cloudfl4re.monopyro.api;

public enum DeviceKind {
    FLAME("flame_jet", 14, 1, 20, 6),
    FIREWORK("firework_launcher", 14, 8, 96, 32),
    SMOKE("smoke_jet", 16, 2, 24, 10),
    CONFETTI("confetti_cannon", 14, 3, 32, 12),
    TRIPLE_FLAME("triple_flame_jet", 14, 1, 20, 6),
    SPARK("spark_fountain", 12, 1, 12, 5);

    public final String id;
    public final int blockHeight;
    public final int minLength;
    public final int maxLength;
    public final int defaultLength;

    DeviceKind(String id, int blockHeight, int minLength, int maxLength, int defaultLength) {
        this.id = id;
        this.blockHeight = blockHeight;
        this.minLength = minLength;
        this.maxLength = maxLength;
        this.defaultLength = defaultLength;
    }

    public double outlet() {
        return switch (this) {
            case FLAME -> 14.10 / 16.0;
            case FIREWORK -> 13.24 / 16.0;
            case SMOKE -> 26.09 / 16.0;
            case CONFETTI -> 24.43 / 16.0;
            case TRIPLE_FLAME -> 12.88 / 16.0;
            case SPARK -> 13.01 / 16.0;
        };
    }

    public String translationKey() {
        return "block.monopyro." + id;
    }
}

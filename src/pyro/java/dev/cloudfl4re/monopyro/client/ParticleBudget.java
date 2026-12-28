package dev.cloudfl4re.monopyro.client;

final class ParticleBudget {
    static final int LIMIT = 14500;
    private int remaining;

    void begin(int live) {
        remaining = LIMIT - live;
    }

    boolean reserve(ParticleLayer layer) {
        int amount = layer.trail() ? 2 : 1;
        int reserve = switch (layer) {
            case PLUME, DUST, MIST -> 5200;
            case EMBER, HAZE -> 3500;
            case SPARK_FLECK -> 2200;
            case CONFETTI -> 1400;
            case SPARK_STREAM -> 900;
            case TONGUE, BILLOW, RIBBON -> 700;
            default -> 0;
        };
        if (remaining < amount + reserve) return false;
        remaining -= amount;
        return true;
    }
}

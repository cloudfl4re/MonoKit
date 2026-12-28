package dev.cloudfl4re.monopyro.api;

import java.util.Locale;

public enum BurstShape {
    RANDOM, SPHERE, WILLOW, RING;

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }
}

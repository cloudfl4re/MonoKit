package dev.cloudfl4re.monopyro.api;

public enum ShowMode {
    IDLE, HOLD, FORWARD, REVERSE, CENTER_OUT, CENTER_IN;

    public boolean flow() {
        return this != IDLE && this != HOLD;
    }
}

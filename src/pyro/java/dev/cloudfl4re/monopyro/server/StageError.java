package dev.cloudfl4re.monopyro.server;

import net.minecraft.network.chat.Component;

public final class StageError extends RuntimeException {
    private final String key;

    public StageError(String key) {
        super(key, null, false, false);
        this.key = "monopyro.error." + key;
    }

    public Component component() { return Component.translatable(key); }
    public String key() { return key; }
}

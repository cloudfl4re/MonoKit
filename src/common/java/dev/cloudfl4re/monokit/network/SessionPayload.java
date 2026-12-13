package dev.cloudfl4re.monokit.network;

import java.util.UUID;

public record SessionPayload(UUID id, byte[] key, String host, int port, long lastClientSequence,
                             boolean udpEnabled, boolean fallbackSupported, long serverTime) {
    public SessionPayload(UUID id, byte[] key, String host, int port, long lastClientSequence) {
        this(id, key, host, port, lastClientSequence, port > 0, false, 0L);
    }
}

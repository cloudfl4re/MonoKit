package dev.cloudfl4re.monokit.network;

import java.net.SocketAddress;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

public final class UdpSession {
    public final UUID id = UUID.randomUUID();
    public final UUID playerId;
    public final String playerName;
    public final byte[] key = new byte[32];
    public final AtomicLong outgoing = new AtomicLong();
    public final Map<UUID, Long> sent = new HashMap<>();
    public volatile List<RenderUpdate> updates = List.of();
    public volatile SocketAddress address;
    public volatile long lastSeen;
    public volatile long clientSequence = -1;
    public volatile boolean extended;
    public volatile boolean forceFull;
    public long lastFull;

    public UdpSession(UUID playerId, String playerName) {
        this.playerId = playerId;
        this.playerName = playerName;
        new SecureRandom().nextBytes(key);
    }

    public boolean connected(long now) {
        return address != null && now - lastSeen <= 3000;
    }
}

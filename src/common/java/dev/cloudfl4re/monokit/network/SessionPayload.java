package dev.cloudfl4re.monokit.network;

import java.util.UUID;

public record SessionPayload(UUID id, byte[] key, String host, int port, long lastClientSequence) {}

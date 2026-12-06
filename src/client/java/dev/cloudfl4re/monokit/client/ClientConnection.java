package dev.cloudfl4re.monokit.client;

import dev.cloudfl4re.monokit.network.SessionPayload;
import java.net.InetSocketAddress;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;

public final class ClientConnection {
    private static ClientUdp current;

    private ClientConnection() {}

    public static boolean open(SessionPayload session) {
        String host = session.host();
        if (host.isBlank()) {
            var connection = Minecraft.getInstance().getConnection();
            if (connection == null || !(connection.getConnection().getRemoteAddress() instanceof InetSocketAddress address)) return false;
            host = address.getHostString();
        }
        if (current != null && current.running() && current.matches(session, host)) return false;
        close();
        current = new ClientUdp(session, host);
        return true;
    }

    public static void subscribe(Set<UUID> ids) { if (current != null) current.subscribe(Set.copyOf(ids)); }
    public static ClientUdp current() { return current; }

    public static void close() {
        if (current != null) current.close();
        current = null;
        FixtureAnimation.clear();
    }
}

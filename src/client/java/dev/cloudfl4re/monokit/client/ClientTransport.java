package dev.cloudfl4re.monokit.client;

import dev.cloudfl4re.monokit.model.LightingState;
import dev.cloudfl4re.monokit.network.RenderUpdate;
import dev.cloudfl4re.monokit.network.SessionPayload;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ClientTransport implements AutoCloseable {
    public enum Mode {
        CONNECTING,
        UDP,
        BRIDGE
    }

    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("MonoKit");
    private static final long WALL_ORIGIN_MS = System.currentTimeMillis();
    private static final long NANO_ORIGIN = System.nanoTime();
    private static final long UDP_HANDSHAKE_TIMEOUT_MS = 2_500L;
    private static final long UDP_CONNECTED_TIMEOUT_MS = 3_000L;
    private static final long UDP_VISIBILITY_FADE_MS = 4_000L;
    private static final long DISCONNECT_WARNING_GRACE_MS = 4_500L;
    static final long UDP_HEARTBEAT_PROBING_MS = 800L;
    static final long UDP_HEARTBEAT_ACTIVE_MS = 1_000L;
    static final long UDP_HEARTBEAT_FALLBACK_PROBE_MS = 10_000L;

    private final SessionPayload session;
    private final String host;
    private final long startedAt = System.currentTimeMillis();
    private final ConcurrentHashMap<UUID, Received> states = new ConcurrentHashMap<>();
    private final Object clockLock = new Object();
    private final ClientUdp udp;
    private volatile Set<UUID> subscriptions = Set.of();
    private volatile boolean closed;
    private volatile long lastUdpSeen;
    private volatile boolean bridgeActive;
    private volatile boolean fallbackLogged;
    private volatile boolean udpUnreachableFast;
    private volatile double clockOffset;
    private boolean synchronizedClock;
    private boolean udpClockSynced;

    public ClientTransport(SessionPayload session, String host) {
        this.session = session;
        this.host = host == null ? "" : host;
        if (session.serverTime() > 0) {
            updateCoarseClock(session.serverTime(), smoothNowMs());
        }
        if (session.udpEnabled() && session.port() > 0 && !this.host.isBlank()) {
            this.udp = new ClientUdp(session, this.host, this);
        } else {
            this.udp = null;
            this.bridgeActive = session.fallbackSupported();
            LOGGER.info("Viewer UDP disabled, using MC bridge channel (monokit:bridge)");
        }
    }

    public static double smoothNowMs() {
        return WALL_ORIGIN_MS + (System.nanoTime() - NANO_ORIGIN) * 1e-6;
    }

    public void subscribe(Set<UUID> ids) {
        subscriptions = ids;
        states.keySet().retainAll(ids);
    }

    public Map<UUID, Received> states() {
        return states;
    }

    public boolean running() {
        return !closed;
    }

    public boolean matches(SessionPayload next, String nextHost) {
        String normalizedHost = nextHost == null ? "" : nextHost;
        return session.id().equals(next.id())
                && Arrays.equals(session.key(), next.key())
                && host.equals(normalizedHost)
                && session.port() == next.port()
                && session.udpEnabled() == next.udpEnabled()
                && session.fallbackSupported() == next.fallbackSupported();
    }

    public String endpoint() {
        return host.isBlank() || session.port() <= 0 ? "monokit:bridge" : host + ":" + session.port();
    }

    public double serverTime() {
        return smoothNowMs() + clockOffset;
    }

    public boolean udpConnected() {
        long seen = lastUdpSeen;
        return seen != 0 && System.currentTimeMillis() - seen <= UDP_CONNECTED_TIMEOUT_MS;
    }

    public boolean bridgeActive() {
        return !udpConnected() && bridgeActive;
    }

    public Mode mode() {
        if (udpConnected()) return Mode.UDP;
        if (bridgeActive) return Mode.BRIDGE;
        return Mode.CONNECTING;
    }

    public boolean connected() {
        return !closed && (udpConnected() || bridgeActive);
    }

    public double visibility() {
        if (closed) return 0;
        if (udpConnected() || bridgeActive) return 1.0;
        long seen = lastUdpSeen;
        return seen == 0 ? 0 : Math.clamp((UDP_VISIBILITY_FADE_MS - (System.currentTimeMillis() - seen)) / 1000.0, 0, 1);
    }

    public boolean shouldUseFallbackNow() {
        if (closed || udpConnected()) return false;
        if (udp == null || !udp.running() || udpUnreachableFast) return true;
        if (lastUdpSeen != 0) return true;
        return System.currentTimeMillis() - startedAt >= UDP_HANDSHAKE_TIMEOUT_MS;
    }

    public boolean isDisconnectionWarningReady() {
        return !closed && !connected() && System.currentTimeMillis() - startedAt >= DISCONNECT_WARNING_GRACE_MS;
    }

    long udpHeartbeatIntervalMs() {
        if (udpConnected()) return UDP_HEARTBEAT_ACTIVE_MS;
        if (bridgeActive || shouldUseFallbackNow()) return UDP_HEARTBEAT_FALLBACK_PROBE_MS;
        return UDP_HEARTBEAT_PROBING_MS;
    }

    public void acceptSessionServerTime(long serverTimeMs) {
        if (serverTimeMs > 0) {
            updateCoarseClock(serverTimeMs, smoothNowMs());
        }
    }

    public void acceptBridgeStates(List<RenderUpdate> updates, long serverTimeMs) {
        if (closed || updates == null || updates.isEmpty()) return;
        long received = System.currentTimeMillis();
        if (!udpConnected()) {
            activateBridge();
            if (serverTimeMs > 0) {
                updateCoarseClock(serverTimeMs, smoothNowMs());
            }
        }
        applyUpdates(updates, received);
    }

    public void acceptBridgeClock(long serverTimeMs, long echoClientTimeMs) {
        if (closed) return;
        if (!udpConnected()) {
            activateBridge();
            double receivedSmooth = smoothNowMs();
            if (echoClientTimeMs > 0 && serverTimeMs > 0) {
                updateRttClock(serverTimeMs, echoClientTimeMs, receivedSmooth, 5000.0, false);
            } else if (serverTimeMs > 0) {
                updateCoarseClock(serverTimeMs, receivedSmooth);
            }
        }
    }

    void onUdpAck(long serverTimeMs, long sentSmoothMs, double receivedSmoothMs, long receivedMs) {
        if (closed) return;
        updateRttClock(serverTimeMs, sentSmoothMs, receivedSmoothMs, 2000.0, true);
        boolean switchedFromBridge = bridgeActive;
        boolean firstConnect = lastUdpSeen == 0;
        lastUdpSeen = receivedMs;
        udpUnreachableFast = false;
        bridgeActive = false;
        fallbackLogged = false;
        if (switchedFromBridge) {
            LOGGER.info("Viewer UDP recovered at {}, switched back from MC bridge", endpoint());
        } else if (firstConnect) {
            LOGGER.info("Viewer UDP acknowledged by {}", endpoint());
        }
    }

    void onUdpStates(List<RenderUpdate> updates, long receivedMs) {
        if (closed || updates.isEmpty()) return;
        boolean switchedFromBridge = bridgeActive;
        lastUdpSeen = receivedMs;
        udpUnreachableFast = false;
        bridgeActive = false;
        fallbackLogged = false;
        if (switchedFromBridge) {
            LOGGER.info("Viewer UDP recovered at {}, switched back from MC bridge", endpoint());
        }
        applyUpdates(updates, receivedMs);
    }

    void onUdpUnreachable() {
        udpUnreachableFast = true;
    }

    private void activateBridge() {
        bridgeActive = true;
        if (!fallbackLogged && udp != null) {
            fallbackLogged = true;
            LOGGER.info("Viewer UDP unavailable for {}, switched to MC bridge channel (monokit:bridge)", endpoint());
        }
    }

    private void applyUpdates(List<RenderUpdate> updates, long received) {
        for (var update : updates) {
            if (!subscriptions.contains(update.id())) continue;
            states.compute(update.id(), (id, old) -> old == null || update.state().revision() > old.state().revision()
                    ? new Received(update.state(), received) : old);
            if (!subscriptions.contains(update.id())) states.remove(update.id());
        }
    }

    private void updateRttClock(long serverTimeMs, long sentMs, double receivedSmoothMs, double maxRttMs, boolean fromUdp) {
        double roundTrip = receivedSmoothMs - sentMs;
        if (roundTrip < -5.0 || roundTrip > maxRttMs) return;
        double safeRtt = Math.max(0.0, roundTrip);
        double offset = serverTimeMs - (sentMs + safeRtt * 0.5);
        synchronized (clockLock) {
            if (!fromUdp && udpClockSynced && udpConnected()) return;
            if (!synchronizedClock) {
                clockOffset = offset;
            } else {
                double diff = offset - clockOffset;
                if (Math.abs(diff) > 250.0) {
                    clockOffset = offset;
                } else {
                    clockOffset += Math.clamp(diff * 0.12, -4.0, 4.0);
                }
            }
            synchronizedClock = true;
            if (fromUdp) udpClockSynced = true;
        }
    }

    private void updateCoarseClock(long serverTimeMs, double nowSmoothMs) {
        synchronized (clockLock) {
            if (synchronizedClock) return;
            clockOffset = serverTimeMs - nowSmoothMs;
        }
    }

    @Override
    public void close() {
        closed = true;
        if (udp != null) udp.close();
        subscriptions = Set.of();
        states.clear();
    }

    public record Received(LightingState state, long at) {}
}

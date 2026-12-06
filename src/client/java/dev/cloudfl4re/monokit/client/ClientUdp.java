package dev.cloudfl4re.monokit.client;

import dev.cloudfl4re.monokit.model.LightingState;
import dev.cloudfl4re.monokit.network.SessionPayload;
import dev.cloudfl4re.monokit.network.UdpCodec;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ClientUdp implements AutoCloseable {
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("MonoKit");
    private final SessionPayload session;
    private final String host;
    private final ConcurrentHashMap<UUID, Received> states = new ConcurrentHashMap<>();
    private volatile Set<UUID> subscriptions = Set.of();
    private volatile DatagramSocket socket;
    private volatile boolean closed;
    private volatile boolean stopped;
    private volatile long lastSeen;
    private volatile double clockOffset;
    private long highestSequence = -1;
    private long sequenceWindow;
    private long outgoing;
    private boolean synchronizedClock;
    private boolean serverExtended;

    public ClientUdp(SessionPayload session, String host) {
        this.session = session;
        this.host = host;
        outgoing = Math.max(0, session.lastClientSequence());
        LOGGER.info("Starting viewer UDP at {}:{}", host, session.port());
        Thread.ofPlatform().daemon().name("MonoKit-client-udp").start(this::run);
    }

    public void subscribe(Set<UUID> ids) { subscriptions = ids; states.keySet().retainAll(ids); }
    public Map<UUID, Received> states() { return states; }
    public boolean running() { return !closed && !stopped; }
    public boolean matches(SessionPayload next, String nextHost) {
        return session.id().equals(next.id()) && Arrays.equals(session.key(), next.key())
                && host.equals(nextHost) && session.port() == next.port();
    }
    public String endpoint() { return host + ":" + session.port(); }
    public double serverTime() { return System.currentTimeMillis() + clockOffset; }
    public boolean connected() { return lastSeen != 0 && System.currentTimeMillis() - lastSeen <= 3000; }
    public double visibility() { return lastSeen == 0 ? 0 : Math.clamp((4000 - (System.currentTimeMillis() - lastSeen)) / 1000.0, 0, 1); }

    private void run() {
        try (DatagramSocket opened = new DatagramSocket()) {
            socket = opened;
            if (closed) return;
            opened.connect(new InetSocketAddress(host, session.port()));
            opened.setSoTimeout(250);
            byte[] buffer = new byte[UdpCodec.MAX_PACKET + 1];
            long heartbeat = 0;
            while (!closed) {
                long now = System.currentTimeMillis();
                if (now - heartbeat >= 1000) {
                    heartbeat = now;
                    byte[] payload = ByteBuffer.allocate(8).putLong(now).array();
                    if (serverExtended) {
                        byte[] extBytes = UdpCodec.encode(UdpCodec.HELLO_EXT, session.id(), ++outgoing, now, payload, session.key());
                        try { opened.send(new DatagramPacket(extBytes, extBytes.length)); }
                        catch (java.net.PortUnreachableException exception) { continue; }
                    } else {
                        byte[] bytes = UdpCodec.encode(UdpCodec.HELLO, session.id(), ++outgoing, now, payload, session.key());
                        byte[] extBytes = UdpCodec.encode(UdpCodec.HELLO_EXT, session.id(), ++outgoing, now, payload, session.key());
                        try {
                            opened.send(new DatagramPacket(bytes, bytes.length));
                            opened.send(new DatagramPacket(extBytes, extBytes.length));
                        } catch (java.net.PortUnreachableException exception) { continue; }
                    }
                }
                DatagramPacket datagram = new DatagramPacket(buffer, buffer.length);
                try { opened.receive(datagram); }
                catch (java.net.SocketTimeoutException | java.net.PortUnreachableException exception) { continue; }
                var packet = UdpCodec.decode(Arrays.copyOf(buffer, datagram.getLength()), session.key());
                if (packet == null || !packet.session().equals(session.id()) || !accept(packet.sequence())) continue;
                long received = System.currentTimeMillis();
                if (packet.type() == UdpCodec.ACK && packet.payload().length == 8) {
                    long sent = ByteBuffer.wrap(packet.payload()).getLong();
                    long roundTrip = received - sent;
                    if (roundTrip < 0 || roundTrip > 2000) continue;
                    double offset = packet.time() - (sent + roundTrip / 2.0);
                    if (!synchronizedClock) LOGGER.info("Viewer UDP acknowledged by {}:{}", host, session.port());
                    clockOffset = synchronizedClock ? clockOffset * 0.8 + offset * 0.2 : offset;
                    synchronizedClock = true;
                    lastSeen = received;
                } else if (packet.type() == UdpCodec.STATE) {
                    if (UdpCodec.isExtendedPayload(packet.payload())) serverExtended = true;
                    var updates = UdpCodec.readStates(packet.payload());
                    if (updates.isEmpty()) continue;
                    lastSeen = received;
                    for (var update : updates) {
                        if (!subscriptions.contains(update.id())) continue;
                        states.compute(update.id(), (id, old) -> old == null || update.state().revision() > old.state().revision() ?
                                new Received(update.state(), received) : old);
                        if (!subscriptions.contains(update.id())) states.remove(update.id());
                    }
                }
            }
        } catch (java.io.IOException | IllegalArgumentException exception) {
            if (!closed) LOGGER.warn("Viewer UDP {}:{} stopped: {}", host, session.port(), exception.getMessage());
        } finally {
            stopped = true;
        }
    }

    private boolean accept(long sequence) {
        if (sequence < 0) return false;
        if (sequence > highestSequence) {
            long distance = sequence - highestSequence;
            sequenceWindow = distance >= 64 ? 1 : (sequenceWindow << distance) | 1;
            highestSequence = sequence;
            return true;
        }
        long distance = highestSequence - sequence;
        if (distance >= 64 || (sequenceWindow & (1L << distance)) != 0) return false;
        sequenceWindow |= 1L << distance;
        return true;
    }

    @Override
    public void close() {
        closed = true;
        if (socket != null) socket.close();
        subscriptions = Set.of();
        states.clear();
    }

    public record Received(LightingState state, long at) {}
}

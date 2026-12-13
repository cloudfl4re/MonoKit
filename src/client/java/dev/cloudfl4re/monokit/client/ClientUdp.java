package dev.cloudfl4re.monokit.client;

import dev.cloudfl4re.monokit.network.SessionPayload;
import dev.cloudfl4re.monokit.network.UdpCodec;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.util.Arrays;

public final class ClientUdp implements AutoCloseable {
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("MonoKit");
    private final SessionPayload session;
    private final String host;
    private final ClientTransport transport;
    private volatile DatagramSocket socket;
    private volatile boolean closed;
    private volatile boolean stopped;
    private long highestSequence = -1;
    private long sequenceWindow;
    private long outgoing;
    private boolean serverExtended;
    private int unreachableCount;

    public ClientUdp(SessionPayload session, String host, ClientTransport transport) {
        this.session = session;
        this.host = host;
        this.transport = transport;
        outgoing = Math.max(0, session.lastClientSequence());
        LOGGER.info("Starting viewer UDP at {}:{}", host, session.port());
        Thread.ofPlatform().daemon().name("MonoKit-client-udp").start(this::run);
    }

    public boolean running() {
        return !closed && !stopped;
    }

    public static double smoothNowMs() {
        return ClientTransport.smoothNowMs();
    }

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
                long interval = transport.udpHeartbeatIntervalMs();
                if (heartbeat == 0 || now - heartbeat >= interval) {
                    heartbeat = now;
                    long smoothStamp = Math.round(ClientTransport.smoothNowMs());
                    byte[] payload = ByteBuffer.allocate(8).putLong(smoothStamp).array();
                    if (serverExtended) {
                        byte[] extBytes = UdpCodec.encode(UdpCodec.HELLO_EXT, session.id(), ++outgoing, now, payload, session.key());
                        try {
                            opened.send(new DatagramPacket(extBytes, extBytes.length));
                        } catch (java.net.PortUnreachableException exception) {
                            markUnreachable();
                            continue;
                        }
                    } else {
                        byte[] bytes = UdpCodec.encode(UdpCodec.HELLO, session.id(), ++outgoing, now, payload, session.key());
                        byte[] extBytes = UdpCodec.encode(UdpCodec.HELLO_EXT, session.id(), ++outgoing, now, payload, session.key());
                        try {
                            opened.send(new DatagramPacket(bytes, bytes.length));
                            opened.send(new DatagramPacket(extBytes, extBytes.length));
                        } catch (java.net.PortUnreachableException exception) {
                            markUnreachable();
                            continue;
                        }
                    }
                }
                DatagramPacket datagram = new DatagramPacket(buffer, buffer.length);
                try {
                    opened.receive(datagram);
                } catch (java.net.SocketTimeoutException exception) {
                    continue;
                } catch (java.net.PortUnreachableException exception) {
                    markUnreachable();
                    continue;
                }
                var packet = UdpCodec.decode(Arrays.copyOf(buffer, datagram.getLength()), session.key());
                if (packet == null || !packet.session().equals(session.id()) || !accept(packet.sequence())) continue;
                unreachableCount = 0;
                long received = System.currentTimeMillis();
                double receivedSmooth = ClientTransport.smoothNowMs();
                if (packet.type() == UdpCodec.ACK && packet.payload().length == 8) {
                    long sent = ByteBuffer.wrap(packet.payload()).getLong();
                    transport.onUdpAck(packet.time(), sent, receivedSmooth, received);
                } else if (packet.type() == UdpCodec.STATE) {
                    if (UdpCodec.isExtendedPayload(packet.payload())) serverExtended = true;
                    var updates = UdpCodec.readStates(packet.payload());
                    if (!updates.isEmpty()) {
                        transport.onUdpStates(updates, received);
                    }
                }
            }
        } catch (java.io.IOException | IllegalArgumentException exception) {
            if (!closed) {
                LOGGER.warn("Viewer UDP {}:{} stopped: {}", host, session.port(), exception.getMessage());
                transport.onUdpUnreachable();
            }
        } finally {
            stopped = true;
        }
    }

    private void markUnreachable() {
        if (++unreachableCount >= 2) {
            transport.onUdpUnreachable();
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
    }
}

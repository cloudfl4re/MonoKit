package dev.cloudfl4re.monokit.network;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

public final class UdpServer implements AutoCloseable {
    private final ConcurrentHashMap<UUID, UdpSession> sessions = new ConcurrentHashMap<>();
    private final DatagramSocket socket;
    private final ScheduledExecutorService sender = Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "MonoKit-udp-send"));
    private final AtomicBoolean flushScheduled = new AtomicBoolean(false);
    private final Thread receiver;
    private final Consumer<String> failure;
    private volatile boolean closed;

    public UdpServer(String host, int port, Consumer<String> failure) throws IOException {
        this.failure = failure;
        socket = new DatagramSocket(new InetSocketAddress(host, port));
        receiver = Thread.ofPlatform().name("MonoKit-udp-receive").start(this::receive);
        sender.scheduleAtFixedRate(this::broadcast, 50, 50, TimeUnit.MILLISECONDS);
    }

    public UdpSession create(UUID player, String name) {
        remove(player);
        UdpSession session = new UdpSession(player, name);
        sessions.put(session.id, session);
        return session;
    }

    public UdpSession createExternal(String name) {
        UdpSession session = new UdpSession(UUID.randomUUID(), name);
        sessions.put(session.id, session);
        return session;
    }

    public void remove(UUID player) {
        sessions.values().removeIf(session -> session.playerId.equals(player));
    }

    public void removeSession(UUID sessionId) {
        if (sessionId != null) sessions.remove(sessionId);
    }

    public Collection<UdpSession> sessions() { return List.copyOf(sessions.values()); }

    public boolean isClosed() { return closed; }

    public void flushNow() {
        if (closed) return;
        if (flushScheduled.compareAndSet(false, true)) {
            sender.execute(() -> {
                flushScheduled.set(false);
                broadcast();
            });
        }
    }

    private void receive() {
        byte[] buffer = new byte[UdpCodec.MAX_PACKET + 1];
        while (!closed) {
            try {
                DatagramPacket datagram = new DatagramPacket(buffer, buffer.length);
                socket.receive(datagram);
                byte[] bytes = Arrays.copyOf(buffer, datagram.getLength());
                UUID id = UdpCodec.session(bytes);
                UdpSession session = id == null ? null : sessions.get(id);
                if (session == null) continue;
                var packet = UdpCodec.decode(bytes, session.key);
                if (packet == null || (packet.type() != UdpCodec.HELLO && packet.type() != UdpCodec.HELLO_EXT)
                        || packet.sequence() <= session.clientSequence || packet.payload().length != 8) continue;
                long now = System.currentTimeMillis();
                boolean reconnected = !session.connected(now);
                session.clientSequence = packet.sequence();
                session.address = datagram.getSocketAddress();
                session.lastSeen = now;
                if (reconnected) {
                    session.forceFull = true;
                }
                if (packet.type() == UdpCodec.HELLO_EXT && !session.extended) {
                    session.extended = true;
                    session.forceFull = true;
                }
                send(session, UdpCodec.ACK, packet.payload());
            } catch (IOException exception) {
                if (!closed) { failure.accept(exception.getMessage()); close(); }
            }
        }
    }

    private void broadcast() {
        if (closed) return;
        long now = System.currentTimeMillis();
        try {
            for (UdpSession session : sessions.values()) {
                if (!session.connected(now)) continue;
                boolean full = session.forceFull || now - session.lastFull >= 1000;
                if (session.forceFull) session.forceFull = false;
                boolean ext = session.extended;
                int limit = ext ? UdpCodec.EXT_RECORDS_PER_PACKET : UdpCodec.RECORDS_PER_PACKET;
                List<RenderUpdate> current = session.updates;
                var currentIds = new HashSet<UUID>(Math.max(4, current.size() * 2));
                for (RenderUpdate update : current) currentIds.add(update.id());
                session.sent.keySet().retainAll(currentIds);
                var batch = new ArrayList<RenderUpdate>(limit);
                for (RenderUpdate update : current) {
                    if (!full && session.sent.getOrDefault(update.id(), -1L) >= update.state().revision()) continue;
                    batch.add(update);
                    session.sent.put(update.id(), update.state().revision());
                    if (batch.size() == limit) {
                        send(session, UdpCodec.STATE, ext ? UdpCodec.statesExt(batch) : UdpCodec.states(batch));
                        batch.clear();
                    }
                }
                if (!batch.isEmpty()) send(session, UdpCodec.STATE, ext ? UdpCodec.statesExt(batch) : UdpCodec.states(batch));
                if (full) session.lastFull = now;
            }
        } catch (IOException exception) {
            if (!closed) failure.accept(exception.getMessage());
        }
    }

    private void send(UdpSession session, byte type, byte[] body) throws IOException {
        byte[] bytes = UdpCodec.encode(type, session.id, session.outgoing.incrementAndGet(), System.currentTimeMillis(), body, session.key);
        socket.send(new DatagramPacket(bytes, bytes.length, session.address));
    }

    @Override
    public void close() {
        closed = true;
        socket.close();
        sender.shutdownNow();
        sessions.clear();
    }
}

package dev.cloudfl4re.monokit.lib.impl;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.cloudfl4re.monokit.lib.Gateway;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.group.DefaultChannelGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.compression.ZlibCodecFactory;
import io.netty.handler.codec.http.*;
import io.netty.handler.codec.http.websocketx.*;
import io.netty.handler.codec.http.websocketx.extensions.WebSocketServerExtensionHandler;
import io.netty.handler.codec.http.websocketx.extensions.compression.PerMessageDeflateServerExtensionHandshaker;
import io.netty.util.concurrent.GlobalEventExecutor;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class HttpGateway implements Gateway {
    private static final long PING_INTERVAL_MS = 20_000L;
    private static final long READ_TIMEOUT_MS = 90_000L;
    private static final long AUTH_WINDOW_MS = 60_000L;
    private static final int AUTH_MAX_FAILURES = 10;
    private static final int MAX_FAILURE_IPS = 1024;
    private final NioEventLoopGroup acceptors = new NioEventLoopGroup(1);
    private final NioEventLoopGroup workers = new NioEventLoopGroup(2);
    private final DefaultChannelGroup channels = new DefaultChannelGroup(GlobalEventExecutor.INSTANCE);
    private final ConcurrentHashMap<String, FailureBucket> authFailures = new ConcurrentHashMap<>();
    private final Set<String> sessions = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    @Override public boolean connected(String sessionId) {
        return sessions.contains(sessionId);
    }

    @Override
    public void start(String host, int port, Supplier<String> snapshot,
                      BiConsumer<String, Consumer<String>> commands, Supplier<String> authSecret) throws Exception {
        var bootstrap = new ServerBootstrap().group(acceptors, workers).channel(NioServerSocketChannel.class)
                .childOption(ChannelOption.SO_KEEPALIVE, true)
                .childOption(ChannelOption.TCP_NODELAY, true)
                .childHandler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel channel) {
                        channels.add(channel);
                        channel.pipeline().addLast(
                                new HttpServerCodec(),
                                new HttpObjectAggregator(65536),
                                new WebSocketServerExtensionHandler(new PerMessageDeflateServerExtensionHandshaker(
                                        3,
                                        ZlibCodecFactory.isSupportingWindowSizeAndMemLevel(),
                                        PerMessageDeflateServerExtensionHandshaker.MAX_WINDOW_SIZE,
                                        true,
                                        true)),
                                new ConnectionHandler(snapshot, commands, authSecret));
                    }
                });
        Channel bound = bootstrap.bind(host, port).sync().channel();
        channels.add(bound);
        if (closed) bound.close();
    }

    @Override
    public void close() {
        closed = true;
        channels.close();
        sessions.clear();
        authFailures.clear();
        acceptors.shutdownGracefully(0, 2, TimeUnit.SECONDS);
        workers.shutdownGracefully(0, 2, TimeUnit.SECONDS);
    }

    private boolean isAuthBlocked(String ip, long now) {
        FailureBucket bucket = authFailures.get(ip);
        if (bucket == null) return false;
        synchronized (bucket) {
            if (now - bucket.windowStart >= AUTH_WINDOW_MS) {
                authFailures.remove(ip, bucket);
                return false;
            }
            return bucket.count >= AUTH_MAX_FAILURES;
        }
    }

    private void recordAuthFailure(String ip, long now) {
        if (authFailures.size() >= MAX_FAILURE_IPS) {
            authFailures.entrySet().removeIf(entry -> now - entry.getValue().windowStart >= AUTH_WINDOW_MS);
            if (authFailures.size() >= MAX_FAILURE_IPS) authFailures.clear();
        }
        FailureBucket bucket = authFailures.computeIfAbsent(ip, ignored -> new FailureBucket(now));
        synchronized (bucket) {
            if (now - bucket.windowStart >= AUTH_WINDOW_MS) {
                bucket.windowStart = now;
                bucket.count = 1;
            } else {
                bucket.count++;
            }
        }
    }

    private void resetAuthFailures(String ip) {
        authFailures.remove(ip);
    }

    private static String normalizeKey(String raw) {
        if (raw == null) return "";
        return raw.trim().replace("-", "").toUpperCase(Locale.ROOT);
    }

    private static String extractToken(JsonObject obj) {
        if (obj.has("token") && obj.get("token").isJsonPrimitive()) return obj.get("token").getAsString();
        if (obj.has("key") && obj.get("key").isJsonPrimitive()) return obj.get("key").getAsString();
        if (obj.has("data") && obj.get("data").isJsonObject()) {
            JsonObject data = obj.getAsJsonObject("data");
            if (data.has("token") && data.get("token").isJsonPrimitive()) return data.get("token").getAsString();
            if (data.has("key") && data.get("key").isJsonPrimitive()) return data.get("key").getAsString();
        }
        return "";
    }

    private static String remoteIp(ChannelHandlerContext context) {
        if (context.channel().remoteAddress() instanceof InetSocketAddress isa && isa.getAddress() != null) {
            return isa.getAddress().getHostAddress();
        }
        return "unknown";
    }

    private static final class FailureBucket {
        long windowStart;
        int count;

        FailureBucket(long windowStart) {
            this.windowStart = windowStart;
        }
    }

    private final class ConnectionHandler extends SimpleChannelInboundHandler<Object> {
        private final Supplier<String> snapshot;
        private final BiConsumer<String, Consumer<String>> commands;
        private final Supplier<String> authSecret;
        private final String sessionId = UUID.randomUUID().toString();
        private boolean connected;
        private WebSocketServerHandshaker handshaker;
        private io.netty.util.concurrent.ScheduledFuture<?> updates;
        private io.netty.util.concurrent.ScheduledFuture<?> heartbeat;
        private io.netty.util.concurrent.ScheduledFuture<?> deadline;
        private String lastSnapshot;
        private long lastRead;
        private long window;
        private int requests;

        ConnectionHandler(Supplier<String> snapshot, BiConsumer<String, Consumer<String>> commands, Supplier<String> authSecret) {
            this.snapshot = snapshot;
            this.commands = commands;
            this.authSecret = authSecret;
        }

        @Override
        public void channelActive(ChannelHandlerContext context) {
            lastRead = System.currentTimeMillis();
            deadline = context.executor().schedule(() -> {
                if (!connected) context.close();
            }, 15, TimeUnit.SECONDS);
        }

        private void startSession(ChannelHandlerContext context) {
            if (closed || connected || !context.channel().isActive()) return;
            connected = true;
            sessions.add(sessionId);
            lastRead = System.currentTimeMillis();
            if (deadline != null) deadline.cancel(false);
            context.writeAndFlush(new TextWebSocketFrame("{\"type\":\"authenticated\",\"version\":1,\"sessionId\":\"" + sessionId + "\"}"));
            commands.accept("{\"version\":1,\"requestId\":\"_connect\",\"_internal\":true,\"_session\":\"" + sessionId
                    + "\",\"op\":\"session.connect\",\"data\":{}}", ignored -> {});
            updates = context.executor().scheduleAtFixedRate(() -> {
                String value = snapshot.get();
                if (context.channel().isWritable() && value != null && !value.equals(lastSnapshot)) {
                    lastSnapshot = value;
                    context.writeAndFlush(new TextWebSocketFrame(value));
                }
            }, 0, 100, TimeUnit.MILLISECONDS);
            heartbeat = context.executor().scheduleAtFixedRate(() -> {
                if (!context.channel().isActive()) return;
                if (System.currentTimeMillis() - lastRead > READ_TIMEOUT_MS) {
                    context.close();
                    return;
                }
                if (context.channel().isWritable()) {
                    context.writeAndFlush(new PingWebSocketFrame());
                }
            }, PING_INTERVAL_MS, PING_INTERVAL_MS, TimeUnit.MILLISECONDS);
        }

        @Override
        protected void channelRead0(ChannelHandlerContext context, Object message) throws Exception {
            lastRead = System.currentTimeMillis();
            if (message instanceof FullHttpRequest request) {
                http(context, request);
            } else if (message instanceof CloseWebSocketFrame frame) {
                if (handshaker != null) handshaker.close(context.channel(), frame.retain());
            } else if (message instanceof PingWebSocketFrame frame) {
                context.writeAndFlush(new PongWebSocketFrame(frame.content().retain()));
            } else if (message instanceof PongWebSocketFrame) {
            } else if (message instanceof TextWebSocketFrame frame) {
                if (!frame.isFinalFragment()) { context.close(); return; }
                String text = frame.text();
                JsonObject obj;
                try {
                    var parsed = JsonParser.parseString(text);
                    if (!parsed.isJsonObject()) {
                        if (!connected) sendAuthFailedAndClose(context);
                        else context.close();
                        return;
                    }
                    obj = parsed.getAsJsonObject();
                } catch (RuntimeException exception) {
                    if (!connected) sendAuthFailedAndClose(context);
                    else context.close();
                    return;
                }
                String op = obj.has("op") && obj.get("op").isJsonPrimitive() ? obj.get("op").getAsString() : "";
                if (!connected) {
                    String ip = remoteIp(context);
                    long now = System.currentTimeMillis();
                    if (isAuthBlocked(ip, now)) {
                        sendAuthFailedAndClose(context);
                        return;
                    }
                    if (!"auth".equals(op)) {
                        recordAuthFailure(ip, now);
                        sendAuthFailedAndClose(context);
                        return;
                    }
                    String expected = normalizeKey(authSecret.get());
                    String provided = normalizeKey(extractToken(obj));
                    boolean ok = !expected.isEmpty() && !provided.isEmpty() && MessageDigest.isEqual(
                            provided.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8));
                    if (!ok) {
                        recordAuthFailure(ip, now);
                        sendAuthFailedAndClose(context);
                        return;
                    }
                    resetAuthFailures(ip);
                    startSession(context);
                    return;
                }
                if ("auth".equals(op)) {
                    context.writeAndFlush(new TextWebSocketFrame("{\"type\":\"authenticated\",\"version\":1,\"sessionId\":\"" + sessionId + "\"}"));
                    return;
                }
                if ("session.disconnect".equals(op) || "session.connect".equals(op)) {
                    var result = new JsonObject();
                    result.addProperty("type", "result");
                    if (obj.has("requestId") && obj.get("requestId").isJsonPrimitive()) {
                        result.addProperty("requestId", obj.get("requestId").getAsString());
                    }
                    result.addProperty("ok", false);
                    result.addProperty("message", "invalid");
                    context.writeAndFlush(new TextWebSocketFrame(result.toString()));
                    return;
                }
                obj.remove("_internal");
                obj.addProperty("_session", sessionId);
                text = obj.toString();
                long now = System.currentTimeMillis();
                if (now - window >= 1000) { window = now; requests = 0; }
                if (++requests > 80) { context.close(); return; }
                commands.accept(text, reply -> context.executor().execute(() -> {
                    if (context.channel().isActive() && context.channel().isWritable()) {
                        context.writeAndFlush(new TextWebSocketFrame(reply));
                    }
                }));
            } else if (message instanceof WebSocketFrame) {
                context.close();
            }
        }

        private void sendAuthFailedAndClose(ChannelHandlerContext context) {
            if (context.channel().isActive()) {
                context.write(new TextWebSocketFrame("{\"type\":\"auth_failed\",\"version\":1}"));
                context.writeAndFlush(new CloseWebSocketFrame(4001, "auth_failed"))
                        .addListener(ChannelFutureListener.CLOSE);
            } else {
                context.close();
            }
        }

        private void http(ChannelHandlerContext context, FullHttpRequest request) throws Exception {
            String host = request.headers().get(HttpHeaderNames.HOST, "");
            URI authority;
            try { authority = URI.create("http://" + host); }
            catch (IllegalArgumentException exception) { context.close(); return; }
            if (authority.getHost() == null || authority.getRawUserInfo() != null ||
                    !host.equalsIgnoreCase(authority.getRawAuthority())) { context.close(); return; }
            String path = new QueryStringDecoder(request.uri()).path();
            if (path.equals("/ws")) {
                String origin = request.headers().get(HttpHeaderNames.ORIGIN, "");
                URI source;
                try { source = URI.create(origin); }
                catch (IllegalArgumentException exception) { context.close(); return; }
                if ((!origin.isBlank() && (!("http".equals(source.getScheme()) || "https".equals(source.getScheme()))
                        || !host.equalsIgnoreCase(source.getRawAuthority()))) || channels.size() > 128) {
                    context.close(); return;
                }
                var factory = new WebSocketServerHandshakerFactory("ws://" + host + "/ws", null, true, 262144);
                handshaker = factory.newHandshaker(request);
                if (handshaker == null) {
                    WebSocketServerHandshakerFactory.sendUnsupportedVersionResponse(context.channel());
                } else {
                    handshaker.handshake(context.channel(), request);
                }
                return;
            }
            response(context, HttpResponseStatus.NOT_FOUND, new byte[0], "text/plain");
        }

        private void response(ChannelHandlerContext context, HttpResponseStatus status, byte[] body, String mime) {
            var response = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status, Unpooled.wrappedBuffer(body));
            response.headers().set(HttpHeaderNames.CONTENT_TYPE, mime).setInt(HttpHeaderNames.CONTENT_LENGTH, body.length)
                    .set(HttpHeaderNames.CACHE_CONTROL, "no-store").set("X-Content-Type-Options", "nosniff")
                    .set("Content-Security-Policy", "default-src 'self'; connect-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'");
            context.writeAndFlush(response).addListener(io.netty.channel.ChannelFutureListener.CLOSE);
        }

        @Override
        public void channelInactive(ChannelHandlerContext context) {
            if (updates != null) updates.cancel(false);
            if (heartbeat != null) heartbeat.cancel(false);
            if (deadline != null) deadline.cancel(false);
            if (connected) {
                sessions.remove(sessionId);
                commands.accept("{\"version\":1,\"requestId\":\"_disconnect\",\"_internal\":true,\"_session\":\"" + sessionId
                        + "\",\"op\":\"session.disconnect\",\"data\":{}}", ignored -> {});
            }
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext context, Throwable cause) { context.close(); }
    }
}

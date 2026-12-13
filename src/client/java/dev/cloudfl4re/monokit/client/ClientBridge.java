package dev.cloudfl4re.monokit.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.cloudfl4re.monokit.client.audio.ClientMic;
import dev.cloudfl4re.monokit.client.audio.ClientMicrophones;
import dev.cloudfl4re.monokit.client.audio.ClientSpeaker;
import dev.cloudfl4re.monokit.client.audio.ClientSpeakers;
import dev.cloudfl4re.monokit.client.audio.SpeakerOverlayRenderer;
import dev.cloudfl4re.monokit.client.audio.VideoPlayerAudioBridge;
import dev.cloudfl4re.monokit.model.FixtureKind;
import dev.cloudfl4re.monokit.model.SpeakerChannel;
import dev.cloudfl4re.monokit.model.SpeakerState;
import dev.cloudfl4re.monokit.network.BridgePayload;
import dev.cloudfl4re.monokit.network.SessionPayload;
import dev.cloudfl4re.monokit.network.UdpCodec;
import dev.cloudfl4re.monokit.network.ViewerSyncPayload;
import java.util.HashMap;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.neoforged.neoforge.network.payload.MinecraftRegisterPayload;

public final class ClientBridge {
    private static final HashMap<UUID,ClientFixture> staged=new HashMap<>();
    private static final HashMap<UUID,ClientSpeaker> stagedSpeakers=new HashMap<>();
    private static final HashMap<UUID,ClientMic> stagedMics=new HashMap<>();
    private static long generation=-1;
    private static long speakerGeneration=-1;
    private static long micGeneration=-1;
    private static boolean directoryReady;
    private static boolean fallbackRequested;
    private static int syncDelay;
    private static volatile Runnable consoleToggle;
    private static volatile Consumer<String> consoleEndpoint;
    private static volatile Runnable consoleClose;
    private static volatile BiConsumer<String, String> consoleCredentials;
    private static volatile String lastWsEndpoint;
    private static volatile String lastWsKey;
    private ClientBridge(){}
    public static void attachConsole(Runnable toggle, Consumer<String> endpoint, Runnable close) {
        attachConsole(toggle, endpoint, close, null);
    }
    public static void attachConsole(Runnable toggle, Consumer<String> endpoint, Runnable close,
                                     BiConsumer<String, String> credentials) {
        consoleToggle = toggle;
        consoleEndpoint = endpoint;
        consoleClose = close;
        consoleCredentials = credentials;
        String cached = lastWsEndpoint;
        String cachedKey = lastWsKey;
        if (cached != null && !cached.isBlank()) {
            if (cachedKey != null && !cachedKey.isBlank() && credentials != null) {
                credentials.accept(cached, cachedKey);
            } else if (endpoint != null) {
                endpoint.accept(cached);
            }
        }
    }
    public static void notifyDisconnect() {
        lastWsEndpoint = null;
        lastWsKey = null;
        Runnable close = consoleClose;
        if (close != null) close.run();
    }
    public static void register(Connection connection) {
        connection.send(new ServerboundCustomPayloadPacket(new MinecraftRegisterPayload(Set.of(BridgePayload.TYPE.id()))));
    }
    public static void tick() {
        var minecraft = Minecraft.getInstance();
        var connection = minecraft.getConnection();
        if (minecraft.player == null || connection == null || minecraft.hasSingleplayerServer()) return;
        var transport = ClientConnection.current();
        if (transport == null || !transport.running()) {
            if (syncDelay > 0) { syncDelay--; return; }
            syncDelay = 60;
            if (!connection.hasChannel(ViewerSyncPayload.TYPE)) return;
            if (transport == null) register(connection.getConnection());
            connection.send(new ServerboundCustomPayloadPacket(ViewerSyncPayload.sync(true)));
            return;
        }
        boolean needsDirectory = !directoryReady;
        if (transport.udpConnected()) {
            fallbackRequested = false;
            if (!needsDirectory) return;
            if (syncDelay > 0) { syncDelay--; return; }
            syncDelay = 60;
            if (!connection.hasChannel(ViewerSyncPayload.TYPE)) return;
            connection.send(new ServerboundCustomPayloadPacket(ViewerSyncPayload.sync(true)));
            return;
        }
        if (transport.shouldUseFallbackNow()) {
            boolean firstFallback = !fallbackRequested;
            if (!firstFallback && syncDelay > 0) { syncDelay--; return; }
            fallbackRequested = true;
            syncDelay = (needsDirectory || !transport.bridgeActive()) ? 40 : 200;
            if (!connection.hasChannel(ViewerSyncPayload.TYPE)) return;
            connection.send(new ServerboundCustomPayloadPacket(
                    ViewerSyncPayload.bridgeFallback(needsDirectory, Math.round(ClientTransport.smoothNowMs()))));
            return;
        }
        if (!needsDirectory) return;
        if (syncDelay > 0) { syncDelay--; return; }
        syncDelay = 60;
        if (!connection.hasChannel(ViewerSyncPayload.TYPE)) return;
        connection.send(new ServerboundCustomPayloadPacket(ViewerSyncPayload.sync(true)));
    }
    public static String renderStatus() {
        var transport = ClientConnection.current();
        if (transport == null) return Component.translatable("message.monokit.wait_session").getString();
        if (!transport.running()) return Component.translatable("message.monokit.wait_udp", transport.endpoint()).getString();
        var mode = transport.mode();
        if (mode == ClientTransport.Mode.CONNECTING) {
            if (transport.shouldUseFallbackNow()) {
                return Component.translatable("message.monokit.wait_bridge").getString();
            }
            return Component.translatable("message.monokit.wait_udp", transport.endpoint()).getString();
        }
        if (!directoryReady) return Component.translatable("message.monokit.wait_fixtures").getString();
        String key = mode == ClientTransport.Mode.UDP
                ? "message.monokit.render_online_udp"
                : "message.monokit.render_online_bridge";
        return Component.translatable(key, transport.states().size(), ClientFixtures.all().size()).getString();
    }
    public static String videoScreensJson() {
        return VideoPlayerAudioBridge.activeScreensJson();
    }
    public static void accept(String text){
        var json=JsonParser.parseString(text).getAsJsonObject();
        switch(json.get("type").getAsString()){
            case "console" -> {
                String ws = json.has("ws") && json.get("ws").isJsonPrimitive() ? json.get("ws").getAsString() : "";
                String key = json.has("key") && json.get("key").isJsonPrimitive() ? json.get("key").getAsString() : "";
                if (!ws.isBlank()) lastWsEndpoint = ws;
                if (!key.isBlank()) {
                    lastWsKey = key;
                    BiConsumer<String, String> credentials = consoleCredentials;
                    if (credentials != null) credentials.accept(ws, key);
                }
                Runnable toggle = consoleToggle;
                if (toggle != null) toggle.run();
            }
            case "session" -> {
                if(json.get("version").getAsInt()!=3)return;
                var key=java.util.Base64.getDecoder().decode(json.get("key").getAsString());if(key.length!=32)return;
                long sequence = json.has("lastClientSequence") ? json.get("lastClientSequence").getAsLong() : 0;
                int port = json.get("port").getAsInt();
                boolean udpEnabled = json.has("udpEnabled") && json.get("udpEnabled").isJsonPrimitive()
                        ? json.get("udpEnabled").getAsBoolean()
                        : port > 0;
                boolean fallbackSupported = json.has("fallbackSupported") && json.get("fallbackSupported").isJsonPrimitive()
                        && json.get("fallbackSupported").getAsBoolean();
                long serverTime = json.has("serverTime") && json.get("serverTime").isJsonPrimitive()
                        ? json.get("serverTime").getAsLong() : 0L;
                var session = new SessionPayload(UUID.fromString(json.get("id").getAsString()), key,
                        json.get("host").getAsString(), port, sequence, udpEnabled, fallbackSupported, serverTime);
                if (ClientConnection.open(session)) {
                    fallbackRequested = false;
                    clearDirectory();
                }
                String ws = json.get("ws").getAsString();
                lastWsEndpoint = ws;
                Consumer<String> endpoint = consoleEndpoint;
                if (endpoint != null) endpoint.accept(ws);
            }
            case "states" -> {
                var transport = ClientConnection.current();
                if (transport == null || !json.has("data") || !json.get("data").isJsonPrimitive()) return;
                long serverTime = json.has("time") && json.get("time").isJsonPrimitive()
                        ? json.get("time").getAsLong() : 0L;
                try {
                    byte[] raw = java.util.Base64.getDecoder().decode(json.get("data").getAsString());
                    var updates = UdpCodec.readStatesExt(raw);
                    if (!updates.isEmpty()) {
                        transport.acceptBridgeStates(updates, serverTime);
                    }
                } catch (IllegalArgumentException ignored) {
                }
            }
            case "clock" -> {
                var transport = ClientConnection.current();
                if (transport == null) return;
                long serverTime = json.has("time") && json.get("time").isJsonPrimitive()
                        ? json.get("time").getAsLong() : 0L;
                long echo = json.has("echo") && json.get("echo").isJsonPrimitive()
                        ? json.get("echo").getAsLong() : 0L;
                transport.acceptBridgeClock(serverTime, echo);
            }
            case "fixtures" -> {
                long batch=json.get("generation").getAsLong();
                if(json.get("reset").getAsBoolean()){generation=batch;staged.clear();}
                if(batch!=generation)return;
                for(var element:json.getAsJsonArray("entries")){
                    var f=element.getAsJsonObject();UUID id=UUID.fromString(f.get("id").getAsString());
                    String follow = f.has("follow") && !f.get("follow").isJsonNull() ? f.get("follow").getAsString() : "";
                    staged.put(id,new ClientFixture(id,new BlockPos(f.get("x").getAsInt(),f.get("y").getAsInt(),f.get("z").getAsInt()),FixtureKind.valueOf(f.get("kind").getAsString().toUpperCase(java.util.Locale.ROOT)),f.get("facing").getAsString(),follow));
                    if(staged.size()>4096){staged.clear();generation=-1;return;}
                }
                if(json.get("last").getAsBoolean()){
                    ClientFixtures.replace(staged);
                    ClientConnection.subscribe(staged.keySet());
                    directoryReady = true;
                }
            }
            case "follow" -> {
                UUID id = UUID.fromString(json.get("id").getAsString());
                String target = json.has("target") && !json.get("target").isJsonNull() ? json.get("target").getAsString() : "";
                ClientFixtures.setFollowTarget(id, target);
                var stagedFixture = staged.get(id);
                if (stagedFixture != null) staged.put(id, stagedFixture.withFollowTarget(target));
            }
            case "speakers" -> {
                long batch = json.get("generation").getAsLong();
                if (json.get("reset").getAsBoolean()) {
                    speakerGeneration = batch;
                    stagedSpeakers.clear();
                }
                if (batch != speakerGeneration) return;
                for (var element : json.getAsJsonArray("entries")) {
                    ClientSpeaker sp = parseSpeaker(element.getAsJsonObject());
                    if (sp != null) stagedSpeakers.put(sp.id(), sp);
                    if (stagedSpeakers.size() > 4096) {
                        stagedSpeakers.clear();
                        speakerGeneration = -1;
                        return;
                    }
                }
                if (json.get("last").getAsBoolean()) {
                    ClientSpeakers.replace(stagedSpeakers);
                }
            }
            case "speaker" -> {
                ClientSpeaker sp = parseSpeaker(json);
                if (sp != null) {
                    ClientSpeakers.upsert(sp);
                    stagedSpeakers.put(sp.id(), sp);
                    SpeakerOverlayRenderer.notifySpeakerUpdated(sp);
                }
            }
            case "mics" -> {
                long batch = json.get("generation").getAsLong();
                if (json.get("reset").getAsBoolean()) {
                    micGeneration = batch;
                    stagedMics.clear();
                }
                if (batch != micGeneration) return;
                for (var element : json.getAsJsonArray("entries")) {
                    ClientMic mic = parseMic(element.getAsJsonObject());
                    if (mic != null) stagedMics.put(mic.id(), mic);
                    if (stagedMics.size() > 4096) {
                        stagedMics.clear();
                        micGeneration = -1;
                        return;
                    }
                }
                if (json.get("last").getAsBoolean()) {
                    ClientMicrophones.replace(stagedMics);
                }
            }
            case "mic" -> {
                ClientMic mic = parseMic(json);
                if (mic != null) {
                    ClientMicrophones.upsert(mic);
                    stagedMics.put(mic.id(), mic);
                }
            }
            case "mic_remove" -> {
                try {
                    UUID id = UUID.fromString(json.get("id").getAsString());
                    ClientMicrophones.remove(id);
                    stagedMics.remove(id);
                } catch (RuntimeException ignored) {
                }
            }
            default -> { }
        }
    }
    private static ClientSpeaker parseSpeaker(JsonObject f) {
        try {
            UUID id = UUID.fromString(f.get("id").getAsString());
            FixtureKind kind = FixtureKind.valueOf(f.get("kind").getAsString().toUpperCase(java.util.Locale.ROOT));
            if (!kind.isSpeaker()) return null;
            String name = f.has("name") && !f.get("name").isJsonNull() ? f.get("name").getAsString() : "";
            String facing = f.has("facing") && !f.get("facing").isJsonNull() ? f.get("facing").getAsString() : "north";
            String mount = f.has("mount") && !f.get("mount").isJsonNull() ? f.get("mount").getAsString() : "floor";
            String stageId = f.has("stageId") && !f.get("stageId").isJsonNull() ? f.get("stageId").getAsString() : "";
            BlockPos pos = new BlockPos(f.get("x").getAsInt(), f.get("y").getAsInt(), f.get("z").getAsInt());
            boolean enabled = !f.has("enabled") || f.get("enabled").getAsBoolean();
            SpeakerChannel channel = SpeakerChannel.parse(f.has("channel") && !f.get("channel").isJsonNull() ? f.get("channel").getAsString() : "mono");
            double gain = f.has("gain") && f.get("gain").isJsonPrimitive() ? f.get("gain").getAsDouble() : 1.0;
            double maxDist = f.has("maxDistance") && f.get("maxDistance").isJsonPrimitive()
                    ? f.get("maxDistance").getAsDouble()
                    : SpeakerState.defaultMaxDistance(kind);
            String videoTarget = f.has("videoTarget") && !f.get("videoTarget").isJsonNull() ? f.get("videoTarget").getAsString() : "";
            long rev = f.has("revision") && f.get("revision").isJsonPrimitive() ? f.get("revision").getAsLong() : 0L;
            return new ClientSpeaker(id, name, pos, kind, facing, mount, stageId, enabled, channel, gain, maxDist, videoTarget, rev);
        } catch (RuntimeException ignored) {
            return null;
        }
    }
    private static ClientMic parseMic(JsonObject m) {
        try {
            UUID id = UUID.fromString(m.get("id").getAsString());
            String name = m.has("name") && !m.get("name").isJsonNull() ? m.get("name").getAsString() : "";
            boolean stand = m.has("stand") && m.get("stand").isJsonPrimitive() && m.get("stand").getAsBoolean();
            BlockPos pos = stand
                    ? new BlockPos(m.get("x").getAsInt(), m.get("y").getAsInt(), m.get("z").getAsInt())
                    : BlockPos.ZERO;
            String stageId = m.has("stageId") && !m.get("stageId").isJsonNull() ? m.get("stageId").getAsString() : "";
            boolean enabled = m.has("enabled") && m.get("enabled").isJsonPrimitive() && m.get("enabled").getAsBoolean();
            boolean locked = m.has("locked") && m.get("locked").isJsonPrimitive() && m.get("locked").getAsBoolean();
            boolean earMonitor = m.has("earMonitor") && m.get("earMonitor").isJsonPrimitive() && m.get("earMonitor").getAsBoolean();
            double gain = m.has("gain") && m.get("gain").isJsonPrimitive() ? m.get("gain").getAsDouble() : 1.0;
            UUID activeUserId = null;
            if (m.has("activeUserId") && m.get("activeUserId").isJsonPrimitive()) {
                String rawUser = m.get("activeUserId").getAsString();
                if (!rawUser.isEmpty()) activeUserId = UUID.fromString(rawUser);
            }
            String activeUserName = m.has("activeUserName") && !m.get("activeUserName").isJsonNull()
                    ? m.get("activeUserName").getAsString() : "";
            long rev = m.has("revision") && m.get("revision").isJsonPrimitive() ? m.get("revision").getAsLong() : 0L;
            return new ClientMic(id, name, stand, pos, stageId, enabled, locked, earMonitor, gain, activeUserId, activeUserName, rev);
        } catch (RuntimeException ignored) {
            return null;
        }
    }
    public static void clearDirectory(){
        ClientFixtures.clear();
        ClientSpeakers.clear();
        ClientMicrophones.clear();
        ClientConnection.subscribe(Set.of());
        staged.clear();
        stagedSpeakers.clear();
        stagedMics.clear();
        generation = -1;
        speakerGeneration = -1;
        micGeneration = -1;
        directoryReady = false;
        fallbackRequested = false;
        syncDelay = 0;
    }
}

package dev.cloudfl4re.monokit.client;

import com.google.gson.JsonParser;
import dev.cloudfl4re.monokit.model.FixtureKind;
import dev.cloudfl4re.monokit.network.BridgePayload;
import dev.cloudfl4re.monokit.network.SessionPayload;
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
    private static long generation=-1;
    private static boolean directoryReady;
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
        if (syncDelay > 0) { syncDelay--; return; }
        var minecraft = Minecraft.getInstance();
        var connection = minecraft.getConnection();
        if (minecraft.player == null || connection == null || minecraft.hasSingleplayerServer()) return;
        var udp = ClientConnection.current();
        boolean needsDirectory = udp == null || !udp.running() || !directoryReady;
        if (!needsDirectory && udp.connected()) return;
        syncDelay = needsDirectory ? 60 : 200;
        if (!connection.hasChannel(ViewerSyncPayload.TYPE)) return;
        if (udp == null) register(connection.getConnection());
        connection.send(new ServerboundCustomPayloadPacket(new ViewerSyncPayload(needsDirectory)));
    }
    public static String renderStatus() {
        var udp = ClientConnection.current();
        if (udp == null) return Component.translatable("message.monokit.wait_session").getString();
        if (!udp.connected() || !udp.running()) return Component.translatable("message.monokit.wait_udp", udp.endpoint()).getString();
        if (!directoryReady) return Component.translatable("message.monokit.wait_fixtures").getString();
        return Component.translatable("message.monokit.render_online", udp.states().size(), ClientFixtures.all().size()).getString();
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
                var session = new SessionPayload(UUID.fromString(json.get("id").getAsString()), key,
                        json.get("host").getAsString(), json.get("port").getAsInt(), sequence);
                if (ClientConnection.open(session)) clearDirectory();
                String ws = json.get("ws").getAsString();
                lastWsEndpoint = ws;
                Consumer<String> endpoint = consoleEndpoint;
                if (endpoint != null) endpoint.accept(ws);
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
            default -> { }
        }
    }
    public static void clearDirectory(){
        ClientFixtures.clear();
        ClientConnection.subscribe(Set.of());
        staged.clear();
        generation = -1;
        directoryReady = false;
        syncDelay = 0;
    }
}

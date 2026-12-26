package dev.cloudfl4re.monokit.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.cloudfl4re.monokit.config.ServerSettings;
import dev.cloudfl4re.monokit.model.FixtureKind;
import dev.cloudfl4re.monokit.model.FixtureRecord;
import dev.cloudfl4re.monokit.model.SpeakerState;
import dev.cloudfl4re.monokit.network.PluginWire;
import dev.cloudfl4re.monokit.network.RenderUpdate;
import dev.cloudfl4re.monokit.network.UdpCodec;
import dev.cloudfl4re.monokit.network.UdpServer;
import dev.cloudfl4re.monokit.network.UdpSession;
import dev.cloudfl4re.monokit.service.FixtureManager;
import dev.cloudfl4re.monokit.service.MicrophoneManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class SubscriptionManager {
    private static final int MAX_EXTERNAL_VIEWERS = 32;
    private static final long EXTERNAL_IDLE_TIMEOUT_MS = 60_000L;
    private static final long SERVER_UDP_FALLBACK_GRACE_MS = 3_500L;
    private static final int AUDIO_PAGE_SIZE = 24;
    private static final int CLIENT_DIRECTORY_LIMIT = 4096;
    private final JavaPlugin plugin;
    private final UdpServer udp;
    private final FixtureManager fixtures;
    private final MicrophoneManager microphones;
    private final ConcurrentHashMap<UUID,Viewer> viewers=new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ExternalViewer> externalViewers = new ConcurrentHashMap<>();
    private long generation;
    public SubscriptionManager(JavaPlugin plugin,UdpServer udp,FixtureManager fixtures,MicrophoneManager microphones){this.plugin=plugin;this.udp=udp;this.fixtures=fixtures;this.microphones=microphones;}
    public boolean udpAvailable() { return udp != null && !udp.isClosed(); }
    public void login(Player player,ServerSettings.Snapshot settings){
        if (!listens(player) || viewers.containsKey(player.getUniqueId())) return;
        sendSession(player, viewer(player).session, settings);
    }
    public void sync(Player player, ServerSettings.Snapshot settings, boolean directory) {
        if (!listens(player)) return;
        Viewer viewer = viewer(player);
        long now = System.nanoTime();
        if (viewer.lastSync != 0 && now - viewer.lastSync < 2_000_000_000L) return;
        viewer.lastSync = now;
        if (directory) {
            resetDirectories(viewer);
        }
        sendSession(player, viewer.session, settings);
    }
    public void requestBridgeFallback(Player player, ServerSettings.Snapshot settings, boolean directory, long clientTime) {
        if (!listens(player)) return;
        Viewer viewer = viewer(player);
        long nowNanos = System.nanoTime();
        if (viewer.bridgeFallbackRequested && !directory && viewer.lastBridgeSync != 0 && nowNanos - viewer.lastBridgeSync < 2_000_000_000L) {
            return;
        }
        viewer.lastBridgeSync = nowNanos;
        if (directory) {
            resetDirectories(viewer);
        }
        long nowMs = System.currentTimeMillis();
        if (udpAvailable() && viewer.session.connected(nowMs)) {
            if (directory) {
                sendSession(player, viewer.session, settings);
            }
            return;
        }
        if (!viewer.bridgeActive) {
            viewer.sentBridgeRevision.clear();
        }
        viewer.bridgeFallbackRequested = true;
        send(player, BridgeStateEncoder.encodeClock(nowMs, clientTime));
    }
    private static void resetDirectories(Viewer viewer) {
        viewer.directory = null;
        viewer.sentFollow.clear();
        viewer.sentBridgeRevision.clear();
        viewer.speakerDirectory = null;
        viewer.sentSpeakerRevision.clear();
        viewer.micDirectory = null;
        viewer.sentMicRevision.clear();
    }
    private static boolean listens(Player player) {
        return player.isOnline() && player.getListeningPluginChannels().contains(PluginWire.CHANNEL);
    }
    private Viewer viewer(Player player) {
        return viewers.computeIfAbsent(player.getUniqueId(), id -> new Viewer(
                udpAvailable() ? udp.create(id, player.getName()) : new UdpSession(id, player.getName())));
    }
    private void sendSession(Player player, UdpSession session, ServerSettings.Snapshot settings) {
        boolean udpUp = udpAvailable();
        var message=new JsonObject();message.addProperty("type","session");message.addProperty("version",3);
        message.addProperty("id",session.id.toString());message.addProperty("key",java.util.Base64.getEncoder().encodeToString(session.key));
        message.addProperty("lastClientSequence",session.clientSequence);
        message.addProperty("host",settings.advertisedHost());message.addProperty("port",udpUp ? settings.advertisedPort() : 0);
        message.addProperty("udpEnabled", udpUp);
        message.addProperty("fallbackSupported", true);
        message.addProperty("serverTime", System.currentTimeMillis());
        message.addProperty("ws",settings.wsEndpoint());send(player,message);
    }
    public void logout(UUID id){if(udp!=null)udp.remove(id);viewers.remove(id);}
    public JsonObject subscribeExternal(String wsSessionId, String label, String stageId, String dimension,
                                        ServerSettings.Snapshot settings) {
        if (!udpAvailable()) throw new IllegalArgumentException("udp_unavailable");
        if (wsSessionId == null || wsSessionId.isBlank()) throw new IllegalArgumentException("invalid");
        unsubscribeExternal(wsSessionId);
        long now = System.currentTimeMillis();
        pruneExpiredExternal(now);
        if (externalViewers.size() >= MAX_EXTERNAL_VIEWERS) throw new IllegalArgumentException("invalid");
        String safeLabel = (label == null || label.isBlank()) ? "Desktop" : label.trim();
        if (safeLabel.length() > 32) safeLabel = safeLabel.substring(0, 32);
        String safeStage = stageId == null ? "" : stageId.trim();
        String safeDim = dimension == null ? "" : dimension.trim();
        UdpSession session = udp.createExternal(safeLabel);
        ExternalViewer viewer = new ExternalViewer(wsSessionId, session, safeStage, safeDim, now);
        viewer.session.updates = computeExternalUpdates(viewer, this::render);
        externalViewers.put(wsSessionId, viewer);

        var result = new JsonObject();
        result.addProperty("id", session.id.toString());
        result.addProperty("key", java.util.Base64.getEncoder().encodeToString(session.key));
        result.addProperty("host", settings.advertisedHost());
        result.addProperty("port", settings.advertisedPort());
        result.addProperty("lastClientSequence", session.clientSequence);
        return result;
    }

    public void unsubscribeExternal(String wsSessionId) {
        if (wsSessionId == null || wsSessionId.isBlank()) return;
        ExternalViewer removed = externalViewers.remove(wsSessionId);
        if (removed != null && udp != null) {
            udp.removeSession(removed.session.id);
        }
    }

    private void pruneExpiredExternal(long now) {
        for (var entry : externalViewers.entrySet()) {
            ExternalViewer v = entry.getValue();
            long activeAt = Math.max(v.createdAt, v.session.lastSeen);
            if (now - activeAt > EXTERNAL_IDLE_TIMEOUT_MS) {
                if (externalViewers.remove(entry.getKey(), v) && udp != null) {
                    udp.removeSession(v.session.id);
                }
            }
        }
    }

    private RenderUpdate render(FixtureRecord fixture) {
        return new RenderUpdate(fixture.id, fixtures.renderState(fixture));
    }

    private List<RenderUpdate> computeExternalUpdates(ExternalViewer viewer, Function<FixtureRecord, RenderUpdate> render) {
        return fixtures.all().stream()
                .filter(f -> (viewer.stageId.isEmpty() || viewer.stageId.equals(f.stageId))
                        && (viewer.dimension.isEmpty() || viewer.dimension.equals(f.dimension)))
                .map(render)
                .toList();
    }

    public void update(int range){
        long now = System.currentTimeMillis();
        boolean udpUp = udpAvailable();
        var rendered = new HashMap<UUID, RenderUpdate>();
        Function<FixtureRecord, RenderUpdate> renderOnce = f -> rendered.computeIfAbsent(f.id, id -> render(f));
        List<MicrophoneManager.MicView> allMics = null;
        List<UUID> micIds = null;
        for(var player:Bukkit.getOnlinePlayers()){
            var viewer=viewers.get(player.getUniqueId());if(viewer==null)continue;
            String dimension=player.getWorld().getKey().toString();var position=player.getLocation();
            var visible=fixtures.all().stream().filter(f -> f.loaded&&f.dimension.equals(dimension)&&
                    square(f.x+.5-position.getX())+square(f.y+.5-position.getY())+square(f.z+.5-position.getZ())<=(double)range*range).toList();
            var ids=visible.stream().map(f -> f.id).toList();
            boolean directoryResent=false;
            if(!ids.equals(viewer.directory)){
                directoryResent=true;
                viewer.sentFollow.clear();
                long batch=++generation;
                for(int offset=0;offset<Math.max(1,visible.size());offset+=32){
                    var message=new JsonObject();message.addProperty("type","fixtures");message.addProperty("generation",batch);
                    message.addProperty("reset",offset==0);message.addProperty("last",offset+32>=visible.size());
                    var entries=new JsonArray();
                    for(int i=offset;i<Math.min(offset+32,visible.size());i++){
                        var f=visible.get(i);var value=new JsonObject();
                        String follow=f.currentState().followTarget();
                        value.addProperty("id",f.id.toString());
                        value.addProperty("kind",f.kind);value.addProperty("facing",f.facing);
                        value.addProperty("x",f.x);value.addProperty("y",f.y);value.addProperty("z",f.z);
                        value.addProperty("follow",follow);
                        entries.add(value);
                        if(f.type()==FixtureKind.FOLLOW)viewer.sentFollow.put(f.id,follow);
                    }
                    message.add("entries",entries);send(player,message);
                }
                viewer.directory=ids;
            }
            if(!directoryResent){
                for(var f:visible){
                    if(f.type()==FixtureKind.FOLLOW){
                        String target=f.currentState().followTarget();
                        if(!target.equals(viewer.sentFollow.get(f.id))){
                            var message=new JsonObject();
                            message.addProperty("type","follow");
                            message.addProperty("id",f.id.toString());
                            message.addProperty("target",target);
                            send(player,message);
                            viewer.sentFollow.put(f.id,target);
                        }
                    }
                }
            }
            var updates = visible.stream().map(renderOnce).toList();
            viewer.session.updates = updates;
            boolean udpConnected = udpUp && viewer.session.connected(now);
            if (udpConnected) {
                if (viewer.bridgeActive || viewer.bridgeFallbackRequested) {
                    viewer.bridgeActive = false;
                    viewer.bridgeFallbackRequested = false;
                    viewer.sentBridgeRevision.clear();
                }
            } else if (!udpUp || viewer.bridgeFallbackRequested || now - viewer.createdAt >= SERVER_UDP_FALLBACK_GRACE_MS) {
                boolean justActivated = !viewer.bridgeActive;
                viewer.bridgeActive = true;
                syncBridgeStates(player, viewer, updates, ids, now, justActivated);
            }
            syncSpeakers(player, viewer, dimension, position, Math.max(range, 192));
            if (microphones != null) {
                if (allMics == null) {
                    allMics = microphones.views();
                    micIds = allMics.stream().map(MicrophoneManager.MicView::id).toList();
                }
                syncMics(player, viewer, allMics, micIds);
            }
        }
        if (!externalViewers.isEmpty()) {
            pruneExpiredExternal(now);
            for (ExternalViewer ext : externalViewers.values()) {
                ext.session.updates = computeExternalUpdates(ext, renderOnce);
            }
        }
    }

    private void syncBridgeStates(Player player, Viewer viewer, List<RenderUpdate> updates, List<UUID> currentIds,
                                  long now, boolean forceAckIfEmpty) {
        var currentSet = new HashSet<UUID>(Math.max(4, currentIds.size() * 2));
        currentSet.addAll(currentIds);
        viewer.sentBridgeRevision.keySet().retainAll(currentSet);
        var changed = new ArrayList<RenderUpdate>();
        for (RenderUpdate update : updates) {
            if (update.state().revision() > viewer.sentBridgeRevision.getOrDefault(update.id(), -1L)) {
                changed.add(update);
            }
        }
        if (!changed.isEmpty()) {
            int step = UdpCodec.BRIDGE_RECORDS_PER_PACKET;
            for (int offset = 0; offset < changed.size(); offset += step) {
                int end = Math.min(offset + step, changed.size());
                var batch = changed.subList(offset, end);
                send(player, BridgeStateEncoder.encodeStates(batch, now));
                for (RenderUpdate sent : batch) {
                    viewer.sentBridgeRevision.put(sent.id(), sent.state().revision());
                }
            }
        } else if (forceAckIfEmpty) {
            send(player, BridgeStateEncoder.encodeClock(now, 0L));
        }
    }

    public List<ViewerStatus> viewerStatuses() {
        long now = System.currentTimeMillis();
        boolean udpUp = udpAvailable();
        var list = new ArrayList<ViewerStatus>(viewers.size() + externalViewers.size());
        for (Viewer viewer : viewers.values()) {
            boolean udpConnected = udpUp && viewer.session.connected(now);
            String transport = udpConnected ? "udp" : (viewer.bridgeActive ? "bridge" : "connecting");
            boolean connected = udpConnected || viewer.bridgeActive;
            list.add(new ViewerStatus(viewer.session.playerId, viewer.session.playerName, connected, transport, viewer.session.updates.size()));
        }
        for (ExternalViewer ext : externalViewers.values()) {
            boolean udpConnected = udpUp && ext.session.connected(now);
            list.add(new ViewerStatus(ext.session.playerId, ext.session.playerName, udpConnected, udpConnected ? "udp" : "connecting", ext.session.updates.size()));
        }
        return List.copyOf(list);
    }
    private void syncSpeakers(Player player, Viewer viewer, String dimension, org.bukkit.Location position, int speakerRange) {
        double maxDistSq = (double) speakerRange * speakerRange;
        var visible = fixtures.allSpeakers().stream().filter(f -> f.loaded && f.dimension.equals(dimension)
                && square(f.x + .5 - position.getX()) + square(f.y + .5 - position.getY()) + square(f.z + .5 - position.getZ()) <= maxDistSq).toList();
        var ids = visible.stream().map(f -> f.id).toList();
        if (ids.equals(viewer.speakerDirectory)) {
            var changed = new ArrayList<FixtureRecord>();
            int stageSpeakers = 0;
            for (var f : visible) {
                if (f.speakerState().revision() != viewer.sentSpeakerRevision.getOrDefault(f.id, -1L)) {
                    changed.add(f);
                    if (!f.type().isRoomSpeaker()) stageSpeakers++;
                }
            }
            boolean resend = preferDirectory(visible.size(), stageSpeakers);
            for (var f : changed) {
                if (resend && !f.type().isRoomSpeaker()) continue;
                var message = encodeSpeakerEntry(f);
                message.addProperty("type", "speaker");
                send(player, message);
                viewer.sentSpeakerRevision.put(f.id, f.speakerState().revision());
            }
            if (!resend) return;
        }
        viewer.sentSpeakerRevision.clear();
        sendAudioDirectory(player, "speakers", visible, f -> {
            viewer.sentSpeakerRevision.put(f.id, f.speakerState().revision());
            return encodeSpeakerEntry(f);
        });
        viewer.speakerDirectory = ids;
    }

    private static boolean preferDirectory(int total, int changed) {
        return total <= CLIENT_DIRECTORY_LIMIT && changed >= AUDIO_PAGE_SIZE && changed * 4 >= total;
    }

    private <T> void sendAudioDirectory(Player player, String type, List<T> devices, Function<T, JsonObject> encode) {
        long batch = ++generation;
        for (int offset = 0; offset < Math.max(1, devices.size()); offset += AUDIO_PAGE_SIZE) {
            var message = new JsonObject();
            message.addProperty("type", type);
            message.addProperty("generation", batch);
            message.addProperty("reset", offset == 0);
            message.addProperty("last", offset + AUDIO_PAGE_SIZE >= devices.size());
            var entries = new JsonArray();
            for (int i = offset; i < Math.min(offset + AUDIO_PAGE_SIZE, devices.size()); i++) {
                entries.add(encode.apply(devices.get(i)));
            }
            message.add("entries", entries);
            send(player, message);
        }
    }

    private static JsonObject encodeSpeakerEntry(FixtureRecord f) {
        SpeakerState sp = f.speakerState();
        var value = new JsonObject();
        value.addProperty("id", f.id.toString());
        value.addProperty("name", f.name == null ? "" : f.name);
        value.addProperty("kind", f.kind);
        value.addProperty("facing", f.facing);
        value.addProperty("mount", f.mount == null ? "floor" : f.mount);
        value.addProperty("stageId", f.stageId == null ? "" : f.stageId);
        value.addProperty("x", f.x);
        value.addProperty("y", f.y);
        value.addProperty("z", f.z);
        value.addProperty("enabled", sp.enabled());
        value.addProperty("channel", sp.channel().serialized());
        value.addProperty("gain", sp.gain());
        value.addProperty("maxDistance", sp.maxDistance());
        value.addProperty("videoTarget", sp.videoTarget());
        value.addProperty("revision", sp.revision());
        return value;
    }

    private void syncMics(Player player, Viewer viewer, List<MicrophoneManager.MicView> allMics, List<UUID> ids) {
        if (ids.equals(viewer.micDirectory)) {
            var changed = new ArrayList<MicrophoneManager.MicView>();
            for (var m : allMics) {
                if (m.revision() != viewer.sentMicRevision.getOrDefault(m.id(), -1L)) changed.add(m);
            }
            if (!preferDirectory(allMics.size(), changed.size())) {
                for (var m : changed) {
                    var message = encodeMicEntry(m);
                    message.addProperty("type", "mic");
                    send(player, message);
                    viewer.sentMicRevision.put(m.id(), m.revision());
                }
                return;
            }
        }
        viewer.sentMicRevision.clear();
        sendAudioDirectory(player, "mics", allMics, m -> {
            viewer.sentMicRevision.put(m.id(), m.revision());
            return encodeMicEntry(m);
        });
        viewer.micDirectory = ids;
    }

    private static JsonObject encodeMicEntry(MicrophoneManager.MicView m) {
        var value = new JsonObject();
        value.addProperty("id", m.id().toString());
        value.addProperty("name", m.name());
        value.addProperty("stand", m.stand());
        value.addProperty("x", m.x());
        value.addProperty("y", m.y());
        value.addProperty("z", m.z());
        value.addProperty("stageId", m.stageId());
        value.addProperty("enabled", m.enabled());
        value.addProperty("locked", m.locked());
        value.addProperty("earMonitor", m.earMonitor());
        value.addProperty("gain", m.gain());
        value.addProperty("activeUserId", m.activeUserId() == null ? "" : m.activeUserId().toString());
        value.addProperty("activeUserName", m.activeUserName());
        value.addProperty("revision", m.revision());
        return value;
    }

    private static double square(double value){return value*value;}
    private void send(Player player,JsonObject value){player.sendPluginMessage(plugin,PluginWire.CHANNEL,PluginWire.encode(value.toString()));}
    public void clear(){
        viewers.clear();
        if (udp != null) {
            for (ExternalViewer ext : externalViewers.values()) {
                udp.removeSession(ext.session.id);
            }
        }
        externalViewers.clear();
    }

    public record ViewerStatus(UUID playerId, String playerName, boolean connected, String transport, int fixtures) {}

    private static final class Viewer {
        final UdpSession session;
        final long createdAt = System.currentTimeMillis();
        List<UUID> directory;
        final HashMap<UUID, String> sentFollow = new HashMap<>();
        final HashMap<UUID, Long> sentBridgeRevision = new HashMap<>();
        List<UUID> speakerDirectory;
        final HashMap<UUID, Long> sentSpeakerRevision = new HashMap<>();
        List<UUID> micDirectory;
        final HashMap<UUID, Long> sentMicRevision = new HashMap<>();
        long lastSync;
        long lastBridgeSync;
        boolean bridgeFallbackRequested;
        volatile boolean bridgeActive;

        Viewer(UdpSession session) { this.session = session; }
    }

    private static final class ExternalViewer {
        final String wsSessionId;
        final UdpSession session;
        final String stageId;
        final String dimension;
        final long createdAt;

        ExternalViewer(String wsSessionId, UdpSession session, String stageId, String dimension, long createdAt) {
            this.wsSessionId = wsSessionId;
            this.session = session;
            this.stageId = stageId;
            this.dimension = dimension;
            this.createdAt = createdAt;
        }
    }
}

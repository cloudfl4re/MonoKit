package dev.cloudfl4re.monokit.server;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.cloudfl4re.monokit.persistence.ShowDocument;
import dev.cloudfl4re.monokit.service.FixtureManager;
import dev.cloudfl4re.monokit.service.MicrophoneManager;
import dev.cloudfl4re.monokit.service.PyroBridgeClient;
import dev.cloudfl4re.monokit.service.SharedConsoleRegistry;
import dev.cloudfl4re.monokit.service.StageManager;
import dev.cloudfl4re.monokit.show.ShowManager;
import java.util.Comparator;
import java.util.HashMap;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

public final class ConsoleSnapshot {
    private final Gson gson = new Gson();
    private final ShowManager shows;
    private final PyroBridgeClient pyroBridge;

    public ConsoleSnapshot() { this(null); }
    public ConsoleSnapshot(ShowManager shows) { this(shows, null); }
    public ConsoleSnapshot(ShowManager shows, PyroBridgeClient pyroBridge) {
        this.shows = shows;
        this.pyroBridge = pyroBridge;
    }

    public String encode(ShowDocument document, FixtureManager fixtures, StageManager stages,
                         MicrophoneManager microphones, SharedConsoleRegistry sharedConsoles,
                         SubscriptionManager subscriptions, String webStatus, int udpPort) {
        var result = new JsonObject();
        result.addProperty("type", "state");
        result.addProperty("version", 3);
        result.addProperty("revision", fixtures.revision());
        result.addProperty("webStatus", webStatus);
        result.addProperty("udpPort", udpPort);
        var values = new JsonArray();
        var counts = new HashMap<String, Integer>();
        fixtures.controllable().forEach(fixture -> {
            if (fixture.stageId != null && !fixture.stageId.isEmpty()) counts.merge(fixture.stageId, 1, Integer::sum);
            var value = gson.toJsonTree(fixture).getAsJsonObject();
            if (fixture.showOutput != null) value.add("state", gson.toJsonTree(fixture.showOutput));
            value.addProperty("stageId", fixture.stageId == null ? "" : fixture.stageId);
            value.addProperty("loaded", fixture.loaded);
            value.addProperty("seq", fixture.seq);
            value.addProperty("holdStrobe", fixture.holdStrobe);
            value.addProperty("followActive", fixture.followActive);
            value.addProperty("followSuppressed", fixture.followSuppressed);
            if (fixture.type().isSpeaker()) {
                var sp = fixture.speakerState();
                var spJson = new JsonObject();
                spJson.addProperty("enabled", sp.enabled());
                spJson.addProperty("channel", sp.channel().serialized());
                spJson.addProperty("gain", sp.gain());
                spJson.addProperty("maxDistance", sp.maxDistance());
                spJson.addProperty("videoTarget", sp.videoTarget());
                spJson.addProperty("revision", sp.revision());
                value.add("speaker", spJson);
            }
            if (fixture.type().isMicStand()) {
                var mic = fixture.micState();
                var micJson = new JsonObject();
                micJson.addProperty("enabled", mic.enabled());
                micJson.addProperty("locked", mic.locked());
                micJson.addProperty("earMonitor", mic.earMonitor());
                micJson.addProperty("gain", mic.gain());
                micJson.addProperty("activeUserId", fixture.activeUserId == null ? "" : fixture.activeUserId.toString());
                micJson.addProperty("activeUserName", fixture.activeUserName == null ? "" : fixture.activeUserName);
                micJson.addProperty("revision", mic.revision());
                value.add("microphone", micJson);
            }
            values.add(value);
        });
        if (microphones != null) {
            for (var hh : microphones.allHandheld()) {
                var mic = hh.micState();
                var value = new JsonObject();
                value.addProperty("id", hh.id.toString());
                value.addProperty("name", hh.name);
                value.addProperty("kind", "handheld_mic");
                value.addProperty("stageId", hh.stageId == null ? "" : hh.stageId);
                value.addProperty("group", "");
                value.addProperty("loaded", hh.holderId != null);
                var micJson = new JsonObject();
                micJson.addProperty("enabled", mic.enabled());
                micJson.addProperty("locked", mic.locked());
                micJson.addProperty("earMonitor", mic.earMonitor());
                micJson.addProperty("gain", mic.gain());
                micJson.addProperty("activeUserId", hh.holderId == null ? "" : hh.holderId.toString());
                micJson.addProperty("activeUserName", hh.holderName == null ? "" : hh.holderName);
                micJson.addProperty("revision", mic.revision());
                value.add("microphone", micJson);
                values.add(value);
            }
        }
        result.add("fixtures", values);
        boolean pyroAvailable = pyroBridge != null && pyroBridge.available();
        result.addProperty("pyroAvailable", pyroAvailable);
        result.add("pyroDevices", pyroAvailable ? gson.toJsonTree(pyroBridge.snapshotDevices()) : new JsonArray());
        result.add("pyroChannels", pyroAvailable ? gson.toJsonTree(pyroBridge.snapshotChannels()) : new JsonObject());
        var stageArray = new JsonArray();
        stages.all().forEach(stage -> {
            var value = new JsonObject();
            String sid = stage.id().toString();
            value.addProperty("id", sid);
            value.addProperty("name", stage.name());
            value.addProperty("createdAt", stage.createdAt());
            value.addProperty("fixtures", counts.getOrDefault(sid, 0));
            value.addProperty("pyroDevices", pyroAvailable ? pyroBridge.countDevicesInStage(sid) : 0);
            stageArray.add(value);
        });
        result.add("stages", stageArray);
        result.add("controllers", gson.toJsonTree(fixtures.controllers()));
        result.add("stageControllers", gson.toJsonTree(fixtures.stageControllers()));
        result.add("groups", gson.toJsonTree(document.groups));
        var scenes = new JsonArray();
        document.scenes.forEach(scene -> {
            var value = new JsonObject();
            value.addProperty("id", scene.id().toString());
            value.addProperty("name", scene.name());
            value.addProperty("stageId", scene.stageId());
            value.addProperty("savedAt", scene.savedAt());
            value.addProperty("fixtures", scene.states().size());
            scenes.add(value);
        });
        result.add("scenes", scenes);
        if (shows != null) result.add("shows", shows.snapshot());
        var clients = new JsonArray();
        subscriptions.viewerStatuses().forEach(status -> {
            var value = new JsonObject();
            value.addProperty("id", status.playerId().toString());
            value.addProperty("name", status.playerName());
            value.addProperty("connected", status.connected());
            value.addProperty("transport", status.transport());
            value.addProperty("fixtures", status.fixtures());
            clients.add(value);
        });
        result.add("clients", clients);
        var players = new JsonArray();
        if (Bukkit.getServer() != null) {
            var online = Bukkit.getOnlinePlayers().stream()
                    .sorted(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER)
                            .thenComparing(Player::getName))
                    .toList();
            for (var player : online) {
                var world = player.getWorld();
                if (world == null) continue;
                var value = new JsonObject();
                value.addProperty("id", player.getName());
                value.addProperty("dimension", world.getKey().toString());
                players.add(value);
            }
        }
        result.add("players", players);
        result.addProperty("sharedVersion", sharedConsoles.version());
        result.addProperty("sharedSavedAt", sharedConsoles.layoutSavedAt());
        result.addProperty("sharedSavedBy", sharedConsoles.layoutSavedBy());
        result.addProperty("sharedLeaderSession", sharedConsoles.leaderSession());
        result.addProperty("sharedSessionCount", sharedConsoles.activeSessionCount());
        result.add("sharedConsoles", sharedConsoles.toJsonArray());
        return result.toString();
    }
}

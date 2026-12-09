package dev.cloudfl4re.monokit.server;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.cloudfl4re.monokit.network.UdpServer;
import dev.cloudfl4re.monokit.persistence.ShowDocument;
import dev.cloudfl4re.monokit.service.FixtureManager;
import dev.cloudfl4re.monokit.service.SharedConsoleRegistry;
import dev.cloudfl4re.monokit.service.StageManager;
import org.bukkit.Bukkit;

public final class ConsoleSnapshot {
    private final Gson gson = new Gson();

    public String encode(ShowDocument document, FixtureManager fixtures, StageManager stages,
                         SharedConsoleRegistry sharedConsoles, UdpServer udp, String webStatus, int udpPort) {
        var result = new JsonObject();
        result.addProperty("type", "state");
        result.addProperty("version", 3);
        result.addProperty("revision", fixtures.revision());
        result.addProperty("webStatus", webStatus);
        result.addProperty("udpPort", udpPort);
        var values = new JsonArray();
        fixtures.controllable().forEach(fixture -> {
            var value = gson.toJsonTree(fixture).getAsJsonObject();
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
            values.add(value);
        });
        result.add("fixtures", values);
        var stageArray = new JsonArray();
        stages.all().forEach(stage -> {
            var value = new JsonObject();
            String sid = stage.id().toString();
            value.addProperty("id", sid);
            value.addProperty("name", stage.name());
            value.addProperty("createdAt", stage.createdAt());
            value.addProperty("fixtures", fixtures.countInStage(sid));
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
        var clients = new JsonArray();
        long now = System.currentTimeMillis();
        udp.sessions().forEach(session -> {
            var value = new JsonObject();
            value.addProperty("id", session.playerId.toString());
            value.addProperty("name", session.playerName);
            value.addProperty("connected", session.connected(now));
            value.addProperty("fixtures", session.updates.size());
            clients.add(value);
        });
        result.add("clients", clients);
        var players = new JsonArray();
        if (Bukkit.getServer() != null) {
            for (var player : Bukkit.getOnlinePlayers()) {
                var loc = player.getLocation();
                var world = player.getWorld();
                if (world == null) continue;
                var value = new JsonObject();
                value.addProperty("id", player.getName());
                value.addProperty("dimension", world.getKey().toString());
                value.addProperty("x", round3(loc.getX()));
                value.addProperty("y", round3(loc.getY()));
                value.addProperty("z", round3(loc.getZ()));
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

    private static double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}

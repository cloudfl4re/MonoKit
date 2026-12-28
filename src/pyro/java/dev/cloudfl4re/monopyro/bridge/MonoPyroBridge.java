package dev.cloudfl4re.monopyro.bridge;

import dev.cloudfl4re.monopyro.api.StageAccess;
import dev.cloudfl4re.monopyro.item.PyroBinderItem;
import dev.cloudfl4re.monopyro.server.StageRegistry;
import dev.cloudfl4re.monopyro.server.Stages;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

public final class MonoPyroBridge {
    private MonoPyroBridge() {}

    public static void syncStages(List<Object[]> stages) {
        StageRegistry.of(Stages.server()).syncStages(stages);
    }

    public static void onStageDeleted(String stageId) {
        StageRegistry.onStageDeleted(Stages.server(), stageId);
    }

    public static void registerStageMutator(Function<Object[], Object[]> mutator) {
        StageRegistry.of(Stages.server()).registerStageMutator(mutator);
    }

    public static List<Map<String, Object>> snapshotDevices() {
        return BridgeDevices.snapshot();
    }

    public static Map<String, Map<String, Map<String, Object>>> snapshotChannels() {
        return BridgeChannels.snapshot();
    }

    public static Set<String> deviceIdsInStage(String stageId) {
        return BridgeDevices.ids(stageId);
    }

    public static int countDevicesInStage(String stageId) {
        return deviceIdsInStage(stageId).size();
    }

    public static String patchDevices(String stageId, List<String> ids, Map<String, String> patch) {
        if (patch == null || patch.isEmpty()) return "invalid";
        return BridgeDevices.apply(stageId, ids, patch, (stage, device, settings) -> {
            if (!settings.equals(device.settings())) device.configure(device.name(), settings);
        });
    }

    public static String fireDevices(String stageId, List<String> ids, Map<String, String> tempPatch) {
        return BridgeDevices.apply(stageId, ids, tempPatch, (stage, device, settings) -> stage.cues().queue(device, settings));
    }

    public static String setLiveHold(String sessionId, String stageId, List<String> ids, boolean active, Map<String, String> tempPatch) {
        if (sessionId == null || sessionId.isBlank()) {
            return BridgeDevices.directionLocked(tempPatch) ? "direction_locked" : "invalid";
        }
        return BridgeDevices.apply(stageId, ids, tempPatch,
                (stage, device, settings) -> stage.channels().live(sessionId, device, active, settings));
    }

    public static void clearLiveSession(String sessionId) {
        for (var stage : Stages.allActive()) stage.channels().clearLive(sessionId);
    }

    public static String performChannel(String stageId, String kind, String op, String mode, boolean enabled) {
        return BridgeChannels.perform(stageId, kind, op, mode, enabled);
    }

    public static String setTiming(String stageId, String kind, String op, int value) {
        return BridgeChannels.setTiming(stageId, kind, op, value);
    }

    public static String renameDevice(String stageId, String id, String name) {
        return BridgeDevices.rename(stageId, id, name);
    }

    public static String setGroup(String stageId, List<String> ids, String group) {
        return BridgeDevices.setGroup(stageId, ids, group);
    }

    public static String giveBinder(String stageId, String stageName, String playerName) {
        var server = Stages.server();
        if (server == null || playerName == null || playerName.isBlank()) return "player_required";
        var player = server.getPlayerList().getPlayerByName(playerName.strip());
        if (player == null) return "player_required";
        if (!StageAccess.manage(player)) return "denied";
        var stage = StageRegistry.of(server).byId(stageId);
        if (stage == null) return "stage_not_found";
        PyroBinderItem.giveOrUpdate(player, stage);
        return null;
    }

    public static void showFire(String stageId, List<String> ids, Map<String, String> patch) {
        BridgeDevices.showFire(stageId, ids, patch);
    }

    public static void showHolds(String stageId, Map<String, Map<String, String>> activeHolds) {
        BridgeDevices.showHolds(stageId, activeHolds);
    }

    public static void showClear(String stageId) {
        for (var stage : Stages.allActive()) stage.channels().show(stageId, Map.of());
    }
}

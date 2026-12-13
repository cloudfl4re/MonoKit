package dev.cloudfl4re.monokit.service;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.cloudfl4re.monokit.config.MessageCatalog;
import dev.cloudfl4re.monokit.config.ServerSettings;
import dev.cloudfl4re.monokit.model.FixtureRecord;
import dev.cloudfl4re.monokit.server.SubscriptionManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.bukkit.Bukkit;

public final class ConsoleDispatcher {
    private static final Set<String> KNOWN_ERRORS = Set.of(
            "not_found", "invalid", "scene_limit",
            "stage_limit", "stage_duplicate", "stage_not_found",
            "fixture_unbound", "stage_mismatch", "player_required", "denied", "udp_unavailable");

    private final FixtureManager fixtures;
    private final FixtureWorld world;
    private final GroupManager groups;
    private final SceneManager scenes;
    private final StageManager stages;
    private final MicrophoneManager microphones;
    private final SharedConsoleRegistry sharedConsoles;
    private final FixtureItems items;
    private final StateEditor editor = new StateEditor();
    private final SpeakerStateEditor speakerEditor = new SpeakerStateEditor();
    private final MessageCatalog messages;
    private final SubscriptionManager subscriptions;
    private final Supplier<ServerSettings.Snapshot> settingsSupplier;
    private final Runnable changed;

    public ConsoleDispatcher(FixtureManager fixtures, FixtureWorld world, GroupManager groups, SceneManager scenes,
                             StageManager stages, MicrophoneManager microphones, SharedConsoleRegistry sharedConsoles,
                             FixtureItems items, MessageCatalog messages, SubscriptionManager subscriptions,
                             Supplier<ServerSettings.Snapshot> settingsSupplier, Runnable changed) {
        this.fixtures = fixtures;
        this.world = world;
        this.groups = groups;
        this.scenes = scenes;
        this.stages = stages;
        this.microphones = microphones;
        this.sharedConsoles = sharedConsoles;
        this.items = items;
        this.messages = messages;
        this.subscriptions = subscriptions;
        this.settingsSupplier = settingsSupplier;
        this.changed = changed;
    }

    public String execute(String json) {
        var reply = new JsonObject();
        reply.addProperty("type", "result");
        try {
            JsonObject request = JsonParser.parseString(json).getAsJsonObject();
            String requestId = request.get("requestId").getAsString();
            if (requestId.length() > 64 || request.get("version").getAsInt() != 1) throw new IllegalArgumentException("invalid");
            reply.addProperty("requestId", requestId);
            String op = request.get("op").getAsString();
            String callerSession = request.has("_session") && request.get("_session").isJsonPrimitive()
                    ? request.get("_session").getAsString() : "";
            JsonObject data = request.getAsJsonObject("data");
            boolean persist = true;
            switch (op) {
                case "stage.create" -> {
                    var created = stages.create(data.get("name").getAsString());
                    reply.addProperty("stageId", created.id().toString());
                    reply.addProperty("message", messages.text("stage_created", created.name()));
                }
                case "stage.rename" -> {
                    var renamed = stages.rename(uuid(data, "id"), data.get("name").getAsString());
                    reply.addProperty("stageId", renamed.id().toString());
                    reply.addProperty("message", messages.text("stage_renamed", renamed.name()));
                }
                case "stage.delete" -> {
                    var outcome = stages.delete(uuid(data, "id"));
                    reply.addProperty("unbound", outcome.unboundFixtures());
                    reply.addProperty("message", messages.text("stage_deleted", outcome.stage().name(), outcome.unboundFixtures()));
                }
                case "stage.giveBinder" -> {
                    reply.addProperty("message", giveBinder(data));
                    persist = false;
                }
                case "fixture.patch" -> patch(data);
                case "speaker.patch" -> patchSpeaker(data);
                case "mic.patch" -> patchMic(data);
                case "mic.kick" -> {
                    String stageId = optStageId(data);
                    microphones.kick(uuid(data, "id"), stageId);
                    reply.addProperty("message", messages.text("mic_kicked_console"));
                }
                case "mic.giveHandheld" -> {
                    reply.addProperty("message", giveHandheldMic(data));
                }
                case "mic.rename" -> {
                    String stageId = optStageId(data);
                    microphones.rename(uuid(data, "id"), stageId, data.get("name").getAsString());
                }
                case "mic.deleteHandheld" -> {
                    if (data.has("ids")) {
                        var targetIds = ids(data);
                        microphones.deleteHandhelds(targetIds, requireStageId(data));
                        reply.addProperty("message", messages.text("mic_handheld_batch_deleted", targetIds.size()));
                    } else {
                        microphones.deleteHandheld(uuid(data, "id"), optStageId(data));
                        reply.addProperty("message", messages.text("mic_handheld_deleted"));
                    }
                }
                case "fixture.holdStrobe" -> {
                    String stageId = optStageId(data);
                    var targetIds = stageFixtureIds(data, stageId);
                    fixtures.setHoldStrobe(callerSession, targetIds, data.get("on").getAsBoolean());
                    persist = false;
                }
                case "fixture.holdStrobeClear" -> {
                    fixtures.clearHoldStrobes(callerSession);
                    persist = false;
                }
                case "session.connect" -> {
                    if (!request.has("_internal") || !request.get("_internal").isJsonPrimitive()
                            || !request.get("_internal").getAsBoolean()) {
                        throw new IllegalArgumentException("invalid");
                    }
                    sharedConsoles.registerSession(callerSession);
                    persist = false;
                }
                case "session.disconnect" -> {
                    if (!request.has("_internal") || !request.get("_internal").isJsonPrimitive()
                            || !request.get("_internal").getAsBoolean()) {
                        throw new IllegalArgumentException("invalid");
                    }
                    fixtures.clearHoldStrobes(callerSession);
                    sharedConsoles.unregisterSession(callerSession);
                    sharedConsoles.removeBySession(callerSession);
                    if (subscriptions != null) subscriptions.unsubscribeExternal(callerSession);
                    persist = false;
                }
                case "udp.subscribe" -> {
                    if (subscriptions == null || settingsSupplier == null) throw new IllegalArgumentException("invalid");
                    String label = optStr(data, "label", "Desktop");
                    String stageId = optStageId(data);
                    String dimension = optStr(data, "dimension", "");
                    reply.add("udp", subscriptions.subscribeExternal(callerSession, label, stageId, dimension, settingsSupplier.get()));
                    persist = false;
                }
                case "udp.unsubscribe" -> {
                    if (subscriptions != null) subscriptions.unsubscribeExternal(callerSession);
                    persist = false;
                }
                case "console.upsert" -> {
                    sharedConsoles.upsert(callerSession, data);
                    persist = false;
                }
                case "console.view" -> {
                    sharedConsoles.updateView(callerSession, data);
                    persist = false;
                }
                case "console.remove" -> {
                    String id = data.has("id") && data.get("id").isJsonPrimitive() ? data.get("id").getAsString() : "";
                    long savedAt = data.has("savedAt") && data.get("savedAt").isJsonPrimitive() ? data.get("savedAt").getAsLong() : 0L;
                    String byName = data.has("byName") && data.get("byName").isJsonPrimitive() ? data.get("byName").getAsString() : "";
                    sharedConsoles.remove(callerSession, id, savedAt, byName);
                    persist = false;
                }
                case "console.syncLayout" -> {
                    sharedConsoles.syncLayout(callerSession, data);
                    persist = false;
                }
                case "console.join" -> {
                    sharedConsoles.registerSession(callerSession);
                    persist = false;
                }
                case "console.clear" -> {
                    sharedConsoles.clearTemporaryForSession(callerSession);
                    persist = false;
                }
                case "fixture.rename" -> {
                    String stageId = optStageId(data);
                    var record = requireBoundFixture(uuid(data, "id"), stageId);
                    record.name = Names.validate(data.get("name").getAsString());
                    if (record.type().isSpeaker()) fixtures.touchSpeaker(record.id);
                    else if (record.type().isMicStand()) fixtures.touchMicStand(record.id);
                }
                case "fixture.setGroup" -> {
                    String stageId = optStageId(data);
                    String group = data.has("group") ? data.get("group").getAsString() : "";
                    fixtures.setGroupBatch(stageFixtureIds(data, stageId), group);
                }
                case "fixture.setVertical" -> {
                    boolean vertical = data.get("vertical").getAsBoolean();
                    String stageId = optStageId(data);
                    for (var id : stageFixtureIds(data, stageId)) world.setVertical(fixtures.require(id), vertical);
                }
                case "fixture.setPlacement" -> {
                    String mount = data.has("mount") && !data.get("mount").isJsonNull() ? data.get("mount").getAsString() : null;
                    String slot = data.has("slot") && !data.get("slot").isJsonNull() ? data.get("slot").getAsString() : null;
                    String stageId = optStageId(data);
                    for (var id : stageFixtureIds(data, stageId)) world.setPlacement(fixtures.require(id), mount, slot);
                }
                case "controller.groupDelay" -> {
                    String stageId = requireStageId(data);
                    String kind = data.get("kind").getAsString();
                    int ticks = data.get("ticks").getAsInt();
                    fixtures.updateController(stageId, kind, current -> current.withDelay(ticks));
                }
                case "controller.carousel" -> {
                    String stageId = requireStageId(data);
                    String kind = data.get("kind").getAsString();
                    fixtures.updateController(stageId, kind, current -> {
                        boolean enabled = data.has("enabled") ? data.get("enabled").getAsBoolean() : current.carouselEnabled();
                        int ticks = data.has("ticks") ? data.get("ticks").getAsInt() : current.carouselTicks();
                        var members = data.has("ids") ? stageFixtureIds(data, stageId) : current.carouselMembers();
                        return current.withCarousel(enabled, ticks, members);
                    });
                }
                case "controller.resetType" -> resetType(requireStageId(data), data.get("kind").getAsString());
                case "group.save" -> groups.save(data.has("id") ? uuid(data, "id") : null, data.get("name").getAsString(), ids(data));
                case "group.delete" -> groups.delete(uuid(data, "id"));
                case "scene.save" -> {
                    String stageId = requireStageId(data);
                    scenes.save(stageId, data.get("name").getAsString());
                }
                case "scene.rename" -> scenes.rename(uuid(data, "id"), data.get("name").getAsString(), optStageId(data));
                case "scene.delete" -> scenes.delete(uuid(data, "id"), optStageId(data));
                case "scene.apply" -> reply.addProperty("message", messages.text("scene_missing", scenes.apply(uuid(data, "id"), optStageId(data))));
                default -> throw new IllegalArgumentException("invalid");
            }
            if (persist) changed.run();
            reply.addProperty("ok", true);
            reply.addProperty("revision", fixtures.revision());
        } catch (RuntimeException exception) {
            String code = exception.getMessage();
            if (code == null || !KNOWN_ERRORS.contains(code)) code = "invalid";
            reply.addProperty("ok", false);
            reply.addProperty("message", messages.text(code));
        }
        return reply.toString();
    }

    private String giveBinder(JsonObject data) {
        if (items == null) throw new IllegalArgumentException("invalid");
        var stage = stages.require(uuid(data, "id").toString());
        String playerName = data.has("player") && data.get("player").isJsonPrimitive()
                ? data.get("player").getAsString().trim() : "";
        if (playerName.isEmpty() || Bukkit.getServer() == null) throw new IllegalArgumentException("player_required");
        var player = Bukkit.getPlayerExact(playerName);
        if (player == null || !player.isOnline()) throw new IllegalArgumentException("player_required");
        if (!player.hasPermission("monokit.build")) throw new IllegalArgumentException("denied");
        String sid = stage.id().toString();
        var inv = player.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            var existing = inv.getItem(i);
            if (items.isStageBinder(existing) && sid.equals(items.stageBinderTargetId(existing))) {
                items.refreshStageBinderMeta(existing, stage);
                inv.setItem(i, existing);
                return messages.text("stage_binder_exists", stage.name());
            }
        }
        var binder = items.createStageBinder(stage);
        var leftover = inv.addItem(binder);
        if (!leftover.isEmpty()) {
            for (var drop : leftover.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), drop);
            }
        }
        return messages.text("stage_binder_given", stage.name());
    }

    private void patch(JsonObject data) {
        String stageId = optStageId(data);
        var targetIds = stageFixtureIds(data, stageId);
        if (targetIds.isEmpty() || targetIds.size() > 4096 || targetIds.stream().distinct().count() != targetIds.size()) {
            throw new IllegalArgumentException("invalid");
        }
        var changes = new java.util.LinkedHashMap<UUID, dev.cloudfl4re.monokit.model.LightingState>();
        long now = System.currentTimeMillis();
        var body = data.getAsJsonObject("patch");
        boolean instant = body.has("instant") && body.get("instant").isJsonPrimitive() && body.get("instant").getAsBoolean();
        for (var id : targetIds) {
            changes.put(id, editor.apply(fixtures.require(id).state, body, now));
        }
        changes.forEach((id, next) -> fixtures.require(id).instantSwitch = instant);
        fixtures.setBatch(changes);
    }

    private void patchSpeaker(JsonObject data) {
        String stageId = optStageId(data);
        var targetIds = stageFixtureIds(data, stageId);
        if (targetIds.isEmpty() || targetIds.size() > 4096 || targetIds.stream().distinct().count() != targetIds.size()) {
            throw new IllegalArgumentException("invalid");
        }
        var body = data.getAsJsonObject("patch");
        var changes = new java.util.LinkedHashMap<UUID, dev.cloudfl4re.monokit.model.SpeakerState>();
        for (var id : targetIds) {
            var record = fixtures.requireSpeaker(id);
            changes.put(id, speakerEditor.apply(record.speakerState(), record.type(), body));
        }
        fixtures.setSpeakerBatch(changes);
    }

    private void patchMic(JsonObject data) {
        if (microphones == null) throw new IllegalArgumentException("invalid");
        String stageId = optStageId(data);
        var targetIds = ids(data);
        if (targetIds.isEmpty() || targetIds.size() > 512) throw new IllegalArgumentException("invalid");
        var body = data.getAsJsonObject("patch");
        for (var id : targetIds) {
            microphones.patch(id, stageId, body);
        }
    }

    private String giveHandheldMic(JsonObject data) {
        if (microphones == null || items == null) throw new IllegalArgumentException("invalid");
        var stage = stages.require(requireStageId(data));
        String playerName = optStr(data, "player", "");
        if (playerName.isEmpty() || Bukkit.getServer() == null) throw new IllegalArgumentException("player_required");
        var player = Bukkit.getPlayerExact(playerName);
        if (player == null || !player.isOnline()) throw new IllegalArgumentException("player_required");
        String customName = optStr(data, "name", "");
        var created = microphones.giveHandheld(player, stage.id().toString(), customName);
        return messages.text("mic_handheld_given", player.getName(), created.name, stage.name());
    }

    private void resetType(String stageId, String rawKind) {
        String kind = FixtureManager.normalizeKind(rawKind);
        var patch = new JsonObject();
        patch.addProperty("color", 0xffffff);
        var effect = new JsonObject();
        effect.addProperty("movement", "STATIC");
        effect.addProperty("colorMode", "MANUAL");
        effect.addProperty("strobe", false);
        effect.addProperty("breathe", false);
        effect.addProperty("flow", false);
        patch.add("effect", effect);
        long now = System.currentTimeMillis();
        var updates = new java.util.LinkedHashMap<UUID, dev.cloudfl4re.monokit.model.LightingState>();
        for (var record : fixtures.inStage(stageId)) {
            if (!record.kind.equals(kind)) continue;
            fixtures.clearHoldStrobe(record.id);
            updates.put(record.id, editor.apply(record.state, patch, now));
        }
        fixtures.setBatch(updates);
        fixtures.updateController(stageId, kind, current -> current.withCarousel(false, current.carouselTicks(), current.carouselMembers()));
    }

    private String requireStageId(JsonObject data) {
        String stageId = optStageId(data);
        if (stageId.isEmpty() || !stages.exists(stageId)) throw new IllegalArgumentException("stage_not_found");
        return stageId;
    }

    private FixtureRecord requireBoundFixture(UUID id, String expectedStageId) {
        var record = fixtures.requireControllable(id);
        String actualStage = record.stageId == null ? "" : record.stageId;
        if (actualStage.isEmpty() || !stages.exists(actualStage)) {
            throw new IllegalArgumentException("fixture_unbound");
        }
        if (expectedStageId != null && !expectedStageId.isEmpty() && !Objects.equals(expectedStageId, actualStage)) {
            throw new IllegalArgumentException("stage_mismatch");
        }
        return record;
    }

    private List<UUID> stageFixtureIds(JsonObject data, String expectedStageId) {
        if (expectedStageId != null && !expectedStageId.isEmpty() && !stages.exists(expectedStageId)) {
            throw new IllegalArgumentException("stage_not_found");
        }
        var result = ids(data);
        for (var id : result) {
            requireBoundFixture(id, expectedStageId);
        }
        return result;
    }

    private static String optStageId(JsonObject data) {
        if (data == null || !data.has("stageId") || !data.get("stageId").isJsonPrimitive()) return "";
        String value = data.get("stageId").getAsString();
        return value == null ? "" : value.trim();
    }

    private static String optStr(JsonObject data, String key, String fallback) {
        if (data == null || !data.has(key) || !data.get(key).isJsonPrimitive()) return fallback;
        String value = data.get(key).getAsString();
        return value == null ? fallback : value.trim();
    }

    private static UUID uuid(JsonObject data, String key) { return UUID.fromString(data.get(key).getAsString()); }

    private static ArrayList<UUID> ids(JsonObject data) {
        var result = new ArrayList<UUID>();
        data.getAsJsonArray("ids").forEach(value -> result.add(UUID.fromString(value.getAsString())));
        return result;
    }
}

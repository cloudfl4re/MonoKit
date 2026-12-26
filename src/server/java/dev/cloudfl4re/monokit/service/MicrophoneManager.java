package dev.cloudfl4re.monokit.service;

import com.google.gson.JsonObject;
import dev.cloudfl4re.monokit.model.FixtureKind;
import dev.cloudfl4re.monokit.model.FixtureRecord;
import dev.cloudfl4re.monokit.model.HandheldMicRecord;
import dev.cloudfl4re.monokit.model.MicrophoneState;
import dev.cloudfl4re.monokit.model.Stage;
import dev.cloudfl4re.monokit.persistence.ShowDocument;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class MicrophoneManager {
    private static final double STAND_MAX_DIST_SQ = 3.5 * 3.5;
    private static final int MAX_HANDHELD_MICS = 256;

    private final ShowDocument document;
    private final FixtureManager fixtures;
    private final StageManager stages;
    private final FixtureItems items;
    private final VoiceBridgeClient voiceBridge;
    private final MicrophoneStateEditor editor = new MicrophoneStateEditor();
    private final LinkedHashMap<UUID, HandheldMicRecord> handhelds = new LinkedHashMap<>();
    private final Runnable changed;
    private final BiConsumer<Player, String> notifier;

    public MicrophoneManager(ShowDocument document, FixtureManager fixtures, StageManager stages,
                             FixtureItems items, VoiceBridgeClient voiceBridge,
                             Runnable changed, BiConsumer<Player, String> notifier) {
        this.document = document;
        this.fixtures = fixtures;
        this.stages = stages;
        this.items = items;
        this.voiceBridge = voiceBridge;
        this.changed = changed;
        this.notifier = notifier;
        if (document.handheldMics == null) document.handheldMics = new ArrayList<>();
        Set<String> validStages = new HashSet<>();
        for (var stage : stages.all()) {
            validStages.add(stage.id().toString());
        }
        for (var rec : document.handheldMics) {
            if (rec == null || rec.id == null) continue;
            if (rec.name == null || rec.name.isBlank()) rec.name = "无线麦克风";
            rec.stageId = (rec.stageId != null && validStages.contains(rec.stageId)) ? rec.stageId : "";
            rec.holderId = null;
            rec.holderName = "";
            rec.setMicState(rec.micState().revised(fixtures.nextRevision()));
            handhelds.put(rec.id, rec);
        }
        syncDocument();
    }

    public Collection<HandheldMicRecord> allHandheld() {
        return List.copyOf(handhelds.values());
    }

    public HandheldMicRecord findHandheld(UUID id) {
        return id == null ? null : handhelds.get(id);
    }

    public HandheldMicRecord createHandheld(String stageId, String rawName) {
        return createHandheld(stageId, rawName, "");
    }

    public HandheldMicRecord giveHandheld(Player player, String stageId, String rawName) {
        var record = createHandheld(stageId, rawName, player.getName());
        player.getInventory().addItem(createHandheldItem(record)).values()
                .forEach(drop -> player.getWorld().dropItemNaturally(player.getLocation(), drop));
        return record;
    }

    private HandheldMicRecord createHandheld(String stageId, String rawName, String playerName) {
        if (handhelds.size() >= MAX_HANDHELD_MICS) throw new IllegalArgumentException("fixture_limit");
        String safeStage = stageId == null ? "" : stageId.trim();
        if (!safeStage.isEmpty() && !stages.exists(safeStage)) throw new IllegalArgumentException("stage_not_found");
        String name = (rawName == null || rawName.isBlank())
                ? defaultHandheldName(playerName)
                : Names.validate(rawName);
        var state = MicrophoneState.defaults(FixtureKind.HANDHELD_MIC).revised(fixtures.nextRevision());
        var record = new HandheldMicRecord(UUID.randomUUID(), name, safeStage, state);
        handhelds.put(record.id, record);
        syncDocument();
        changed.run();
        return record;
    }

    private String defaultHandheldName(String playerName) {
        if (playerName.isEmpty()) return "无线麦克风 #" + (handhelds.size() + 1);
        var names = new HashSet<String>();
        for (var record : handhelds.values()) names.add(record.name);
        int number = 1;
        String prefix = "无线" + playerName + "#";
        String name = prefix + number + "号麦克风";
        while (names.contains(name)) {
            name = prefix + ++number + "号麦克风";
        }
        return name;
    }

    public HandheldMicRecord ensureHandheldForItem(ItemStack item, String stageId) {
        UUID existingId = items.handheldMicId(item);
        if (existingId != null) {
            HandheldMicRecord found = handhelds.get(existingId);
            if (found != null) return found;
        }
        var created = createHandheld(stageId, "");
        String stageName = stageNameOf(created.stageId);
        var st = created.micState();
        items.refreshHandheldMicMeta(item, created.id, created.name, stageName, st.enabled(), st.earMonitor());
        return created;
    }

    public ItemStack createHandheldItem(HandheldMicRecord record) {
        var st = record.micState();
        return items.createHandheldMic(record.id, record.name, stageNameOf(record.stageId), st.enabled(), st.earMonitor());
    }

    public void bindHandheld(UUID micId, String stageId, ItemStack optionalItem) {
        var rec = handhelds.get(micId);
        if (rec == null) throw new IllegalArgumentException("not_found");
        String safeStage = stageId == null ? "" : stageId.trim();
        if (!safeStage.isEmpty() && !stages.exists(safeStage)) throw new IllegalArgumentException("stage_not_found");
        rec.stageId = safeStage;
        rec.setMicState(rec.micState().revised(fixtures.nextRevision()));
        if (optionalItem != null) {
            var st = rec.micState();
            items.refreshHandheldMicMeta(optionalItem, rec.id, rec.name, stageNameOf(rec.stageId), st.enabled(), st.earMonitor());
        }
        changed.run();
    }

    public void unbindStage(String stageId) {
        if (stageId == null || stageId.isEmpty()) return;
        boolean touched = false;
        for (var rec : handhelds.values()) {
            if (stageId.equals(rec.stageId)) {
                rec.stageId = "";
                rec.setMicState(rec.micState().withEnabled(false, fixtures.nextRevision()));
                touched = true;
            }
        }
        if (touched) changed.run();
    }

    public void patch(UUID id, String expectedStageId, JsonObject body) {
        if (expectedStageId != null && !expectedStageId.isEmpty() && !stages.exists(expectedStageId)) {
            throw new IllegalArgumentException("stage_not_found");
        }
        FixtureRecord stand = fixtures.findMicStand(id);
        if (stand != null) {
            requireStageMatch(stand.stageId, expectedStageId);
            MicrophoneState next = editor.apply(stand.micState(), FixtureKind.MIC_STAND, body);
            fixtures.setMicStand(id, next);
            changed.run();
            return;
        }
        HandheldMicRecord hh = handhelds.get(id);
        if (hh == null) throw new IllegalArgumentException("not_found");
        requireStageMatch(hh.stageId, expectedStageId);
        MicrophoneState next = editor.apply(hh.micState(), FixtureKind.HANDHELD_MIC, body).revised(fixtures.nextRevision());
        if (next.locked()) {
            next = next.withEnabled(false, fixtures.nextRevision());
        }
        hh.setMicState(next);
        refreshHolderItems(hh);
        changed.run();
    }

    public void rename(UUID id, String expectedStageId, String rawName) {
        String name = Names.validate(rawName);
        FixtureRecord stand = fixtures.findMicStand(id);
        if (stand != null) {
            requireStageMatch(stand.stageId, expectedStageId);
            stand.name = name;
            fixtures.touchMicStand(id);
            changed.run();
            return;
        }
        HandheldMicRecord hh = handhelds.get(id);
        if (hh == null) throw new IllegalArgumentException("not_found");
        requireStageMatch(hh.stageId, expectedStageId);
        hh.name = name;
        hh.setMicState(hh.micState().revised(fixtures.nextRevision()));
        refreshHolderItems(hh);
        changed.run();
    }

    public void kick(UUID id, String expectedStageId) {
        FixtureRecord stand = fixtures.findMicStand(id);
        if (stand != null) {
            requireStageMatch(stand.stageId, expectedStageId);
            UUID prevUser = stand.activeUserId;
            if (prevUser != null) {
                stand.activeUserId = null;
                stand.activeUserName = "";
                fixtures.touchMicStand(id);
                Player p = Bukkit.getPlayer(prevUser);
                if (p != null && p.isOnline() && notifier != null) {
                    notifier.accept(p, "mic_kicked");
                }
            }
            return;
        }
        HandheldMicRecord hh = handhelds.get(id);
        if (hh == null) throw new IllegalArgumentException("not_found");
        requireStageMatch(hh.stageId, expectedStageId);
        hh.setMicState(hh.micState().withEnabled(false, fixtures.nextRevision()));
        refreshHolderItems(hh);
        if (hh.holderId != null) {
            Player p = Bukkit.getPlayer(hh.holderId);
            if (p != null && p.isOnline() && notifier != null) {
                notifier.accept(p, "mic_kicked");
            }
        }
        changed.run();
    }

    public void deleteHandheld(UUID id, String expectedStageId) {
        deleteHandhelds(List.of(id), expectedStageId);
    }

    public void deleteHandhelds(List<UUID> ids, String expectedStageId) {
        if (ids.isEmpty() || ids.size() > MAX_HANDHELD_MICS || new HashSet<>(ids).size() != ids.size()) {
            throw new IllegalArgumentException("invalid");
        }
        for (var id : ids) {
            HandheldMicRecord hh = handhelds.get(id);
            if (hh == null) throw new IllegalArgumentException("not_found");
            requireStageMatch(hh.stageId, expectedStageId);
        }
        ids.forEach(handhelds::remove);
        syncDocument();
        changed.run();
    }

    public StandInteractResult interactStand(Player player, FixtureRecord stand, boolean sneaking) {
        if (!player.hasPermission("monokit.mic")) return new StandInteractResult("denied", "");
        MicrophoneState st = stand.micState();
        if (st.locked()) return new StandInteractResult("mic_locked", stand.name);
        if (stand.stageId == null || stand.stageId.isEmpty() || !stages.exists(stand.stageId)) {
            return new StandInteractResult("mic_unbound", stand.name);
        }
        UUID uid = player.getUniqueId();
        if (sneaking && uid.equals(stand.activeUserId)) {
            boolean nextMonitor = !st.earMonitor();
            fixtures.setMicStand(stand.id, st.withEarMonitor(nextMonitor, st.revision()));
            changed.run();
            return new StandInteractResult(nextMonitor ? "mic_ear_monitor_on" : "mic_ear_monitor_off", stand.name);
        }
        if (uid.equals(stand.activeUserId)) {
            stand.activeUserId = null;
            stand.activeUserName = "";
            fixtures.touchMicStand(stand.id);
            return new StandInteractResult("mic_stand_released", stand.name);
        }
        if (stand.activeUserId != null) {
            return new StandInteractResult("mic_stand_occupied", stand.activeUserName);
        }
        releasePlayerFromStands(uid);
        stand.activeUserId = uid;
        stand.activeUserName = player.getName();
        fixtures.touchMicStand(stand.id);
        return new StandInteractResult("mic_stand_claimed", stand.name);
    }

    public HandheldInteractResult interactHandheld(Player player, ItemStack item, boolean sneaking) {
        if (!player.hasPermission("monokit.mic")) return new HandheldInteractResult("denied", "", "");
        HandheldMicRecord rec = ensureHandheldForItem(item, "");
        MicrophoneState st = rec.micState();
        if (st.locked()) return new HandheldInteractResult("mic_locked", rec.name, "");
        if (rec.stageId == null || rec.stageId.isEmpty() || !stages.exists(rec.stageId)) {
            return new HandheldInteractResult("mic_unbound", rec.name, "");
        }
        if (sneaking) {
            boolean nextMonitor = !st.earMonitor();
            rec.setMicState(st.withEarMonitor(nextMonitor, fixtures.nextRevision()));
            items.refreshHandheldMicMeta(item, rec.id, rec.name, stageNameOf(rec.stageId), rec.micState().enabled(), nextMonitor);
            changed.run();
            return new HandheldInteractResult(nextMonitor ? "mic_ear_monitor_on" : "mic_ear_monitor_off", rec.name, stageNameOf(rec.stageId));
        }
        boolean nextEnabled = !st.enabled();
        rec.setMicState(st.withEnabled(nextEnabled, fixtures.nextRevision()));
        items.refreshHandheldMicMeta(item, rec.id, rec.name, stageNameOf(rec.stageId), nextEnabled, rec.micState().earMonitor());
        changed.run();
        return new HandheldInteractResult(nextEnabled ? "mic_handheld_on" : "mic_handheld_off", rec.name, stageNameOf(rec.stageId));
    }

    public void releasePlayer(UUID playerId) {
        if (playerId == null) return;
        releasePlayerFromStands(playerId);
        for (var hh : handhelds.values()) {
            if (playerId.equals(hh.holderId)) {
                hh.holderId = null;
                hh.holderName = "";
                hh.setMicState(hh.micState().revised(fixtures.nextRevision()));
            }
        }
    }

    private void releasePlayerFromStands(UUID playerId) {
        for (var stand : fixtures.allMicStands()) {
            if (playerId.equals(stand.activeUserId)) {
                stand.activeUserId = null;
                stand.activeUserName = "";
                fixtures.touchMicStand(stand.id);
            }
        }
    }

    public void tick() {
        for (var stand : fixtures.allMicStands()) {
            if (stand.activeUserId == null) continue;
            Player p = Bukkit.getPlayer(stand.activeUserId);
            MicrophoneState st = stand.micState();
            boolean valid = p != null && p.isOnline() && !p.isDead()
                    && !st.locked() && st.enabled()
                    && stand.stageId != null && !stand.stageId.isEmpty() && stages.exists(stand.stageId)
                    && p.getWorld() != null && p.getWorld().getKey().toString().equals(stand.dimension);
            if (valid) {
                var loc = p.getLocation();
                double dx = loc.getX() - (stand.x + 0.5);
                double dy = loc.getY() - stand.y;
                double dz = loc.getZ() - (stand.z + 0.5);
                if (dx * dx + dy * dy + dz * dz > STAND_MAX_DIST_SQ) {
                    valid = false;
                }
            }
            if (!valid) {
                Player prev = p;
                stand.activeUserId = null;
                stand.activeUserName = "";
                fixtures.touchMicStand(stand.id);
                if (prev != null && prev.isOnline() && notifier != null) {
                    notifier.accept(prev, "mic_stand_auto_released");
                }
            }
        }

        if (!handhelds.isEmpty()) updateHandheldHolders();
        pushVoiceBridge();
    }

    private void updateHandheldHolders() {
        var nextHolders = new HashMap<UUID, Player>();
        for (var player : Bukkit.getOnlinePlayers()) {
            if (!player.hasPermission("monokit.mic")) continue;
            UUID micId = heldMicId(player.getInventory().getItemInMainHand());
            if (micId == null) micId = heldMicId(player.getInventory().getItemInOffHand());
            if (micId != null && handhelds.containsKey(micId)) {
                nextHolders.put(micId, player);
            }
        }
        for (var hh : handhelds.values()) {
            Player holder = nextHolders.get(hh.id);
            UUID nextUid = holder == null ? null : holder.getUniqueId();
            String nextName = holder == null ? "" : holder.getName();
            if (!Objects.equals(hh.holderId, nextUid) || !Objects.equals(hh.holderName, nextName)) {
                hh.holderId = nextUid;
                hh.holderName = nextName;
                hh.setMicState(hh.micState().revised(fixtures.nextRevision()));
            }
        }
    }

    public List<MicView> views() {
        var out = new ArrayList<MicView>(handhelds.size() + 8);
        for (var stand : fixtures.allMicStands()) {
            MicrophoneState st = stand.micState();
            out.add(new MicView(
                    stand.id, stand.name, true, stand.dimension, stand.x, stand.y, stand.z,
                    stand.stageId == null ? "" : stand.stageId,
                    st.enabled(), st.locked(), st.earMonitor(), st.gain(),
                    stand.activeUserId, stand.activeUserName == null ? "" : stand.activeUserName,
                    st.revision()));
        }
        for (var hh : handhelds.values()) {
            MicrophoneState st = hh.micState();
            out.add(new MicView(
                    hh.id, hh.name, false, "", 0, 0, 0,
                    hh.stageId == null ? "" : hh.stageId,
                    st.enabled(), st.locked(), st.earMonitor(), st.gain(),
                    hh.holderId, hh.holderName == null ? "" : hh.holderName,
                    st.revision()));
        }
        return out;
    }

    private void pushVoiceBridge() {
        if (!voiceBridge.available()) return;
        var sessions = new HashMap<UUID, Object[]>();
        int fp = 17;
        for (var stand : fixtures.allMicStands()) {
            MicrophoneState st = stand.micState();
            if (stand.activeUserId == null || !st.enabled() || st.locked()) continue;
            if (stand.stageId == null || stand.stageId.isEmpty()) continue;
            sessions.put(stand.activeUserId, new Object[] { stand.id, stand.stageId, st.earMonitor(), st.gain() });
            fp = fp * 31 + Objects.hash(stand.activeUserId, stand.id, stand.stageId, st.earMonitor(), st.gain());
        }
        for (var hh : handhelds.values()) {
            MicrophoneState st = hh.micState();
            if (hh.holderId == null || !st.enabled() || st.locked()) continue;
            if (hh.stageId == null || hh.stageId.isEmpty()) continue;
            if (sessions.containsKey(hh.holderId)) continue;
            sessions.put(hh.holderId, new Object[] { hh.id, hh.stageId, st.earMonitor(), st.gain() });
            fp = fp * 31 + Objects.hash(hh.holderId, hh.id, hh.stageId, st.earMonitor(), st.gain());
        }

        var stageSpeakers = new HashMap<String, List<Object[]>>();
        for (var sp : fixtures.allSpeakers()) {
            if (!sp.loaded || sp.stageId == null || sp.stageId.isEmpty()) continue;
            var s = sp.speakerState();
            if (s == null || !s.enabled()) continue;
            stageSpeakers.computeIfAbsent(sp.stageId, ignored -> new ArrayList<>())
                    .add(new Object[] { sp.dimension, sp.x + 0.5, sp.y + 0.5, sp.z + 0.5, s.maxDistance() });
            fp = fp * 31 + Objects.hash(sp.id, sp.stageId, sp.dimension, sp.x, sp.y, sp.z, s.maxDistance());
        }
        voiceBridge.sync(sessions, stageSpeakers, fp);
    }

    private UUID heldMicId(ItemStack item) {
        return items.isHandheldMic(item) ? items.handheldMicId(item) : null;
    }

    private void refreshHolderItems(HandheldMicRecord hh) {
        if (hh.holderId == null) return;
        Player p = Bukkit.getPlayer(hh.holderId);
        if (p == null || !p.isOnline()) return;
        String stageName = stageNameOf(hh.stageId);
        var st = hh.micState();
        var inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            var item = inv.getItem(i);
            if (hh.id.equals(items.handheldMicId(item))) {
                items.refreshHandheldMicMeta(item, hh.id, hh.name, stageName, st.enabled(), st.earMonitor());
                inv.setItem(i, item);
            }
        }
    }

    private String stageNameOf(String stageId) {
        Stage s = stages.find(stageId);
        return s != null ? s.name() : "";
    }

    private void requireStageMatch(String actualStage, String expectedStageId) {
        String safeActual = actualStage == null ? "" : actualStage;
        if (safeActual.isEmpty() || !stages.exists(safeActual)) {
            throw new IllegalArgumentException("fixture_unbound");
        }
        if (expectedStageId != null && !expectedStageId.isEmpty() && !Objects.equals(expectedStageId, safeActual)) {
            throw new IllegalArgumentException("stage_mismatch");
        }
    }

    private void syncDocument() {
        document.handheldMics = new ArrayList<>(handhelds.values());
    }

    public void close() {
        voiceBridge.clear();
    }

    public record StandInteractResult(String messageKey, String arg) {}
    public record HandheldInteractResult(String messageKey, String micName, String stageName) {}
    public record MicView(
            UUID id, String name, boolean stand, String dimension, int x, int y, int z,
            String stageId, boolean enabled, boolean locked, boolean earMonitor, double gain,
            UUID activeUserId, String activeUserName, long revision) {}
}

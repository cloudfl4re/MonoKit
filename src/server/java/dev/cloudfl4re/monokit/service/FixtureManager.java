package dev.cloudfl4re.monokit.service;

import dev.cloudfl4re.monokit.model.ControllerState;
import dev.cloudfl4re.monokit.model.FixtureArea;
import dev.cloudfl4re.monokit.model.FixtureFootprint;
import dev.cloudfl4re.monokit.model.FixtureKind;
import dev.cloudfl4re.monokit.model.FixtureRecord;
import dev.cloudfl4re.monokit.model.LightingState;
import dev.cloudfl4re.monokit.model.MicrophoneState;
import dev.cloudfl4re.monokit.model.SpeakerState;
import dev.cloudfl4re.monokit.persistence.ShowDocument;
import dev.cloudfl4re.monokit.show.ShowLighting;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.bukkit.Bukkit;

public final class FixtureManager {
    private static final List<String> LIGHT_KINDS = List.of("profile", "follow", "laser", "q7", "line");
    private static final double FOLLOW_MAX_RANGE = 64.0;
    private static final double FOLLOW_PIVOT_Y = 0.5278;
    private final ShowDocument document;
    private final LinkedHashMap<UUID, FixtureRecord> fixtures = new LinkedHashMap<>();
    private final Map<Position, FixtureRecord> positions = new HashMap<>();
    private List<FixtureRecord> lights, followLights, speakers, micStands, controllable;
    private final HashMap<UUID, FlowPos> flowOrder = new HashMap<>();
    private final HashMap<UUID, Set<String>> holdStrobeHolders = new HashMap<>();
    private long revision;

    public FixtureManager(ShowDocument document) {
        this.document = document;
        if (document.controllers == null) document.controllers = new LinkedHashMap<>();
        if (document.stages == null) document.stages = new ArrayList<>();
        if (document.stageControllers == null) document.stageControllers = new LinkedHashMap<>();
        document.stages.removeIf(s -> s == null || s.id() == null);
        Set<String> validStages = new HashSet<>();
        for (var s : document.stages) {
            String sid = s.id().toString();
            validStages.add(sid);
            ensureStageControllers(sid);
        }
        document.stageControllers.keySet().retainAll(validStages);
        for (var kind : LIGHT_KINDS) {
            var existing = document.controllers.get(kind);
            document.controllers.put(kind, existing == null ? ControllerState.defaults() : existing.normalized());
        }
        for (var record : document.fixtures) {
            if (record.id == null || record.state == null) throw new IllegalArgumentException("show.json: fixture");
            if ("wash".equals(record.kind)) record.kind = "q7";
            if (record.group == null) record.group = "";
            record.stageId = (record.stageId != null && validStages.contains(record.stageId)) ? record.stageId : "";
            if (!"wall".equals(record.mount) && !"ceiling".equals(record.mount)) record.mount = "floor";
            if (!"top".equals(record.slot) && !"middle".equals(record.slot)) record.slot = "bottom";
            record.loaded = false;
            record.holdStrobe = false;
            record.instantSwitch = false;
            record.streamSmooth = false;
            record.followActive = false;
            record.followSuppressed = false;
            record.followPan = 0;
            record.followTilt = 0;
            record.followLength = 0;
            record.followRevision = 0;
            record.lastBroadcastFollowTarget = null;
            if (record.type().isSpeaker()) {
                record.setSpeaker(record.speaker);
                revision = Math.max(revision, record.speakerState().revision());
            } else {
                record.speaker = null;
            }
            if (record.type().isMicStand()) {
                record.setMic(record.microphone);
                record.activeUserId = null;
                record.activeUserName = "";
                revision = Math.max(revision, record.micState().revision());
            } else {
                record.microphone = null;
            }
            fixtures.put(record.id, record);
            revision = Math.max(revision, record.state.revision());
        }
        fixtures.values().forEach(this::indexPosition);
        for (var group : document.groups) {
            for (var memberId : group.fixtures()) {
                var record = fixtures.get(memberId);
                if (record != null && record.group.isEmpty()) record.group = group.name();
            }
        }
        long start = System.currentTimeMillis();
        for (var record : fixtures.values()) {
            var norm = record.state.normalized(record.type());
            record.setState(norm.withEffect(norm.effect().restart(start), ++revision));
            if (record.type().isSpeaker()) {
                record.setSpeaker(record.speakerState().revised(++revision));
            }
            if (record.type().isMicStand()) {
                record.setMic(record.micState().revised(++revision));
            }
        }
        reassignSequences(false);
        pruneControllers();
        recomputeFlow(false);
        syncPlacements();
    }

    public List<FixtureRecord> placements() { return document.fixtures; }
    public Collection<FixtureRecord> all() { return lights; }
    public Collection<FixtureRecord> allSpeakers() { return speakers; }
    public Collection<FixtureRecord> allMicStands() { return micStands; }
    public Collection<FixtureRecord> controllable() { return controllable; }
    public boolean emitsLight(FixtureRecord record) { return record.type().emitsLight(); }
    public boolean isSpeaker(FixtureRecord record) { return record.type().isSpeaker(); }
    public boolean isMicStand(FixtureRecord record) { return record.type().isMicStand(); }
    public boolean isControllable(FixtureRecord record) { return record.type().isControllable(); }

    public ControllerState controller(String kind) {
        String key = normalizeKind(kind);
        return document.controllers.computeIfAbsent(key, ignored -> ControllerState.defaults());
    }

    public Map<String, ControllerState> controllers() { return document.controllers; }

    public Map<String, Map<String, ControllerState>> stageControllers() { return document.stageControllers; }

    public void ensureStageControllers(String stageId) {
        if (stageId == null || stageId.isEmpty()) return;
        var map = document.stageControllers.computeIfAbsent(stageId, ignored -> new LinkedHashMap<>());
        for (var kind : LIGHT_KINDS) {
            var existing = map.get(kind);
            map.put(kind, existing == null ? ControllerState.defaults() : existing.normalized());
        }
    }

    public void removeStageControllers(String stageId) {
        if (stageId == null || stageId.isEmpty()) return;
        document.stageControllers.remove(stageId);
    }

    public ControllerState controller(String stageId, String kind) {
        String key = normalizeKind(kind);
        if (stageId == null || stageId.isEmpty()) return ControllerState.defaults();
        ensureStageControllers(stageId);
        return document.stageControllers.get(stageId).get(key);
    }

    public void updateController(String stageId, String kind, UnaryOperator<ControllerState> operator) {
        if (stageId == null || stageId.isEmpty()) throw new IllegalArgumentException("stage_not_found");
        String key = normalizeKind(kind);
        var updated = operator.apply(controller(stageId, key)).normalized();
        var validMembers = updated.carouselMembers().stream()
                .filter(id -> {
                    var rec = fixtures.get(id);
                    return rec != null && rec.kind.equals(key) && stageId.equals(rec.stageId);
                }).distinct().toList();
        document.stageControllers.get(stageId).put(key,
                updated.withCarousel(updated.carouselEnabled(), updated.carouselTicks(), validMembers));
        touchStageKind(stageId, key);
    }

    public void updateController(String kind, UnaryOperator<ControllerState> operator) {
        String key = normalizeKind(kind);
        var updated = operator.apply(controller(key)).normalized();
        var validMembers = updated.carouselMembers().stream()
                .filter(id -> {
                    var rec = fixtures.get(id);
                    return rec != null && rec.kind.equals(key);
                }).distinct().toList();
        document.controllers.put(key, updated.withCarousel(updated.carouselEnabled(), updated.carouselTicks(), validMembers));
        touchKind(key);
    }

    public List<FixtureRecord> inStage(String stageId) {
        if (stageId == null || stageId.isEmpty()) return List.of();
        return fixtures.values().stream()
                .filter(f -> emitsLight(f) && stageId.equals(f.stageId))
                .toList();
    }

    public int countInStage(String stageId) {
        if (stageId == null || stageId.isEmpty()) return 0;
        int count = 0;
        for (var f : fixtures.values()) {
            if (isControllable(f) && stageId.equals(f.stageId)) count++;
        }
        return count;
    }

    public BindOutcome bindStage(UUID fixtureId, String stageId) {
        var record = requireControllable(fixtureId);
        if (stageId == null || stageId.isEmpty()) throw new IllegalArgumentException("invalid");
        var outcome = assignStage(record, stageId);
        if (outcome.status() != BindStatus.ALREADY_BOUND && emitsLight(record)) refreshStageLighting();
        return outcome;
    }

    public AreaBindOutcome bindArea(FixtureArea area, String stageId, List<FixtureRecord> additions, int limit) {
        if (stageId == null || stageId.isEmpty()) throw new IllegalArgumentException("invalid");
        if (!additions.isEmpty()) {
            if (additions.size() > limit - fixtures.size()) throw new IllegalArgumentException("fixture_limit");
            var newIds = new HashSet<UUID>();
            var occupied = new HashSet<Position>();
            for (var record : additions) {
                if (!isControllable(record) || !area.intersects(record) || !record.stageId.isEmpty()
                        || fixtures.containsKey(record.id) || !newIds.add(record.id)) {
                    throw new IllegalArgumentException("invalid");
                }
                for (var cell : FixtureFootprint.cells(record.kind, record.facing, record.mount)) {
                    var pos = new Position(record.dimension, record.x + cell.x(), record.y + cell.y(), record.z + cell.z());
                    if (positions.containsKey(pos) || !occupied.add(pos)) throw new IllegalArgumentException("occupied");
                }
            }
            for (var record : additions) registerPlacement(record);
            syncPlacements();
        }
        int bound = 0, transferred = 0, alreadyBound = 0;
        boolean lightsChanged = false;
        for (var record : controllable) {
            if (!area.intersects(record)) continue;
            switch (assignStage(record, stageId).status()) {
                case BOUND -> bound++;
                case TRANSFERRED -> transferred++;
                case ALREADY_BOUND -> {
                    alreadyBound++;
                    continue;
                }
            }
            if (emitsLight(record)) lightsChanged = true;
        }
        if (lightsChanged) refreshStageLighting();
        return new AreaBindOutcome(bound, transferred, alreadyBound);
    }

    private BindOutcome assignStage(FixtureRecord record, String stageId) {
        String prev = record.stageId == null ? "" : record.stageId;
        if (stageId.equals(prev)) {
            return new BindOutcome(BindStatus.ALREADY_BOUND, prev);
        }
        record.stageId = stageId;
        record.clearShow();
        if (emitsLight(record)) {
            record.setState(record.state.revised(++revision));
        } else if (isSpeaker(record)) {
            record.setSpeaker(record.speakerState().revised(++revision));
        } else if (isMicStand(record)) {
            record.setMic(record.micState().revised(++revision));
        }
        return new BindOutcome(prev.isEmpty() ? BindStatus.BOUND : BindStatus.TRANSFERRED, prev);
    }

    private void refreshStageLighting() {
        pruneControllers();
        reassignSequences(true);
        recomputeFlow(true);
    }

    public String unbindFixture(UUID fixtureId) {
        var record = requireControllable(fixtureId);
        String prev = record.stageId == null ? "" : record.stageId;
        if (prev.isEmpty()) return "";
        record.stageId = "";
        record.clearShow();
        if (emitsLight(record)) {
            holdStrobeHolders.remove(record.id);
            record.holdStrobe = false;
            record.instantSwitch = true;
            record.streamSmooth = false;
            record.setState(record.state.withEnabled(false, ++revision));
            refreshStageLighting();
        } else if (isSpeaker(record)) {
            record.setSpeaker(record.speakerState().revised(++revision));
        } else if (isMicStand(record)) {
            record.activeUserId = null;
            record.activeUserName = "";
            record.setMic(record.micState().revised(++revision));
        }
        return prev;
    }

    public int unbindStage(String stageId) {
        if (stageId == null || stageId.isEmpty()) return 0;
        int count = 0;
        for (var record : fixtures.values()) {
            if (stageId.equals(record.stageId)) {
                record.stageId = "";
                record.clearShow();
                if (emitsLight(record)) {
                    holdStrobeHolders.remove(record.id);
                    record.holdStrobe = false;
                    record.instantSwitch = true;
                    record.streamSmooth = false;
                    record.setState(record.state.withEnabled(false, ++revision));
                } else if (isSpeaker(record)) {
                    record.setSpeaker(record.speakerState().revised(++revision));
                } else if (isMicStand(record)) {
                    record.activeUserId = null;
                    record.activeUserName = "";
                    record.setMic(record.micState().revised(++revision));
                }
                count++;
            }
        }
        removeStageControllers(stageId);
        refreshStageLighting();
        return count;
    }

    public void touchStageKind(String stageId, String kind) {
        if (stageId == null || stageId.isEmpty()) return;
        String key = normalizeKind(kind);
        for (var record : fixtures.values()) {
            if (stageId.equals(record.stageId) && record.kind.equals(key)) {
                record.setState(record.state.revised(++revision));
            }
        }
    }

    public void setHoldStrobe(List<UUID> ids, boolean on) {
        setHoldStrobe("", ids, on);
    }

    public void setHoldStrobe(String sessionId, List<UUID> ids, boolean on) {
        if (ids == null || ids.isEmpty()) return;
        String owner = (sessionId == null || sessionId.isBlank()) ? "_global" : sessionId;
        for (var id : ids) {
            var record = fixtures.get(id);
            if (record == null || !emitsLight(record)) continue;
            if (on) {
                holdStrobeHolders.computeIfAbsent(id, ignored -> new HashSet<>()).add(owner);
            } else {
                var holders = holdStrobeHolders.get(id);
                if (holders != null) {
                    holders.remove(owner);
                    if (holders.isEmpty()) holdStrobeHolders.remove(id);
                }
            }
            boolean nextHold = holdStrobeHolders.containsKey(id);
            if (record.holdStrobe != nextHold) {
                record.holdStrobe = nextHold;
                record.setState(record.state.revised(++revision));
            }
        }
    }

    public void clearHoldStrobe(UUID id) {
        holdStrobeHolders.remove(id);
        var record = fixtures.get(id);
        if (record != null && record.holdStrobe) {
            record.holdStrobe = false;
            record.setState(record.state.revised(++revision));
        }
    }

    public void clearHoldStrobes() {
        holdStrobeHolders.clear();
        for (var record : fixtures.values()) {
            if (record.holdStrobe) {
                record.holdStrobe = false;
                record.setState(record.state.revised(++revision));
            }
        }
    }

    public void clearHoldStrobes(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) return;
        var it = holdStrobeHolders.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            var holders = entry.getValue();
            if (!holders.remove(sessionId) || !holders.isEmpty()) continue;
            it.remove();
            var record = fixtures.get(entry.getKey());
            if (record != null && record.holdStrobe) {
                record.holdStrobe = false;
                record.setState(record.state.revised(++revision));
            }
        }
    }

    public void updateFollowTargets() {
        if (followLights.isEmpty()) return;
        if (Bukkit.getServer() == null) {
            updateFollowTargets(List.of());
            return;
        }
        var online = Bukkit.getOnlinePlayers();
        var targets = new ArrayList<PlayerTarget>(online.size());
        for (var player : online) {
            var loc = player.getLocation();
            var world = player.getWorld();
            if (world == null) continue;
            targets.add(new PlayerTarget(player.getName(), world.getKey().toString(),
                    loc.getX(), loc.getY(), loc.getZ(), player.getHeight()));
        }
        updateFollowTargets(targets);
    }

    public void updateFollowTargets(Collection<PlayerTarget> onlinePlayers) {
        if (followLights.isEmpty()) return;
        var byName = new HashMap<String, PlayerTarget>(Math.max(4, onlinePlayers.size() * 2));
        for (var player : onlinePlayers) {
            if (player != null && player.name() != null && !player.name().isEmpty()) {
                byName.put(player.name().toLowerCase(Locale.ROOT), player);
            }
        }
        for (var record : followLights) {
            String target = record.currentState().followTarget();
            if (target == null || target.isEmpty()) {
                if (record.followActive || record.followSuppressed) {
                    record.followActive = false;
                    record.followSuppressed = false;
                    record.followRevision = ++revision;
                }
                continue;
            }
            if (!record.loaded) continue;
            var player = byName.get(target.toLowerCase(Locale.ROOT));
            if (player == null || !Objects.equals(player.dimension(), record.dimension)) {
                if (!record.followSuppressed || record.followActive) {
                    record.followSuppressed = true;
                    record.followActive = false;
                    record.followRevision = ++revision;
                }
                continue;
            }
            double[] pivot = emitterPivot(record);
            double vx = player.x() - pivot[0];
            double vy = (player.y() + player.height() * 0.52) - pivot[1];
            double vz = player.z() - pivot[2];
            double dist = Math.sqrt(vx * vx + vy * vy + vz * vz);
            if (!Double.isFinite(dist) || dist > FOLLOW_MAX_RANGE) {
                if (!record.followSuppressed || record.followActive) {
                    record.followSuppressed = true;
                    record.followActive = false;
                    record.followRevision = ++revision;
                }
                continue;
            }
            double[] angles = aimPanTilt(record.facing, vx, vy, vz);
            double pan = angles[0];
            double tilt = angles[1];
            double effLen = Math.clamp(Math.max(record.currentState().length(), dist + 8.0), 1.0, 64.0);
            boolean changed = record.followSuppressed || !record.followActive
                    || Math.abs(wrap180(pan - record.followPan)) > 0.15
                    || Math.abs(tilt - record.followTilt) > 0.15
                    || Math.abs(effLen - record.followLength) > 0.25;
            if (changed) {
                record.followSuppressed = false;
                record.followActive = true;
                record.followPan = pan;
                record.followTilt = tilt;
                record.followLength = effLen;
                record.followRevision = ++revision;
            }
        }
    }

    public static double[] emitterPivot(FixtureRecord record) {
        double py = switch (record.mount == null ? "floor" : record.mount) {
            case "ceiling" -> record.y + (1.0 - FOLLOW_PIVOT_Y);
            case "wall" -> record.y + 0.5;
            default -> record.y + FOLLOW_PIVOT_Y;
        };
        return new double[]{record.x + 0.5, py, record.z + 0.5};
    }

    public static double[] aimPanTilt(String facing, double vx, double vy, double vz) {
        double dist = Math.sqrt(vx * vx + vy * vy + vz * vz);
        double horiz = Math.hypot(vx, vz);
        double tilt = dist > 1e-5 ? Math.clamp(Math.toDegrees(Math.atan2(vy, horiz)), -90.0, 90.0) : 0.0;
        double baseFacingYaw = baseFacingYaw(facing);
        double worldYaw = horiz > 1e-5 ? Math.toDegrees(Math.atan2(vx, -vz)) : baseFacingYaw;
        double pan = wrap180(worldYaw - baseFacingYaw);
        return new double[]{pan, tilt};
    }

    public static double wrap180(double deg) {
        if (!Double.isFinite(deg)) return 0.0;
        double wrapped = ((deg + 180.0) % 360.0 + 360.0) % 360.0 - 180.0;
        return Math.clamp(wrapped, -180.0, 180.0);
    }

    private static double baseFacingYaw(String facing) {
        if (facing == null) return 0.0;
        return switch (facing) {
            case "east" -> 90.0;
            case "south" -> 180.0;
            case "west" -> 270.0;
            default -> 0.0;
        };
    }

    public void showFrame(String stageId, Map<UUID, LightingState> cues, int timeMs) {
        showFrame(stageId, cues, timeMs, false);
    }

    public void showFrame(String stageId, Map<UUID, LightingState> cues, int timeMs, boolean snap) {
        boolean flowChanged = false;
        var cueChanged = new HashSet<UUID>();
        for (var entry : cues.entrySet()) {
            var record = fixtures.get(entry.getKey());
            if (record == null || !stageId.equals(record.stageId) || !emitsLight(record)) continue;
            var next = entry.getValue();
            if (next == null) {
                if (record.showCue != null || record.showOutput != null) {
                    boolean oldFlow = (record.showCue == null ? record.state : record.showCue).effect().flow();
                    flowChanged |= oldFlow != record.state.effect().flow();
                    record.clearShow();
                    record.instantSwitch = true;
                    record.streamSmooth = false;
                    record.setState(record.state.revised(++revision));
                }
                continue;
            }
            if (Objects.equals(next, record.showCue)) continue;
            boolean oldFlow = (record.showCue == null ? record.state : record.showCue).effect().flow();
            flowChanged |= oldFlow != next.effect().flow();
            record.showCue = next;
            cueChanged.add(entry.getKey());
        }
        if (flowChanged) recomputeFlow(true);
        for (var id : cues.keySet()) {
            var record = fixtures.get(id);
            if (record == null || !stageId.equals(record.stageId) || record.showCue == null) continue;
            var cue = record.showCue;
            boolean changed = cueChanged.contains(id) || flowChanged;
            if (record.showOutput != null && !changed && !snap && !ShowLighting.animated(cue)) continue;
            var pos = flowOrder.get(id);
            var next = ShowLighting.frame(cue.normalized(record.type()), timeMs, pos == null ? 0 : pos.slot(), pos == null ? 0 : pos.count());
            boolean nextInstant = snap || cue.effect().instantSwitch() || cue.effect().strobe();
            boolean nextSmooth = !nextInstant;
            if (record.showOutput == null
                    || !record.showOutput.revised(0).equals(next)
                    || record.showInstant != nextInstant
                    || record.showStreamSmooth != nextSmooth) {
                record.showInstant = nextInstant;
                record.showStreamSmooth = nextSmooth;
                record.showOutput = next.revised(++revision);
            }
        }
    }

    public LightingState renderState(FixtureRecord record) {
        var state = record.currentState();
        var controller = controller(record.stageId, record.kind);
        int delay = record.seq * controller.groupDelay();
        int slot = -1, count = 0;
        if (record.showOutput == null && controller.carouselEnabled()) {
            var members = controller.carouselMembers();
            int idx = members.indexOf(record.id);
            if (idx >= 0 && !members.isEmpty()) {
                slot = idx;
                count = members.size();
            }
        }
        var flowPos = flowOrder.get(record.id);
        int fSlot = flowPos == null ? 0 : flowPos.slot();
        int fCount = flowPos == null ? 0 : flowPos.count();
        boolean instant = record.showOutput != null ? record.showInstant : record.instantSwitch;
        boolean smooth = record.showOutput != null ? record.showStreamSmooth : record.streamSmooth;
        var effect = state.effect().withRuntime(record.holdStrobe, delay, slot, count, controller.carouselTicks(), fSlot, fCount, instant, smooth);
        long effRev = Math.max(Math.max(record.state.revision(), state.revision()), record.followRevision);
        if (record.type() == FixtureKind.FOLLOW && !state.followTarget().isEmpty()) {
            if (record.followSuppressed) {
                return state.withFollowRuntime(false, state.pan(), state.tilt(), state.length(), effect, effRev);
            }
            if (record.followActive) {
                return state.withFollowRuntime(state.enabled(), record.followPan, record.followTilt, record.followLength, effect.fixedForward(), effRev);
            }
        }
        return state.withEffect(effect, effRev);
    }

    public FixtureRecord add(FixtureKind kind, String world, int x, int y, int z, String facing, int limit) {
        return add(kind, world, x, y, z, facing, false, "floor", "bottom", limit);
    }

    public FixtureRecord add(FixtureKind kind, String world, int x, int y, int z, String facing,
                             boolean vertical, String mount, String slot, int limit) {
        if (fixtures.size() >= limit) throw new IllegalArgumentException("fixture_limit");
        if (at(world, x, y, z) != null) throw new IllegalArgumentException("occupied");
        var record = createPlacement(kind, world, x, y, z, facing, vertical, mount, slot);
        registerPlacement(record);
        reassignSequences(true);
        recomputeFlow(true);
        syncPlacements();
        return record;
    }

    static FixtureRecord createPlacement(FixtureKind kind, String world, int x, int y, int z, String facing,
                                         boolean vertical, String mount, String slot) {
        var record = new FixtureRecord(UUID.randomUUID(), world, x, y, z, kind, facing);
        record.vertical = vertical && kind.supportsVertical();
        record.mount = (kind.supportsMount() || kind.isHangingSpeaker()) ? FixtureWorld.normalizeMount(mount) : "floor";
        record.slot = kind == FixtureKind.LINE && ("top".equals(slot) || "middle".equals(slot)) ? slot : "bottom";
        return record;
    }

    private void registerPlacement(FixtureRecord record) {
        long now = System.currentTimeMillis();
        record.setState(record.state.withEffect(record.state.effect().restart(now), ++revision));
        if (isSpeaker(record)) {
            record.setSpeaker(record.speakerState().revised(++revision));
        }
        fixtures.put(record.id, record);
        indexPosition(record);
    }

    private void indexPosition(FixtureRecord record) {
        for (var cell : FixtureFootprint.cells(record.kind, record.facing, record.mount)) {
            positions.putIfAbsent(new Position(record.dimension, record.x + cell.x(), record.y + cell.y(), record.z + cell.z()), record);
        }
    }

    public FixtureRecord at(String world, int x, int y, int z) {
        return positions.get(new Position(world, x, y, z));
    }

    public FixtureRecord placement(UUID id) { return fixtures.get(id); }

    public FixtureRecord require(UUID id) {
        var record = fixtures.get(id);
        if (record == null || !emitsLight(record)) throw new IllegalArgumentException("not_found");
        return record;
    }

    public FixtureRecord requireSpeaker(UUID id) {
        var record = fixtures.get(id);
        if (record == null || !isSpeaker(record)) throw new IllegalArgumentException("not_found");
        return record;
    }

    public FixtureRecord requireControllable(UUID id) {
        var record = fixtures.get(id);
        if (record == null || !isControllable(record)) throw new IllegalArgumentException("not_found");
        return record;
    }

    public SpeakerState setSpeaker(UUID id, SpeakerState next) {
        var record = requireSpeaker(id);
        record.setSpeaker(next.revised(++revision));
        return record.speakerState();
    }

    public void setSpeakerBatch(Map<UUID, SpeakerState> updates) {
        if (updates == null || updates.isEmpty()) return;
        for (var entry : updates.entrySet()) {
            var record = requireSpeaker(entry.getKey());
            record.setSpeaker(entry.getValue().revised(++revision));
        }
    }

    public SpeakerState cycleSpeakerChannel(UUID id) {
        var record = requireSpeaker(id);
        var current = record.speakerState();
        record.setSpeaker(current.withChannel(current.channel().next(), ++revision));
        return record.speakerState();
    }

    public SpeakerState toggleSpeakerEnabled(UUID id) {
        var record = requireSpeaker(id);
        var current = record.speakerState();
        record.setSpeaker(current.withEnabled(!current.enabled(), ++revision));
        return record.speakerState();
    }

    public void touchSpeaker(UUID id) {
        var record = fixtures.get(id);
        if (record != null && isSpeaker(record)) {
            record.setSpeaker(record.speakerState().revised(++revision));
        }
    }

    public FixtureRecord findMicStand(UUID id) {
        var record = fixtures.get(id);
        return record != null && isMicStand(record) ? record : null;
    }

    public FixtureRecord requireMicStand(UUID id) {
        var record = findMicStand(id);
        if (record == null) throw new IllegalArgumentException("not_found");
        return record;
    }

    public MicrophoneState setMicStand(UUID id, MicrophoneState next) {
        var record = requireMicStand(id);
        record.setMic(next.revised(++revision));
        if (record.micState().locked() || !record.micState().enabled()) {
            record.activeUserId = null;
            record.activeUserName = "";
        }
        return record.micState();
    }

    public void touchMicStand(UUID id) {
        var record = fixtures.get(id);
        if (record != null && isMicStand(record)) {
            record.setMic(record.micState().revised(++revision));
        }
    }

    public long nextRevision() {
        return ++revision;
    }

    public boolean contains(UUID id) { var f = fixtures.get(id); return f != null && emitsLight(f); }
    public void set(UUID id, LightingState state) {
        var record = require(id);
        boolean flowChanged = record.state.effect().flow() != state.effect().flow();
        record.setState(state.revised(++revision));
        if (flowChanged) recomputeFlow(true);
    }

    public void setBatch(Map<UUID, LightingState> updates) {
        if (updates == null || updates.isEmpty()) return;
        boolean anyFlowChanged = false;
        for (var entry : updates.entrySet()) {
            var record = require(entry.getKey());
            var next = entry.getValue();
            if (record.state.effect().flow() != next.effect().flow()) {
                anyFlowChanged = true;
            }
            record.setState(next.revised(++revision));
        }
        if (anyFlowChanged) recomputeFlow(true);
    }

    public void setGroup(UUID id, String group) {
        var record = requireControllable(id);
        String trimmed = group == null ? "" : group.trim();
        if (trimmed.length() > 32) throw new IllegalArgumentException("invalid");
        if (!Objects.equals(record.group, trimmed)) {
            record.group = trimmed;
            if (emitsLight(record)) recomputeFlow(true);
            else if (isSpeaker(record)) record.setSpeaker(record.speakerState().revised(++revision));
            else if (isMicStand(record)) record.setMic(record.micState().revised(++revision));
        }
    }

    public void setGroupBatch(Collection<UUID> ids, String group) {
        String trimmed = group == null ? "" : group.trim();
        if (trimmed.length() > 32) throw new IllegalArgumentException("invalid");
        var targets = new ArrayList<FixtureRecord>(ids.size());
        for (var id : ids) targets.add(requireControllable(id));
        boolean lightChanged = false;
        for (var record : targets) {
            if (!Objects.equals(record.group, trimmed)) {
                record.group = trimmed;
                if (emitsLight(record)) lightChanged = true;
                else if (isSpeaker(record)) record.setSpeaker(record.speakerState().revised(++revision));
                else if (isMicStand(record)) record.setMic(record.micState().revised(++revision));
            }
        }
        if (lightChanged) recomputeFlow(true);
    }

    public void remove(UUID id) {
        if (fixtures.remove(id) != null) {
            positions.clear();
            fixtures.values().forEach(this::indexPosition);
            holdStrobeHolders.remove(id);
            document.groups.replaceAll(group -> new dev.cloudfl4re.monokit.model.FixtureGroup(
                    group.id(), group.name(), group.fixtures().stream().filter(value -> !value.equals(id)).toList()));
            refreshStageLighting();
            revision++;
            syncPlacements();
        }
    }

    public void touchKind(String kind) {
        String key = normalizeKind(kind);
        for (var record : fixtures.values()) {
            if (record.kind.equals(key)) {
                record.setState(record.state.revised(++revision));
            }
        }
    }

    private void reassignSequences(boolean bumpAffected) {
        var counts = new LinkedHashMap<String, Integer>();
        for (var record : fixtures.values()) {
            if (!emitsLight(record)) continue;
            int prevSeq = record.seq;
            String sid = record.stageId == null ? "" : record.stageId;
            int nextSeq;
            if (sid.isEmpty()) {
                nextSeq = 0;
            } else {
                String seqKey = sid + "\0" + record.kind;
                nextSeq = counts.getOrDefault(seqKey, 0);
                counts.put(seqKey, nextSeq + 1);
            }
            record.seq = nextSeq;
            if (bumpAffected && prevSeq != nextSeq && !sid.isEmpty() && controller(sid, record.kind).groupDelay() > 0) {
                record.setState(record.state.revised(++revision));
            }
        }
    }

    private void pruneControllers() {
        for (var entry : document.stageControllers.entrySet()) {
            String sid = entry.getKey();
            var map = entry.getValue();
            if (map == null) continue;
            for (var kind : LIGHT_KINDS) {
                var current = map.computeIfAbsent(kind, ignored -> ControllerState.defaults());
                var filtered = current.carouselMembers().stream()
                        .filter(id -> {
                            var rec = fixtures.get(id);
                            return rec != null && rec.kind.equals(kind) && sid.equals(rec.stageId);
                        }).toList();
                if (filtered.size() != current.carouselMembers().size()) {
                    map.put(kind, current.withCarousel(current.carouselEnabled(), current.carouselTicks(), filtered));
                }
            }
        }
        for (var kind : LIGHT_KINDS) {
            var current = controller(kind);
            var filtered = current.carouselMembers().stream().filter(fixtures::containsKey).toList();
            if (filtered.size() != current.carouselMembers().size()) {
                document.controllers.put(kind, current.withCarousel(current.carouselEnabled(), current.carouselTicks(), filtered));
            }
        }
    }

    private void recomputeFlow(boolean bumpAffected) {
        var buckets = new LinkedHashMap<String, ArrayList<FixtureRecord>>();
        for (var record : fixtures.values()) {
            if (!emitsLight(record) || !(record.showCue == null ? record.state : record.showCue).effect().flow()) continue;
            String sid = record.stageId == null ? "" : record.stageId;
            if (sid.isEmpty()) continue;
            String group = record.group == null ? "" : record.group;
            String key = sid + "\0" + record.kind + "\0" + record.dimension + "\0" + group;
            buckets.computeIfAbsent(key, ignored -> new ArrayList<>()).add(record);
        }
        var next = new HashMap<UUID, FlowPos>();
        for (var members : buckets.values()) {
            int n = members.size();
            if (n == 1) {
                next.put(members.get(0).id, new FlowPos(0, 1));
                continue;
            }
            double cx = 0, cy = 0, cz = 0;
            int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
            int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
            int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
            for (var r : members) {
                cx += r.x; cy += r.y; cz += r.z;
                if (r.x < minX) minX = r.x; if (r.x > maxX) maxX = r.x;
                if (r.y < minY) minY = r.y; if (r.y > maxY) maxY = r.y;
                if (r.z < minZ) minZ = r.z; if (r.z > maxZ) maxZ = r.z;
            }
            cx /= n; cy /= n; cz /= n;
            double sxx = 0, sxy = 0, sxz = 0, syy = 0, syz = 0, szz = 0;
            for (var r : members) {
                double dx = r.x - cx, dy = r.y - cy, dz = r.z - cz;
                sxx += dx * dx; sxy += dx * dy; sxz += dx * dz;
                syy += dy * dy; syz += dy * dz; szz += dz * dz;
            }
            int spanX = maxX - minX, spanY = maxY - minY, spanZ = maxZ - minZ;
            double ax, ay, az;
            if (spanX >= spanY && spanX >= spanZ) { ax = 1; ay = 0; az = 0; }
            else if (spanZ >= spanY) { ax = 0; ay = 0; az = 1; }
            else { ax = 0; ay = 1; az = 0; }
            for (int iter = 0; iter < 8; iter++) {
                double nx = sxx * ax + sxy * ay + sxz * az;
                double ny = sxy * ax + syy * ay + syz * az;
                double nz = sxz * ax + syz * ay + szz * az;
                double len = Math.sqrt(nx * nx + ny * ny + nz * nz);
                if (len < 1e-9) break;
                ax = nx / len; ay = ny / len; az = nz / len;
            }
            if (Math.abs(ax) >= Math.abs(ay) && Math.abs(ax) >= Math.abs(az)) {
                if (ax < 0) { ax = -ax; ay = -ay; az = -az; }
                if (ax >= 0.82) { ax = 1; ay = 0; az = 0; }
            } else if (Math.abs(az) >= Math.abs(ay)) {
                if (az < 0) { ax = -ax; ay = -ay; az = -az; }
                if (az >= 0.82) { ax = 0; ay = 0; az = 1; }
            } else {
                if (ay < 0) { ax = -ax; ay = -ay; az = -az; }
                if (ay >= 0.82) { ax = 0; ay = 1; az = 0; }
            }
            double[] proj = new double[n];
            double minP = Double.POSITIVE_INFINITY, maxP = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < n; i++) {
                var r = members.get(i);
                double p = r.x * ax + r.y * ay + r.z * az;
                proj[i] = p;
                if (p < minP) minP = p;
                if (p > maxP) maxP = p;
            }
            double totalSpan = maxP - minP;
            if (totalSpan < 1e-4) {
                for (var r : members) next.put(r.id, new FlowPos(0, 1));
                continue;
            }
            double[] sorted = proj.clone();
            java.util.Arrays.sort(sorted);
            var gaps = new ArrayList<Double>();
            double prevUnique = sorted[0];
            for (int i = 1; i < n; i++) {
                double diff = sorted[i] - prevUnique;
                if (diff > 0.25) {
                    gaps.add(diff);
                    prevUnique = sorted[i];
                }
            }
            double step = 1.0;
            if (!gaps.isEmpty()) {
                gaps.sort(Double::compareTo);
                step = Math.max(0.5, gaps.get(gaps.size() / 2));
            }
            int count = Math.clamp((int) Math.round(totalSpan / step) + 1, 2, 2047);
            double normStep = totalSpan / (count - 1);
            for (int i = 0; i < n; i++) {
                int slot = Math.clamp((int) Math.round((proj[i] - minP) / normStep), 0, count - 1);
                next.put(members.get(i).id, new FlowPos(slot, count));
            }
        }
        if (bumpAffected) {
            for (var record : fixtures.values()) {
                if (!emitsLight(record)) continue;
                var prev = flowOrder.get(record.id);
                var cur = next.get(record.id);
                if (!Objects.equals(prev, cur)) {
                    record.setState(record.state.revised(++revision));
                }
            }
        }
        flowOrder.clear();
        flowOrder.putAll(next);
    }

    public static String normalizeKind(String kind) {
        if (kind == null) throw new IllegalArgumentException("invalid");
        String key = kind.trim().toLowerCase(Locale.ROOT);
        if (!LIGHT_KINDS.contains(key)) throw new IllegalArgumentException("invalid");
        return key;
    }

    public long revision() { return revision; }
    private void syncPlacements() {
        document.fixtures = List.copyOf(fixtures.values());
        var lightList = new ArrayList<FixtureRecord>();
        var followList = new ArrayList<FixtureRecord>();
        var speakerList = new ArrayList<FixtureRecord>();
        var standList = new ArrayList<FixtureRecord>();
        var devices = new ArrayList<FixtureRecord>();
        for (var record : document.fixtures) {
            var kind = record.type();
            if (!kind.isControllable()) continue;
            devices.add(record);
            if (kind.emitsLight()) lightList.add(record);
            if (kind == FixtureKind.FOLLOW) followList.add(record);
            if (kind.isSpeaker()) speakerList.add(record);
            if (kind.isMicStand()) standList.add(record);
        }
        lights = List.copyOf(lightList);
        followLights = List.copyOf(followList);
        speakers = List.copyOf(speakerList);
        micStands = List.copyOf(standList);
        controllable = List.copyOf(devices);
    }
    private record Position(String dimension, int x, int y, int z) {}
    public enum BindStatus { BOUND, TRANSFERRED, ALREADY_BOUND }
    public record BindOutcome(BindStatus status, String previousStageId) {}
    public record AreaBindOutcome(int bound, int transferred, int alreadyBound) {
        public int changed() { return bound + transferred; }
    }
    private record FlowPos(int slot, int count) {}
    public record PlayerTarget(String name, String dimension, double x, double y, double z, double height) {}
}

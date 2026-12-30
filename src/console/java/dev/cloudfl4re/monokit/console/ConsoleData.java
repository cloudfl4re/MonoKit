package dev.cloudfl4re.monokit.console;

import static dev.cloudfl4re.monokit.console.ConsoleJson.*;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class ConsoleData {
    static final String[] KINDS = {"profile", "laser", "q7", "line", "follow", "speaker", "mic"};
    static final String[] NAMES = {"聚光灯", "激光", "Q7 方灯", "Line 条灯", "跟随灯", "音响", "麦克风"};

    record Fixture(String id, String name, String stageId, String kind, String group, String dimension,
                   double x, double y, double z, String mount, boolean vertical,
                   boolean followSuppressed, JsonObject lighting, JsonObject speaker, JsonObject microphone) {
        Fixture(JsonObject raw) {
            this(str(raw, "id"), str(raw, "name"), str(raw, "stageId"), str(raw, "kind"),
                    str(raw, "group"), str(raw, "dimension"), num(raw, "x", 0), num(raw, "y", 0), num(raw, "z", 0),
                    str(raw, "mount", "floor"), bool(raw, "vertical"), bool(raw, "followSuppressed"),
                    child(raw, "state"), child(raw, "speaker"), child(raw, "microphone"));
        }

        String tabKind() {
            return switch (kind) {
                case "speaker", "short_speaker", "long_speaker", "stack_speaker", "sub_speaker" -> "speaker";
                case "mic_stand", "handheld_mic" -> "mic";
                default -> kind;
            };
        }

        Object layout() {
            return List.of(id, name, stageId, kind, group, x, y, z, mount, vertical,
                    str(speaker, "videoTarget"), str(speaker, "channel"), str(microphone, "activeUserName"),
                    bool(microphone, "locked"), bool(microphone, "earMonitor"));
        }

        JsonObject effect() { return child(lighting, "effect"); }
    }

    record Stage(String id, String name, int fixtures) {}
    record Preset(String id, String name, String stageId) {}
    record Show(String id, String name, String stageId, int durationMs, String status) {
        boolean active() { return !"stopped".equals(status); }
    }
    record Player(String id, String dimension, double x, double y, double z) {}
    record Nearby(String id, double distance) {}

    private final Map<String, Long> versions = new HashMap<>();
    private Map<String, Fixture> byId = Map.of();
    private Map<String, List<Fixture>> byStage = Map.of();
    private Map<String, List<Preset>> presetsByStage = Map.of();
    private Map<String, List<Show>> showsByStage = Map.of();
    private final Map<Show, Integer> positions = new HashMap<>();
    private List<Stage> stages = List.of();
    private List<Player> players = List.of();
    private List<Object> fixtureLayout = List.of();
    private JsonObject controllers = new JsonObject();
    private long version;
    private int protocolVersion = 1;
    private int online;

    boolean update(ConsoleViewSnapshot snapshot) {
        if (version == snapshot.version()) return false;
        version = snapshot.version();
        protocolVersion = snapshot.protocolVersion();
        boolean layoutChanged = false;
        if (changed(snapshot, "stages")) {
            var latest = objects(snapshot.section("stages")).stream()
                    .map(s -> new Stage(str(s, "id"), str(s, "name"), (int) num(s, "fixtures", 0))).toList();
            layoutChanged = !latest.equals(stages);
            stages = latest;
        }
        if (changed(snapshot, "fixtures")) {
            var fixtures = objects(snapshot.section("fixtures")).stream().map(Fixture::new).toList();
            var indexed = new HashMap<String, Fixture>();
            var grouped = new HashMap<String, List<Fixture>>();
            for (var fixture : fixtures) {
                indexed.put(fixture.id(), fixture);
                grouped.computeIfAbsent(fixture.stageId(), ignored -> new ArrayList<>()).add(fixture);
            }
            byId = indexed;
            byStage = grouped;
            var latest = fixtures.stream().map(Fixture::layout).toList();
            layoutChanged |= !latest.equals(fixtureLayout);
            fixtureLayout = latest;
        }
        if (changed(snapshot, "scenes")) {
            var grouped = new HashMap<String, List<Preset>>();
            for (var scene : objects(snapshot.section("scenes"))) {
                var preset = new Preset(str(scene, "id"), str(scene, "name"), str(scene, "stageId"));
                grouped.computeIfAbsent(preset.stageId(), ignored -> new ArrayList<>()).add(preset);
            }
            layoutChanged |= !grouped.equals(presetsByStage);
            presetsByStage = grouped;
        }
        if (changed(snapshot, "shows")) {
            var grouped = new HashMap<String, List<Show>>();
            positions.clear();
            for (var item : objects(snapshot.section("shows"))) {
                var show = new Show(str(item, "id"), str(item, "name"), str(item, "stageId"),
                        (int) num(item, "durationMs", 0), str(item, "status", "stopped"));
                grouped.computeIfAbsent(show.stageId(), ignored -> new ArrayList<>()).add(show);
                positions.put(show, (int) num(item, "timeMs", 0));
            }
            layoutChanged |= !grouped.equals(showsByStage);
            showsByStage = grouped;
        }
        if (changed(snapshot, "players")) {
            players = objects(snapshot.section("players")).stream()
                    .map(p -> new Player(str(p, "id"), str(p, "dimension"), num(p, "x", Double.NaN),
                            num(p, "y", Double.NaN), num(p, "z", Double.NaN)))
                    .filter(p -> !p.id().isEmpty())
                    .sorted(Comparator.comparing(Player::id, String.CASE_INSENSITIVE_ORDER).thenComparing(Player::id)).toList();
        }
        if (changed(snapshot, "stageControllers")) controllers = objectValue(snapshot.section("stageControllers"));
        if (changed(snapshot, "clients")) {
            online = (int) objects(snapshot.section("clients")).stream().filter(c -> bool(c, "connected")).count();
        }
        return layoutChanged;
    }

    private boolean changed(ConsoleViewSnapshot snapshot, String name) {
        long latest = snapshot.sectionVersion(name);
        return !Long.valueOf(latest).equals(versions.put(name, latest));
    }

    Fixture fixture(String id) { return byId.get(id); }
    List<Stage> stages() { return stages; }
    Stage stage(String id) { return stages.stream().filter(s -> s.id().equals(id)).findFirst().orElse(null); }
    List<Fixture> fixtures(String stage) { return stage.isEmpty() ? List.of() : byStage.getOrDefault(stage, List.of()); }
    List<Fixture> fixtures(String stage, String kind) {
        return fixtures(stage).stream().filter(f -> f.tabKind().equals(kind)).toList();
    }
    List<Preset> presets(String stage) { return stage.isEmpty() ? List.of() : presetsByStage.getOrDefault(stage, List.of()); }
    List<Show> shows(String stage) { return showsByStage.getOrDefault(stage, List.of()); }
    int position(Show show) { return positions.getOrDefault(show, 0); }
    List<Player> players() { return players; }
    int protocolVersion() { return protocolVersion; }
    int online() { return online; }
    JsonObject controller(String stage, String kind) { return child(child(controllers, stage), kind); }

    List<Nearby> nearby(List<String> ids) {
        var fixtures = ids.stream().map(byId::get).filter(java.util.Objects::nonNull).toList();
        if (fixtures.isEmpty()) return List.of();
        var results = new ArrayList<Nearby>();
        for (var player : players) {
            if (!Double.isFinite(player.x()) || !Double.isFinite(player.y()) || !Double.isFinite(player.z())) {
                if (fixtures.stream().anyMatch(f -> player.dimension().isEmpty() || player.dimension().equals(f.dimension()))) {
                    results.add(new Nearby(player.id(), Double.NaN));
                }
                continue;
            }
            double distance = Double.POSITIVE_INFINITY;
            for (var f : fixtures) {
                if (!player.dimension().equals(f.dimension())) continue;
                double pivot = switch (f.mount()) { case "ceiling" -> .4722; case "wall" -> .5; default -> .5278; };
                double dx = player.x() - (f.x() + .5);
                double dy = player.y() + .936 - (f.y() + pivot);
                double dz = player.z() - (f.z() + .5);
                double squared = dx * dx + dy * dy + dz * dz;
                if (squared < distance) distance = squared;
            }
            if (distance <= 64 * 64) results.add(new Nearby(player.id(), Math.sqrt(distance)));
        }
        return results;
    }
}

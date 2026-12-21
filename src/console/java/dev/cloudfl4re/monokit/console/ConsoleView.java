package dev.cloudfl4re.monokit.console;

import static dev.cloudfl4re.monokit.console.ConsoleData.*;
import static dev.cloudfl4re.monokit.console.ConsoleJson.*;

import arc.ApplicationListener;
import arc.Core;
import arc.scene.Scene;
import com.github.squi2rel.arc.backend.minecraft.ArcRuntime;
import com.github.squi2rel.arcworld.WorldUI;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class ConsoleView implements ApplicationListener {
    static final class Selection {
        final Set<String> selected = new LinkedHashSet<>();
        final Set<String> collapsed = new LinkedHashSet<>();
        String focus = "";
        float scroll, followScroll;
    }

    final ConsoleHost.HostBridge host;
    final ConsoleConnection connection;
    final ConsoleData data = new ConsoleData();
    final ConsoleActions actions;
    final ConsolePlacement placement;
    final Scene scene;
    final ConsolePanel panel;
    final Map<String, Selection> tabs = new LinkedHashMap<>();
    String kind, stageId = "", address = "", authKey = "", stageName = "", sceneName = "";
    int scenePage;
    boolean connectionPage, reduced;
    boolean manualFollow;
    List<Nearby> nearby = List.of();
    String followTarget = "";
    boolean followMixed, followSuppressed;
    private boolean rebuild = true, disposed, listening;
    private long snapshotVersion = -1, fixtureVersion = -1, playerVersion = -1;
    private long lastHostVersion = -1, nextStatusAt, noticeUntil, manualUntil, rhythmUntil;
    private int statusVersion = -1;
    private String status = "", rhythmOverride = "", notice = "";
    private boolean noticeError;

    ConsoleView(ConsoleConnection connection, ConsoleHost.HostBridge host) {
        this.connection = connection;
        this.host = host;
        for (String tab : KINDS) tabs.put(tab, new Selection());
        tabs.put("show", new Selection());
        kind = KINDS[Math.floorMod(host.instanceNum() - 1, KINDS.length)];
        scene = WorldUI.backend().createScene(ConsolePlacement.WIDTH, ConsolePlacement.HEIGHT);
        actions = new ConsoleActions(connection, host.id(), this::notice);
        panel = new ConsolePanel(this);
        placement = new ConsolePlacement(this, scene, panel.root, panel.grip);
    }

    void open(boolean placeInFront) {
        ArcRuntime.withScene(scene, panel::buildChrome);
        authKey = connection.authKey();
        String initial = host.pullRemoteState();
        var pose = initial.isEmpty() ? null : parse(initial);
        if (pose != null) applySharedView(pose);
        if (!host.isRemote() && stageId.isEmpty()) stageId = host.rememberedStageId();
        String mode = host.initialHost();
        if (!host.isRemote() && mode.equals("world") && pose == null && WorldUI.playerPose() == null) mode = "screen";
        placement.mount(mode, pose, placeInFront, pose != null || host.isRemote());
        Core.app.addListener(this);
        listening = true;
        if (!host.isRemote()) connect(false);
    }

    void show() {
        if (disposed || placement.visible) return;
        placement.mount(placement.mode, null, false, false);
        connect(false);
    }

    void hide() {
        if (disposed || !placement.visible) return;
        panel.saveUi();
        actions.release();
        actions.flush();
        placement.hide();
    }

    void toggle() { if (placement.visible) hide(); else show(); }
    void republish() { if (!disposed) placement.republish(); }

    void applySharedUpdate() {
        if (disposed) return;
        String raw = host.pullRemoteState();
        if (!raw.isEmpty()) placement.apply(parse(raw));
    }

    void mountSharedWorld() {
        if (disposed) return;
        String raw = host.pullRemoteState();
        if (raw.isEmpty()) return;
        var pose = parse(raw);
        applySharedView(pose);
        placement.mount("world", pose, false, true);
    }

    void connect(boolean force) {
        if (host.isRemote()) return;
        String state = connection.status();
        if (!force && List.of("connected", "connecting", "authenticating").contains(state)) return;
        String key = authKey.isBlank() ? connection.authKey() : authKey;
        if (key.isBlank()) {
            if (force) { notice("请先输入访问密钥", true); showConnection(true); }
            return;
        }
        connection.connect(address.isBlank() ? connection.endpoint() : address, key);
    }

    @Override
    public void update() {
        if (disposed) return;
        long now = System.currentTimeMillis();
        actions.tick(now, stage -> { if (stageId.isEmpty()) bindStage(stage); }, () -> {
            rhythmOverride = "";
            if (manualUntil > 0) { manualUntil = 0; rebuild = true; }
        });
        if (!placement.visible) return;
        boolean refresh = false;
        int statusRevision = connection.statusVersion();
        if (statusRevision != statusVersion) {
            statusVersion = statusRevision;
            String next = connection.status();
            if (!next.equals(status)) {
                if (status.equals("connected") && !next.equals("connected")) {
                    actions.clear();
                    rhythmOverride = "";
                    manualUntil = 0;
                    notice("连接已断开", true);
                }
                if (next.equals("auth_failed")) notice("访问密钥错误，请核对后重新连接", true);
                if (next.equals("connect_failed")) notice("连接失败，检查服务端是否已启动", true);
                if (next.equals("connected") && !status.isEmpty() && !stageId.isEmpty()) connectionPage = false;
                status = next;
                rebuild = true;
            }
            if (!connection.authKey().isBlank() && !panel.editingAuthKey()) authKey = connection.authKey();
            refresh = true;
        }
        var snapshot = connection.uiSnapshot();
        if (snapshot.version() != snapshotVersion) {
            snapshotVersion = snapshot.version();
            long nextFixtures = snapshot.sectionVersion("fixtures"), nextPlayers = snapshot.sectionVersion("players");
            boolean fixturesChanged = nextFixtures != fixtureVersion;
            rebuild |= data.update(snapshot);
            if (!stageId.isEmpty() && data.protocolVersion() >= 3 && data.stage(stageId) == null) bindStage("");
            if (fixturesChanged) pruneSelection();
            if (fixturesChanged || nextPlayers != playerVersion) updateFollow();
            fixtureVersion = nextFixtures;
            playerVersion = nextPlayers;
            refresh = true;
        }
        if (manualUntil > 0 && now >= manualUntil) {
            manualUntil = 0;
            if (manualFollow && (!followTarget.isEmpty() || followMixed)) { manualFollow = false; rebuild = true; }
        }
        if (!rhythmOverride.isEmpty() && now >= rhythmUntil) { rhythmOverride = ""; rebuild = true; }
        if (lastHostVersion != host.layoutVersion()) { lastHostVersion = host.layoutVersion(); refreshChrome(); }
        if (now >= nextStatusAt) {
            nextStatusAt = now + 500;
            panel.refreshPeriodic();
            refreshChrome();
        }
        if (rebuild && (!actions.holding() || connectionPage || !canEditStage())) {
            rebuild = false;
            panel.saveUi();
            ArcRuntime.withScene(scene, panel::buildBody);
            placement.publishView();
            refresh = true;
        }
        if (refresh) panel.refreshBody();
        panel.updateScroll();
        placement.tick(now);
    }

    void requestRebuild() { rebuild = true; }
    void refreshChrome() { panel.refreshChrome(); }

    void notice(String text, boolean error) {
        notice = text;
        noticeError = error;
        noticeUntil = System.currentTimeMillis() + 5500;
        panel.notice(text, error ? ConsoleWidgets.OFF : ConsoleWidgets.INK);
    }

    String footer() {
        if (System.currentTimeMillis() < noticeUntil) return notice;
        var stage = data.stage(stageId);
        return (stage == null ? "未绑定舞台" : stage.name() + " · 灯具 " + data.fixtures(stageId).size()) + " · 在线 " + data.online();
    }

    int footerInk() {
        return System.currentTimeMillis() >= noticeUntil ? ConsoleWidgets.MUTED : noticeError ? ConsoleWidgets.OFF : ConsoleWidgets.INK;
    }

    boolean connected() { return "connected".equals(connection.status()); }
    boolean canEditStage() { return connected() && data.stage(stageId) != null; }
    boolean canEdit() { return canEditStage() && fixture() != null; }
    Selection selection() { return tabs.get(kind); }

    List<String> ids() {
        var selection = selection();
        if (stageId.isEmpty()) return List.of();
        if (!selection.selected.isEmpty()) return List.copyOf(selection.selected);
        return selection.focus.isEmpty() ? List.of() : List.of(selection.focus);
    }

    Fixture fixture() {
        var selection = selection();
        String id = selection.selected.isEmpty() ? selection.focus : selection.selected.iterator().next();
        return data.fixture(id);
    }

    private void pruneSelection() {
        for (var entry : tabs.entrySet()) {
            var selection = entry.getValue();
            if (selection.selected.removeIf(id -> !selectable(id, entry.getKey()))) rebuild = true;
            if (!selection.focus.isEmpty() && !selectable(selection.focus, entry.getKey())) { selection.focus = ""; rebuild = true; }
        }
    }

    private boolean selectable(String id, String tab) {
        var f = data.fixture(id);
        return f != null && f.stageId().equals(stageId) && f.tabKind().equals(tab);
    }

    void selectionChanged() {
        actions.release();
        actions.flush();
        manualUntil = 0;
        rhythmOverride = "";
        updateFollow();
        rebuild = true;
    }

    void switchKind(String next) {
        if (kind.equals(next) && !connectionPage) return;
        panel.saveUi();
        actions.release();
        actions.flush();
        kind = next;
        connectionPage = false;
        selectionChanged();
    }

    void bindStage(String stage) {
        if (stageId.equals(stage)) return;
        actions.release();
        actions.flush();
        stageId = stage;
        scenePage = 0;
        for (var selection : tabs.values()) { selection.selected.clear(); selection.focus = ""; }
        host.recordStageId(stage);
        selectionChanged();
    }

    void showConnection(boolean value) {
        if (connectionPage == value) return;
        actions.release();
        panel.saveUi();
        connectionPage = value;
        rebuild = true;
    }

    void updateFollow() {
        if (!kind.equals("follow")) return;
        String target = "";
        boolean first = true, mixed = false, suppressed = false;
        var ids = ids();
        for (String id : ids) {
            var fixture = data.fixture(id);
            if (fixture == null) continue;
            String name = str(fixture.lighting(), "followTarget");
            if (first) { target = name; first = false; }
            else mixed |= !target.equalsIgnoreCase(name);
            suppressed |= fixture.followSuppressed();
        }
        boolean oldHasTarget = !followTarget.isEmpty() || followMixed;
        followTarget = target;
        followMixed = mixed;
        followSuppressed = suppressed;
        boolean hasTarget = !target.isEmpty() || mixed;
        if (manualFollow && manualUntil == 0 && hasTarget) { manualFollow = false; rebuild = true; }
        if (!manualFollow) {
            var latest = data.nearby(ids);
            if (nearby.isEmpty() && latest.isEmpty()) rebuild |= oldHasTarget != hasTarget;
            else rebuild |= !latest.stream().map(Nearby::id).toList().equals(nearby.stream().map(Nearby::id).toList());
            nearby = latest;
        }
    }

    void setManualFollow(boolean manual) {
        manualFollow = manual;
        manualUntil = manual ? System.currentTimeMillis() + 1200 : 0;
        if (manual) patch("fixture.patch", object("followTarget", ""), true);
        updateFollow();
        rebuild = true;
    }

    String rhythm() {
        var f = fixture();
        if (f == null) return "STEADY";
        var effect = f.effect();
        String current = bool(effect, "strobe") ? "STROBE" : bool(effect, "flow") ? "FLOW" : bool(effect, "breathe") ? "BREATHE" : "STEADY";
        if (current.equals(rhythmOverride)) rhythmOverride = "";
        return rhythmOverride.isEmpty() ? current : rhythmOverride;
    }

    void rhythm(String value) {
        rhythmOverride = value;
        rhythmUntil = System.currentTimeMillis() + 800;
        patch("fixture.patch", object("effect", object("strobe", value.equals("STROBE"), "breathe", value.equals("BREATHE"), "flow", value.equals("FLOW"))), true);
        panel.refreshBody();
    }

    void patch(String op, JsonObject values, boolean immediate) {
        if (!canEdit()) return;
        if (data.protocolVersion() < 3) { notice("服务端插件版本过旧，请更新插件并重启", true); return; }
        actions.patch(op, stageId, ids(), values, immediate);
    }

    void applySharedView(JsonObject payload) {
        String stage = str(payload, "stageId", stageId);
        if (!stage.equals(stageId)) bindStage(stage);
        String next = str(payload, "kind");
        if (tabs.containsKey(next) && !kind.equals(next)) {
            panel.saveUi();
            actions.release();
            actions.flush();
            kind = next;
            rebuild = true;
        }
        boolean nextPage = bool(payload, "showConnection", connectionPage);
        if (nextPage != connectionPage) showConnection(nextPage);
        int page = Math.max(0, (int) num(payload, "scenePage", scenePage));
        if (page != scenePage) { scenePage = page; rebuild = true; }
        var selection = selection();
        if (payload.has("collapsed")) {
            var collapsed = new LinkedHashSet<>(strings(payload.get("collapsed")));
            if (!selection.collapsed.equals(collapsed)) {
                selection.collapsed.clear();
                selection.collapsed.addAll(collapsed);
                rebuild = true;
            }
        }
        String focus = str(payload, "focusedId", selection.focus);
        var selected = payload.has("selected") ? new LinkedHashSet<>(strings(payload.get("selected"))) : selection.selected;
        if (!List.copyOf(selected).equals(List.copyOf(selection.selected)) || !focus.equals(selection.focus)) {
            if (selected != selection.selected) { selection.selected.clear(); selection.selected.addAll(selected); }
            selection.focus = focus;
            if (data.protocolVersion() >= 3) pruneSelection();
            selectionChanged();
        } else if (rebuild) updateFollow();
    }

    JsonObject sharedView() {
        var selection = selection();
        return object("kind", kind, "stageId", stageId, "showConnection", connectionPage, "scenePage", scenePage,
                "focusedId", selection.focus, "selected", new ArrayList<>(selection.selected),
                "collapsed", selection.collapsed.stream().sorted().toList());
    }

    @Override
    public void dispose() {
        if (disposed) return;
        hide();
        disposed = true;
        actions.clear();
        if (listening) Core.app.removeListener(this);
        panel.dispose();
        ArcRuntime.disposeScene(scene);
    }
}

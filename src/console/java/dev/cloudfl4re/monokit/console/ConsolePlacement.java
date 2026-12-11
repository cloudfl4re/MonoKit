package dev.cloudfl4re.monokit.console;

import static dev.cloudfl4re.monokit.console.ConsoleJson.*;

import arc.Core;
import arc.scene.Element;
import arc.scene.Scene;
import arc.scene.event.Touchable;
import arc.util.Disposable;
import com.github.squi2rel.arc.runtime.ArcClientRuntime;
import com.github.squi2rel.arcworld.PanelDragHandle;
import com.github.squi2rel.arcworld.WorldPanel;
import com.github.squi2rel.arcworld.WorldUI;
import com.google.gson.JsonObject;

final class ConsolePlacement {
    static final int WIDTH = 1320, HEIGHT = 840;
    private static final float PANEL_WIDTH = 3.4f;
    private static final float PANEL_HEIGHT = PANEL_WIDTH * HEIGHT / WIDTH;

    private final ConsoleView view;
    private final ConsoleHost.HostBridge host;
    private final Scene scene;
    private final Scene screen = ArcClientRuntime.scene();
    private final Element root;
    private final Element grip;
    private WorldPanel world;
    private PanelDragHandle handle;
    private Disposable input;
    private String lastPose = "", lastView = "", publishedId = "";
    private long adjustedAt, savedAt, lastCheck, lastPush;
    private boolean dragging;
    private float opening = 1, lastAlpha = -1, lastWidth = -1, lastHeight = -1;
    String mode;
    boolean visible, locked;

    ConsolePlacement(ConsoleView view, Scene scene, Element root, Element grip) {
        this.view = view;
        this.host = view.host;
        this.scene = scene;
        this.root = root;
        this.grip = grip;
        mode = host.initialHost();
    }

    void mount(String mode, JsonObject pose, boolean ignoreRemembered, boolean fromServer) {
        boolean remembered = false;
        if (pose == null && !host.isRemote() && mode.equals("world") && !ignoreRemembered) {
            String pending = host.pullPendingWorldState();
            if (!pending.isEmpty()) {
                pose = parse(pending);
                apply(pose);
                fromServer = true;
            } else {
                String saved = host.rememberedPoseJson();
                if (!saved.isEmpty()) { pose = parse(saved); remembered = true; }
            }
        }
        var player = mode.equals("world") && pose == null ? WorldUI.playerPose() : null;
        if (mode.equals("world") && pose == null && player == null) {
            view.notice("进入世界后可放置世界控台", true);
            return;
        }
        if (mode.equals("screen")) {
            unpublish();
            host.beforeScreenMount(host.id());
        }
        detach();
        this.mode = mode;
        visible = true;
        opening = view.reduced || host.isRemote() || pose != null ? 1 : 0;
        lastWidth = lastHeight = lastAlpha = -1;
        dragging = false;
        if (mode.equals("screen")) {
            screen.root.addChild(root);
            input = ArcClientRuntime.captureInput(root);
            grip.touchable = Touchable.disabled;
        } else {
            scene.root.addChild(root);
            root.setScale(1);
            root.setPosition(0, 0);
            world = WorldUI.attach(scene).renderMode(WorldPanel.RenderMode.DIRECT)
                    .renderStage(WorldPanel.RenderStage.AFTER_WORLD).vrInputMode(WorldPanel.VrInputMode.AUTO)
                    .anchor(WorldPanel.AnchorMode.ABSOLUTE);
            world.twoSided = true;
            world.interactive = true;
            world.depthTest = true;
            if (pose != null) {
                readMetadata(pose);
                applyPose(pose);
            } else {
                world.size(PANEL_WIDTH, PANEL_HEIGHT);
                int slot = ignoreRemembered ? 0 : host.worldSlot(host.id());
                do {
                    double side = (slot % 2 == 0 ? -1 : 1) * Math.ceil(slot / 2.0) * 3.6;
                    place(player, side);
                    slot++;
                } while (ignoreRemembered && host.isWorldPositionOccupied(world));
            }
            applyLock();
        }
        host.syncState(host.id(), mode, true);
        if (world != null) {
            if (fromServer || host.isRemote() || remembered && host.hasServerSlot()) markCurrent();
            else publishPose(true, true);
        }
        view.refreshChrome();
    }

    boolean isAt(WorldPanel panel) {
        return world != null && world.position.distanceSquared(panel.position) < 0.04;
    }

    private void place(WorldUI.PlayerPose player, double side) {
        double angle = Math.toRadians(player.yaw());
        double x = player.x() - Math.sin(angle) * 2.6 - Math.cos(angle) * side;
        double z = player.z() + Math.cos(angle) * 2.6 - Math.sin(angle) * side;
        host.setPanelPosition(world, x, player.y() - .10, z);
        world.rotation(180 - player.yaw(), 0, 0);
    }

    private void readMetadata(JsonObject data) {
        locked = bool(data, "locked", locked);
        adjustedAt = (long) num(data, "adjustedAt", adjustedAt);
        savedAt = (long) num(data, "savedAt", savedAt);
    }

    private void applyPose(JsonObject pose) {
        if (!pose.has("x") || !pose.has("y") || !pose.has("z")) return;
        host.applyPanelPose(world, num(pose, "x", 0), num(pose, "y", 0), num(pose, "z", 0),
                (float) num(pose, "qx", 0), (float) num(pose, "qy", 0), (float) num(pose, "qz", 0),
                (float) num(pose, "qw", 1), (float) num(pose, "width", PANEL_WIDTH),
                (float) num(pose, "height", PANEL_HEIGHT));
    }

    void apply(JsonObject data) {
        view.applySharedView(data);
        readMetadata(data);
        if (world != null && (handle == null || !handle.dragging())) applyPose(data);
        applyLock();
        markCurrent();
        view.refreshChrome();
    }

    void toggleLock() {
        locked = !locked;
        applyLock();
        publishPose(true, true);
        view.refreshChrome();
        view.notice(locked ? "已锁定位置" : "已解锁位置", false);
    }

    private void applyLock() {
        if (world != null && !locked) {
            grip.touchable = Touchable.enabled;
            if (handle == null) handle = world.dragHandle(grip, WorldPanel.DragMode.SPHERE);
        } else {
            grip.touchable = Touchable.disabled;
            if (handle != null) { handle.cancel(); handle.close(); handle = null; }
        }
    }

    void recenter() {
        if (locked) { view.notice("已锁定位置，先点击右上角解锁", true); return; }
        var player = WorldUI.playerPose();
        if (player == null) { view.notice("进入世界后可放置世界控台", true); return; }
        if (world == null) mount("world", null, true, false);
        else { place(player, 0); publishPose(true, true); }
    }

    private JsonObject pose() {
        return world == null ? new JsonObject() : parse(host.readPanelPoseJson(world, locked));
    }

    private String publicationId() {
        String id = host.sharedId();
        return id.isEmpty() ? "slot:" + host.instanceNum() : id;
    }

    private void markCurrent() {
        lastPose = pose().toString();
        lastView = view.sharedView().toString();
    }

    void publishView() {
        if (world == null || !host.sharedEnabled()) return;
        var payload = view.sharedView();
        String key = payload.toString();
        if (key.equals(lastView)) return;
        payload.addProperty("id", publicationId());
        payload.addProperty("updatedByName", host.playerName());
        if (host.recordView(payload.toString())) lastView = key;
    }

    private void publishPose(boolean force, boolean persist) {
        if (world == null) return;
        var pose = pose();
        if (pose.size() == 0) return;
        String key = pose.toString();
        long now = System.currentTimeMillis();
        if (!force && (key.equals(lastPose) || now - lastPush < 100)) return;
        if (!key.equals(lastPose) || adjustedAt == 0) adjustedAt = savedAt = now;
        var payload = view.sharedView();
        String viewKey = payload.toString();
        pose.entrySet().forEach(e -> payload.add(e.getKey(), e.getValue()));
        payload.addProperty("id", publicationId());
        payload.addProperty("slot", host.instanceNum());
        payload.addProperty("ownerName", host.isRemote() ? host.ownerName() : host.playerName());
        payload.addProperty("updatedByName", host.playerName());
        payload.addProperty("adjustedAt", adjustedAt);
        payload.addProperty("savedAt", savedAt);
        lastPush = now;
        if (host.recordPose(payload.toString(), persist)) {
            lastPose = key;
            lastView = viewKey;
            publishedId = host.sharedId();
        }
    }

    void republish() {
        if (host.isRemote()) return;
        lastPose = lastView = "";
        publishPose(true, true);
    }

    void tick(long now) {
        if (!visible) return;
        if (opening < 1) opening = view.reduced ? 1 : Math.min(1, opening + Math.min(.05f, Core.graphics.getDeltaTime()) / .16f);
        float alpha = view.reduced ? 1 : (float) (1 - Math.pow(1 - opening, 3));
        if (alpha != lastAlpha) { root.color.a = alpha; lastAlpha = alpha; lastWidth = -1; }
        if (mode.equals("screen")) {
            float w = screen.getWidth(), h = screen.getHeight();
            if (w != lastWidth || h != lastHeight) {
                lastWidth = w;
                lastHeight = h;
                float scale = Math.clamp(Math.min((w - 20) / WIDTH, (h - 20) / HEIGHT), .05f, 1.4f);
                root.setScale(scale);
                root.setPosition((w - WIDTH * scale) / 2, (h - HEIGHT * scale) / 2 - (1 - alpha) * 6);
            }
        } else if (world != null && !locked) {
            boolean activeDrag = handle != null && handle.dragging();
            boolean ended = dragging && !activeDrag;
            dragging = activeDrag;
            if (ended || now - lastCheck >= (activeDrag ? 80 : 200)) {
                lastCheck = now;
                publishPose(ended, ended);
            }
        }
    }

    private void unpublish() {
        if (!host.isRemote() && !publishedId.isEmpty() && !publishedId.startsWith("slot:")) {
            host.unpublishTemporary(publishedId);
            publishedId = lastPose = lastView = "";
        }
    }

    void hide() {
        unpublish();
        detach();
        visible = false;
        host.syncState(host.id(), mode, false);
    }

    private void detach() {
        if (input != null) { input.dispose(); input = null; }
        if (handle != null) { handle.close(); handle = null; }
        if (root.getScene() != null) root.getScene().unfocus(root);
        root.remove();
        if (world != null) { world.close(); world = null; }
    }
}

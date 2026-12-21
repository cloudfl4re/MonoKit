package dev.cloudfl4re.monokit.console;

import static dev.cloudfl4re.monokit.console.ConsoleJson.*;
import static dev.cloudfl4re.monokit.console.ConsoleWidgets.*;

import arc.input.KeyCode;
import arc.scene.Group;
import arc.scene.event.InputEvent;
import arc.scene.event.InputListener;
import arc.scene.event.Touchable;
import arc.util.Align;
import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.DoubleFunction;

final class ConsoleLightingPanel {
    private static final String PATCH = "fixture.patch";
    private static final DoubleFunction<String> DISTANCE = f(1, " 格");
    private static final String[] RHYTHM_LABELS = {"常亮", "呼吸", "流动", "频闪"};
    private static final String[] RHYTHM_VALUES = {"STEADY", "BREATHE", "FLOW", "STROBE"};
    private final ConsoleView view;
    private final ConsoleWidgets ui;
    private final Group body;
    private final ConsoleDevicePanel device;
    private final Map<String, Double> distances = new HashMap<>();
    private ConsoleWidgets.Scroll followScroll;

    ConsoleLightingPanel(ConsoleView view, ConsoleWidgets ui, Group body, ConsoleDevicePanel device) {
        this.view = view;
        this.ui = ui;
        this.body = body;
        this.device = device;
    }

    void build() {
        boolean laser = view.kind.equals("laser"), follow = view.kind.equals("follow");
        boolean beam = laser || follow || view.kind.equals("profile");
        if (beam) movement(follow);
        if (laser) laser(); else beam(beam);
        colorPanel();
    }

    private void movement(boolean follow) {
        int y = 368;
        surface(body, 336, y, 472, 252, CARD_BOX);
        if (follow) {
            ui.text(body, view.manualFollow ? "运动" : "玩家跟随", 352, y + 224, 76, 20);
            ui.button(body, "跟随玩家", 428, y + 222, 76, 22, () -> view.setManualFollow(false), () -> !view.manualFollow, view::canEdit, false, false);
            ui.button(body, "手动角度", 508, y + 222, 76, 22, () -> view.setManualFollow(true), () -> view.manualFollow, view::canEdit, false, false);
            if (!view.manualFollow) { follow(y); return; }
        } else ui.text(body, "运动", 352, y + 224, 132, 20);
        ui.button(body, "归中", 736, y + 222, 56, 22, () -> view.patch(PATCH, object("pan", 0, "tilt", 0), true), NEVER, view::canEdit, false, false);
        device.choose(body, 352, y + 192, 440, new String[] {"静止", "左右扫", "上下扫", "转圈"},
                new String[] {"STATIC", "SWING_YAW", "SWING_PITCH", "ROTATE"}, () -> str(effect(), "movement", "STATIC"),
                v -> update("effect.movement", v, true));
        slider(body, "水平角", "pan", -180, 180, 1, 352, y + 150, 440, 0, f(0, "°"));
        slider(body, "俯仰角", "tilt", -90, 90, 1, 352, y + 114, 440, 0, f(0, "°"));
        slider(body, "摆幅", "effect.amplitude", 0, 180, 1, 352, y + 78, 440, 45, f(0, "°"));
        slider(body, "摆速", "effect.freq", 0, 1, .01f, 352, y + 42, 440, .15, f(2, ""));
        slider(body, "转速", "effect.rotateSpeed", -45, 45, .5f, 352, y + 6, 440, 4, f(1, ""));
    }

    private void follow(int y) {
        ui.button(body, "解除跟随", 720, y + 222, 72, 22, () -> update("followTarget", "", true), NEVER,
                () -> view.canEdit() && (!view.followTarget.isEmpty() || view.followMixed), false, false);
        surface(body, 352, y + 190, 440, 24, WELL_BOX);
        ui.liveText(body, this::followStatus, 376, y + 192, 275, 20, INK);
        ui.liveText(body, () -> view.nearby.isEmpty() ? "范围 64 格" : view.nearby.size() + " 人在范围内", 660, y + 192, 128, 20, MUTED);
        surface(body, 352, y + 10, 440, 174, WELL_BOX);
        if (view.nearby.isEmpty()) {
            ui.text(body, view.followTarget.isEmpty() && !view.followMixed ? "64 格内暂无在线玩家" : "目标已离开 64 格，光柱自动熄灭待机",
                    364, y + 85, 416, 24, .84f, MUTED, Align.center);
            return;
        }
        followScroll = ui.scroll(body, 356, y + 14, 432, 166, view.nearby.size() * 34 + 8);
        float rowY = followScroll.height() - 4;
        for (var player : view.nearby) {
            rowY -= 34;
            var group = followScroll.content();
            ui.button(group, player.id(), 2, rowY + 3, 418, 28, () -> update("followTarget", player.id(), true),
                    () -> !view.followMixed && view.followTarget.equalsIgnoreCase(player.id()), view::canEdit, false, false);
            var label = ui.text(group, "", 324, rowY + 7, 84, 20, .78f, SECONDARY, Align.right);
            ui.bind(() -> {
                var distance = distances.get(player.id());
                setText(label, (distance == null || !Double.isFinite(distance)) ? "--" : DISTANCE.apply(distance));
                label.setColor(color(!view.followMixed && view.followTarget.equalsIgnoreCase(player.id()) ? DARK : SECONDARY));
            });
        }
        followScroll.pane().validate();
        followScroll.pane().setScrollY(view.selection().followScroll);
        followScroll.pane().updateVisualScroll();
        refresh();
    }

    private String followStatus() {
        if (view.followMixed) return view.followSuppressed ? "多目标 · 部分超距" : "已锁定 · 多个目标";
        if (view.followTarget.isEmpty()) return "64 格内可选";
        return (view.followSuppressed ? "超距熄灭 · " : "已锁定 · ") + view.followTarget;
    }

    private void laser() {
        int y = 48;
        surface(body, 336, y, 472, 308, CARD_BOX);
        ui.text(body, "激光", 352, y + 282, 220, 20);
        device.choose(body, 352, y + 252, 440, new String[] {"分束", "光幕"}, new String[] {"false", "true"},
                () -> Boolean.toString(bool(lighting(), "laserSheet")), v -> update("laserSheet", Boolean.parseBoolean(v), true));
        slider(body, "长度", "length", 1, 64, .5f, 352, y + 214, 440, 24, f(1, " 格"));
        slider(body, "光束数", "beamCount", 1, 32, 1, 352, y + 180, 440, 7, f(0, ""));
        slider(body, "扇角", "fanAngle", 0, 180, 1, 352, y + 146, 440, 60, f(0, "°"));
        slider(body, "扇面旋转", "fanRoll", -180, 180, 1, 352, y + 112, 440, 0, f(0, "°"));
        slider(body, "线宽", "thickness", .01f, .5f, .005f, 352, y + 78, 440, .0625, f(3, ""));
        device.choose(body, 352, y + 44, 336, new String[] {"频闪开", "频闪关"}, new String[] {"true", "false"},
                () -> Boolean.toString(bool(effect(), "strobe")), v -> update("effect.strobe", Boolean.parseBoolean(v), true));
        hold(696, y + 44);
        slider(body, "频闪周期", "effect.strobeTicks", 1, 40, 1, 352, y + 6, 440, 4, f(0, " tick"));
    }

    private void beam(boolean hasBeam) {
        int y = 48, rhythmY = y + (hasBeam ? 206 : 508);
        surface(body, 336, y, 472, hasBeam ? 308 : 572, CARD_BOX);
        ui.text(body, hasBeam ? "光束" : "亮度模式", 352, y + (hasBeam ? 282 : 544), 220, 20);
        if (hasBeam) {
            slider(body, "长度", "length", 1, 64, .5f, 352, y + 242, 214, 24, f(1, " 格"));
            slider(body, "扩散角", "angle", .5f, 90, .5f, 578, y + 242, 214, 8, f(0, "°"));
        }
        device.choose(body, 352, rhythmY, 336, RHYTHM_LABELS, RHYTHM_VALUES, view::rhythm, view::rhythm);
        hold(696, rhythmY);
        var breathe = mode("BREATHE");
        var flow = mode("FLOW");
        var strobe = mode("STROBE");
        int first = y + (hasBeam ? 150 : 444);
        slider(breathe, "呼吸周期", "effect.breathePeriod", .5f, 12, .1f, 352, first, 440, 3, f(1, " s"));
        ui.text(flow, "方向", 352, first + 16, 56, 20);
        device.choose(flow, 412, first + 12, 380, new String[] {"正向", "反向", "扩散", "汇聚"},
                new String[] {"FORWARD", "REVERSE", "CENTER_OUT", "CENTER_IN"}, () -> str(effect(), "flowDirection", "FORWARD"),
                v -> update("effect.flowDirection", v, true));
        slider(flow, "流动速度", "effect.flowSpeed", .5f, 20, .5f, 352, first - 36, 440, 4, f(1, " 盏/秒"));
        slider(flow, "亮段长度", "effect.flowWidth", 1, 12, .25f, 352, first - 84, 440, 3, f(2, " 盏"));
        slider(flow, "暗段间隔", "effect.flowGap", .5f, 12, .25f, 352, first - 132, 440, 2, f(2, " 盏"));
        slider(strobe, "频闪周期", "effect.strobeTicks", 1, 40, 1, 352, first, 440, 4, f(0, " tick"));
    }

    private Group mode(String name) {
        var pane = add(body, ConsoleDrawables.batchGroup(), 0, 0, 1320, 780);
        ui.bind(() -> {
            boolean shown = name.equals(view.rhythm());
            pane.visible = shown;
            pane.touchable = shown ? Touchable.childrenOnly : Touchable.disabled;
        });
        return pane;
    }

    private void hold(int x, int y) {
        var button = ui.button(body, "按住频闪", x, y, 96, 26, null, view.actions::holding, view::canEdit, false, false);
        button.addListener(new InputListener() {
            @Override public boolean touchDown(InputEvent event, float x, float y, int pointer, KeyCode button) {
                if (!view.canEdit()) return false;
                event.stop();
                view.actions.hold(view.stageId, view.ids());
                ui.refresh();
                return true;
            }
            @Override public void touchUp(InputEvent event, float x, float y, int pointer, KeyCode button) { release(); }
            @Override public void exit(InputEvent event, float x, float y, int pointer, arc.scene.Element to) {
                if (pointer == 0) release();
            }
            private void release() { view.actions.release(); ui.refresh(); }
        });
    }

    private void colorPanel() {
        int y = 48;
        surface(body, 820, y, 472, 572, CARD_BOX);
        ui.text(body, "颜色", 836, y + 544, 220, 20);
        device.choose(body, 836, y + 510, 440, new String[] {"手动", "色相渐变"}, new String[] {"MANUAL", "HSV_GRADIENT"},
                () -> str(effect(), "colorMode", "MANUAL"), v -> update("effect.colorMode", v, true));
        new ConsoleColorPicker(view, ui, body, 836, y + 216, 440, 280).build();
        slider(body, "亮度", "alpha", 0, 255, 1, 836, y + 162, 440, 204, f(0, ""));
        slider(body, "渐变速度", "effect.hsvSpeed", 0, 30, .5f, 836, y + 114, 440, 3, f(1, ""));
        slider(body, "相位", "effect.phase", 0, 360, 5, 836, y + 66, 440, 0, f(0, "°"));
        slider(body, "饱和度", "effect.saturation", 0, 1, .01f, 836, y + 18, 214, 1, f(2, ""));
        slider(body, "明度", "effect.value", 0, 1, .01f, 1062, y + 18, 214, 1, f(2, ""));
    }

    private void slider(Group parent, String name, String key, float min, float max, float step,
                        int x, int y, int width, double fallback, DoubleFunction<String> format) {
        ui.slider(parent, name, min, max, step, x, y, width, () -> value(key, fallback), format,
                val -> update(key, step >= 1 ? Math.round(val) : val, false), view::canEdit);
    }

    private double value(String key, double fallback) {
        var fixture = view.fixture();
        if (fixture == null) return fallback;
        double current = key.equals("alpha") ? Math.round(num(lighting(), "intensity", fallback / 255.) * 255)
                : key.startsWith("effect.") ? num(effect(), key.substring(7), fallback) : num(lighting(), key, fallback);
        return view.actions.pendingValue(PATCH, fixture.id(), key, current);
    }

    private void update(String key, Object value, boolean immediate) {
        view.patch(PATCH, key.startsWith("effect.") ? object("effect", object(key.substring(7), value)) : object(key, value), immediate);
    }

    private JsonObject lighting() { var f = view.fixture(); return f == null ? new JsonObject() : f.lighting(); }
    private JsonObject effect() { var f = view.fixture(); return f == null ? new JsonObject() : f.effect(); }

    static DoubleFunction<String> f(int digits, String units) {
        String format = "%." + digits + "f";
        return value -> String.format(Locale.ROOT, format, value) + units;
    }

    void refresh() {
        if (followScroll == null) return;
        distances.clear();
        for (var player : view.nearby) distances.put(player.id(), player.distance());
    }

    void save() { if (followScroll != null) view.selection().followScroll = followScroll.pane().getScrollY(); }
}

package dev.cloudfl4re.monokit.console;

import static dev.cloudfl4re.monokit.console.ConsoleJson.*;
import static dev.cloudfl4re.monokit.console.ConsoleWidgets.*;

import arc.scene.Group;
import arc.util.Align;
import java.util.function.Consumer;
import java.util.function.Supplier;

final class ConsoleDevicePanel {
    private final ConsoleView view;
    private final ConsoleWidgets ui;
    private final Group body;
    private ConsoleLightingPanel lights;
    private ConsoleAudioPanel audio;

    ConsoleDevicePanel(ConsoleView view, ConsoleWidgets ui, Group body) {
        this.view = view;
        this.ui = ui;
        this.body = body;
    }

    void build() {
        surface(body, 324, 36, 980, 640, PANEL_BOX);
        var fixture = view.fixture();
        if (fixture == null) { empty(); return; }
        if (fixture.tabKind().equals("speaker") || fixture.tabKind().equals("mic")) {
            audio = new ConsoleAudioPanel(view, ui, body, this);
            audio.build(fixture);
        } else {
            names(fixture, "fixture.rename", 336, 632, view.selection().focus.isEmpty());
            power("开启", 954, true, true);
            power("关闭", 1020, false, true);
            power("渐变开启", 1090, true, false);
            power("渐变关闭", 1192, false, false);
            lights = new ConsoleLightingPanel(view, ui, body, this);
            lights.build();
        }
    }

    private void empty() {
        String status = view.connection.status();
        if (!view.connected()) {
            String text = switch (status) {
                case "connecting" -> "连接中...";
                case "authenticating" -> "密钥验证中...";
                case "auth_required" -> "需要输入访问密钥";
                case "auth_failed" -> "访问密钥错误";
                default -> "未连接";
            };
            message(text);
            if (!status.equals("connecting") && !status.equals("authenticating")) {
                if (!status.equals("auth_required") && !status.equals("auth_failed")) ui.button(body, "重连", 670, 326, 128, 36, () -> view.connect(true));
                ui.button(body, "连接设置", 810, 326, 128, 36, () -> view.showConnection(true));
            }
        } else if (view.stageId.isEmpty()) {
            message("当前控台未绑定舞台");
            ui.button(body, "前往连接页绑定", 726, 302, 176, 38, () -> view.showConnection(true));
        } else if (view.kind.equals("mic")) {
            message("舞台麦克风控制");
            ui.button(body, "给自己发放舞台无线麦", 714, 316, 200, 38, () ->
                    view.actions.send("mic.giveHandheld", object("stageId", view.stageId, "player", view.host.playerName())),
                    NEVER, view::canEditStage, true, false);
        } else if (view.data.fixtures(view.stageId).isEmpty()) {
            message("当前舞台暂无灯具");
            ui.button(body, "去领取绑定工具", 734, 298, 160, 36, () -> view.showConnection(true));
        } else message("选左侧灯具控制");
    }

    private void message(String name) { ui.text(body, name, 360, 384, 908, 28, 1.0f, SECONDARY, Align.center); }

    void names(ConsoleData.Fixture f, String rename, int x, int y, boolean batch) {
        if (batch) ui.text(body, "已选 " + view.ids().size(), x, y + 4, 172, 24);
        else {
            var name = ui.field(body, f.name(), "名称", x, y, 176, 32, 64);
            ui.button(body, "改名", x + 182, y, 52, 32, () -> {
                if (!name.getText().isBlank()) view.actions.send(rename, object("stageId", view.stageId, "id", f.id(), "name", name.getText().trim()));
            }, NEVER, view::canEdit, false, false);
        }
        if (!f.tabKind().equals("mic")) {
            ui.text(body, "分组", x + 246, y + 4, 34, 24);
            var group = ui.field(body, f.group(), "组名", x + 284, y, 128, 32, 32);
            ui.button(body, "应用", x + 418, y, 52, 32, () ->
                    view.actions.send("fixture.setGroup", object("stageId", view.stageId, "ids", view.ids(), "group", group.getText().trim())),
                    NEVER, view::canEdit, false, false);
        }
    }

    private void power(String title, int x, boolean enabled, boolean instant) {
        ui.button(body, title, x, 632, instant ? 60 : 96, 32, () ->
                view.patch("fixture.patch", object("enabled", enabled, "instant", instant), true), NEVER, view::canEdit, enabled && instant, false);
    }

    void choose(Group parent, int x, int y, int width, String[] labels, String[] values,
                Supplier<String> current, Consumer<String> action) {
        int gap = 4, w = (width - (labels.length - 1) * gap) / labels.length;
        for (int i = 0; i < labels.length; i++) {
            String value = values[i];
            ui.button(parent, labels[i], x + i * (w + gap), y, w, 26, () -> action.accept(value),
                    () -> value.equals(current.get()), view::canEdit, false, false);
        }
    }

    void refresh() { if (lights != null) lights.refresh(); }
    void refreshPeriodic() { if (audio != null) audio.refreshPeriodic(); }
    void save() { if (lights != null) lights.save(); }
}

package dev.cloudfl4re.monokit.console;

import static dev.cloudfl4re.monokit.console.ConsoleData.*;
import static dev.cloudfl4re.monokit.console.ConsoleJson.*;
import static dev.cloudfl4re.monokit.console.ConsoleWidgets.*;
import static dev.cloudfl4re.monokit.console.ConsolePlacement.*;

import arc.scene.event.Touchable;
import arc.scene.ui.Label;
import arc.scene.ui.TextField;
import arc.util.Align;
import com.github.squi2rel.arc.backend.minecraft.ArcRuntime;
import com.github.squi2rel.arc.runtime.ArcClientRuntime;

final class ConsolePanel {
    final ConsoleDrawables.BatchGroup root = ConsoleDrawables.batchGroup();
    final ConsoleDrawables.BatchGroup body = ConsoleDrawables.batchGroup();
    final ConsoleDrawables.BatchGroup grip = ConsoleDrawables.batchGroup();
    private final ConsoleView view;
    private final ConsoleWidgets chrome;
    private final ConsoleWidgets ui;
    private ConsoleSidebar sidebar;
    private ConsoleDevicePanel device;
    private ConsoleShowPanel shows;
    private ConsoleDrawables.ActionButton hostButton;
    private Label title, status, footer, renderStatus, saved;
    private ConsoleDrawables.Box dot;
    private TextField address, authKey, stageName, sceneName;
    private ConsoleWidgets.Scroll stages;
    private float stageScroll;
    private int switcherVersion = -1;
    private String renderText = "";
    private final ConsoleDrawables.BatchGroup switcher = ConsoleDrawables.batchGroup();
    private final ConsoleWidgets switcherWidgets;

    ConsolePanel(ConsoleView view) {
        this.view = view;
        chrome = new ConsoleWidgets(view.scene);
        ui = new ConsoleWidgets(view.scene);
        switcherWidgets = new ConsoleWidgets(view.scene);
    }

    void buildChrome() {
        root.setSize(WIDTH, HEIGHT);
        root.setTransform(true);
        surface(root, 0, 0, WIDTH, HEIGHT, ConsoleDrawables.box(BG, BORDER, 1, 16));
        surface(root, 16, 780, WIDTH - 32, 48, PANEL_BOX);
        add(root, grip, 16, 780, 208, 48);
        title = chrome.text(grip, view.host.isRemote() ? view.host.ownerName() + " · 控台 #" + view.host.instanceNum() : "MonoKit 控台",
                16, 10, 188, 28, 1.16f, INK, Align.left);
        add(root, switcher, 648, 788, 318, 32);
        surface(root, 228, 792, 92, 24, CARD_BOX);
        dot = ConsoleDrawables.solid(OFF, 4);
        surface(root, 238, 800, 8, 8, dot);
        status = chrome.text(root, "未连接", 250, 794, 64, 20, .78f, SECONDARY, Align.left);
        surface(root, 332, 788, 304, 32, CARD_BOX);
        chrome.slider(root, "错峰延迟", 0, 40, 1, 344, 790, 280,
                () -> view.actions.pendingDelay(num(view.data.controller(view.stageId, view.kind), "groupDelay", 0)),
                n -> Math.round(n) + " tick", n -> view.actions.groupDelay(view.stageId, view.kind, (int) Math.round(n)),
                () -> view.canEditStage() && !view.kind.equals("speaker") && !view.kind.equals("mic") && !view.kind.equals("show"));
        if (!view.host.isRemote()) {
            chrome.button(root, "连接", 972, 788, 68, 32, () -> view.showConnection(!view.connectionPage),
                    () -> view.connectionPage, ALWAYS, false, false);
            hostButton = chrome.button(root, "放到世界", 1046, 788, 104, 32, () ->
                    view.placement.mount(view.placement.mode.equals("world") ? "screen" : "world", null, false, false));
            chrome.button(root, "关闭", 1158, 788, 86, 32, () -> {
                if (view.host.count() > 1) view.host.closeInstance(view.host.id()); else view.toggle();
            });
            root.addListener(ConsoleDrawables.rootInputListener(root, view.host::toggle));
        } else chrome.text(root, "共享控台", 1136, 792, 108, 24);
        var lock = ConsoleDrawables.lockButton(view.scene.getStyle(arc.scene.ui.TextButton.TextButtonStyle.class),
                RAISED, INK, BORDER, 0xffffff, STRONG, INK, DARK, 0x52525b, 1, 8, true);
        add(root, lock, 1252, 788, 40, 32).clicked(view.placement::toggleLock);
        chrome.bind(() -> lock.setActive(view.placement.locked));
        body.touchable = Touchable.childrenOnly;
        add(root, body, 0, 0, WIDTH, 780);
        footer = chrome.text(root, "", 24, 8, 680, 20, .8f, MUTED, Align.left);
        renderStatus = chrome.text(root, "", 720, 8, view.host.isRemote() ? 572 : 492, 20, .78f, MUTED, Align.right);
        if (!view.host.isRemote()) {
            surface(root, 1228, 8, 22, 20, ConsoleDrawables.box(CARD, STRONG, 1, 4));
            chrome.text(root, "G", 1231, 9, 16, 18);
            chrome.text(root, "收起", 1254, 8, 42, 20, .76f, MUTED, Align.left);
        }
    }

    void buildBody() {
        body.clearChildren();
        ui.clear();
        sidebar = null;
        device = null;
        shows = null;
        address = authKey = stageName = sceneName = null;
        stages = null;
        saved = null;
        buildTabs();
        if (!view.connectionPage && view.kind.equals("show")) {
            shows = new ConsoleShowPanel(view, ui, body);
            shows.build();
            return;
        }
        buildPresets();
        if (view.connectionPage) buildConnection();
        else {
            sidebar = new ConsoleSidebar(view);
            sidebar.build(ui, body);
            device = new ConsoleDevicePanel(view, ui, body);
            device.build();
        }
    }

    private void buildTabs() {
        surface(body, 16, 732, WIDTH - 32, 40, PANEL_BOX);
        for (int i = 0; i < KINDS.length; i++) {
            String kind = KINDS[i];
            String label = NAMES[i] + "  " + view.data.fixtures(view.stageId, kind).size();
            ui.button(body, label, 24 + i * 127, 736, 121, 32, () -> view.switchKind(kind),
                    () -> !view.connectionPage && kind.equals(view.kind), ALWAYS, false, false);
        }
        ui.button(body, ConsoleShowPanel.label("tab") + "  " + view.data.shows(view.stageId).size(),
                913, 736, 121, 32, () -> view.switchKind("show"),
                () -> !view.connectionPage && view.kind.equals("show"), ALWAYS, false, false);
        var stage = view.data.stage(view.stageId);
        ui.button(body, stage == null ? "未绑定舞台 · 去绑定" : "舞台 · " + stage.name(), 1044, 736, 252, 32,
                () -> view.showConnection(true));
    }

    private void buildPresets() {
        var presets = view.data.presets(view.stageId);
        surface(body, 16, 684, WIDTH - 32, 40, PANEL_BOX);
        sceneName = ui.field(body, view.sceneName, "场景名称", 24, 688, 176, 32, 32);
        ui.button(body, "保存场景", 208, 688, 92, 32, () -> {
            String name = sceneName.getText().trim();
            if (name.isEmpty()) { view.notice("请输入场景名称", true); return; }
            view.actions.send("scene.save", object("stageId", view.stageId, "name", name), "已保存场景", false);
            sceneName.setText("");
        }, NEVER, view::canEditStage, true, false);
        ui.button(body, "重置本类", 308, 688, 88, 32, () -> {
            view.actions.release();
            view.actions.flush();
            view.actions.send("controller.resetType", object("stageId", view.stageId, "kind", view.kind), "已重置", false);
        }, NEVER, () -> view.canEditStage() && !view.kind.equals("speaker") && !view.kind.equals("mic"), false, false);
        int pages = Math.max(1, (presets.size() + 3) / 4);
        view.scenePage = Math.clamp(view.scenePage, 0, pages - 1);
        if (pages > 1) {
            ui.button(body, "<", 408, 688, 28, 32, () -> { view.scenePage--; view.requestRebuild(); }, NEVER, () -> view.scenePage > 0, false, false);
            ui.button(body, ">", 1268, 688, 28, 32, () -> { view.scenePage++; view.requestRebuild(); }, NEVER, () -> view.scenePage + 1 < pages, false, false);
        }
        for (int i = view.scenePage * 4, j = 0; i < presets.size() && j < 4; i++, j++) {
            var preset = presets.get(i);
            int x = (pages > 1 ? 444 : 412) + j * 208;
            surface(body, x, 688, 200, 32, CARD_BOX);
            ui.text(body, preset.name(), x + 10, 694, 102, 20);
            ui.button(body, "加载", x + 114, 692, 44, 24, () -> view.actions.send("scene.apply",
                    object("stageId", view.stageId, "id", preset.id()), "已加载 " + preset.name(), false), NEVER, view::canEditStage, true, false);
            ui.button(body, "删", x + 162, 692, 32, 24, () -> view.actions.confirm("scene:" + preset.id(), "再次点击删除场景", () ->
                    view.actions.send("scene.delete", object("stageId", view.stageId, "id", preset.id()))),
                    NEVER, view::canEditStage, false, false);
        }
    }

    private void buildConnection() {
        surface(body, 16, 36, 800, 640, PANEL_BOX);
        surface(body, 844, 36, 460, 640, PANEL_BOX);
        ui.text(body, "连接设置", 40, 630, 452, 32, 1.04f, INK, Align.left);
        address = ui.field(body, view.address.isBlank() ? view.connection.endpoint() : view.address,
                "ws://127.0.0.1:2500/ws", 40, 576, 452, 34, 253);
        ui.button(body, "默认", 498, 576, 74, 34, () -> address.setText(view.connection.endpoint()));
        authKey = ui.field(body, view.authKey, "8 位密钥", 584, 576, 216, 34, 32);
        ui.button(body, "连接", 40, 516, 280, 40, () -> { saveUi(); view.connect(true); });
        ui.button(body, "断开", 332, 516, 280, 40, () -> { view.actions.release(); view.connection.disconnect(); });
        ui.button(body, "返回", 624, 516, 176, 40, () -> view.showConnection(false));
        ui.text(body, "舞台绑定", 40, 392, 300, 28, 1.0f, INK, Align.left);
        ui.button(body, "解绑控台", 688, 390, 112, 28, () -> view.bindStage(""), NEVER, () -> !view.stageId.isEmpty(), false, false);
        stageName = ui.field(body, view.stageName, "舞台名称", 40, 340, 628, 34, 32);
        ui.button(body, "创建舞台", 680, 340, 120, 34, () -> {
            String name = stageName.getText().trim();
            if (name.isEmpty()) { view.notice("请输入舞台名称", true); return; }
            view.actions.send("stage.create", object("name", name), "已创建舞台", view.stageId.isEmpty());
            stageName.setText("");
        }, NEVER, view::connected, true, false);
        var list = view.data.stages();
        stages = ui.scroll(body, 44, 56, 752, 268, list.size() * 44 + 12);
        if (list.isEmpty()) ui.text(stages.content(), "暂无舞台", 12, stages.height() - 44, 710, 24);
        float y = stages.height() - 6;
        for (var stage : list) {
            y -= 44;
            ui.text(stages.content(), stage.name() + " · " + stage.fixtures() + " 盏", 12, y + 8, 422, 28);
            ui.button(stages.content(), "绑定", 450, y + 8, 84, 28, () -> view.bindStage(stage.id()),
                    () -> view.stageId.equals(stage.id()), view::connected, false, false);
            ui.button(stages.content(), "绑定工具", 542, y + 8, 120, 28, () -> view.actions.send("stage.giveBinder",
                    object("id", stage.id(), "player", view.host.playerName())), NEVER, view::connected, false, false);
            ui.button(stages.content(), "删", 670, y + 8, 56, 28, () -> view.actions.confirm("stage:" + stage.id(), "再次点击删除舞台", () ->
                    view.actions.send("stage.delete", object("id", stage.id()), "已删除舞台", false)), NEVER, view::connected, false, false);
        }
        stages.pane().validate();
        stages.pane().setScrollY(stageScroll);
        stages.pane().updateVisualScroll();
        ui.text(body, "控台设置", 876, 630, 396, 32, 1.04f, INK, Align.left);
        ui.button(body, "屏幕控台", 876, 552, 194, 40, () -> view.placement.mount("screen", null, false, false),
                () -> view.placement.mode.equals("screen"), () -> !view.host.isRemote(), false, false);
        ui.button(body, "放到世界", 1078, 552, 194, 40, () -> view.placement.mount("world", null, false, false),
                () -> view.placement.mode.equals("world"), () -> !view.host.isRemote(), false, false);
        ui.button(body, "移到眼前", 876, 504, 396, 40, view.placement::recenter);
        ui.button(body, "多开控台", 876, 448, 396, 40, () -> view.host.spawn(view.placement.mode), NEVER,
                () -> view.host.count() < view.host.maxInstances(), false, false);
        ui.button(body, "共享控台", 876, 392, 194, 40, () -> view.host.setSharedEnabled(!view.host.sharedEnabled()),
                view.host::sharedEnabled, ALWAYS, false, false);
        ui.button(body, "记住位置", 1078, 392, 194, 40, () -> view.host.setRememberPosition(!view.host.rememberPosition()),
                view.host::rememberPosition, ALWAYS, false, false);
        ui.button(body, "锁定位置", 876, 336, 194, 40, view.placement::toggleLock, () -> view.placement.locked, ALWAYS, false, false);
        ui.button(body, "减少动效", 1078, 336, 194, 40, () -> { view.reduced = !view.reduced; refreshBody(); }, () -> view.reduced, ALWAYS, false, false);
        saved = ui.text(body, view.host.lastSavedSummary(), 876, 288, 396, 22, .78f, MUTED, Align.left);
    }

    void saveUi() {
        if (address != null) view.address = address.getText().trim();
        if (authKey != null) view.authKey = authKey.getText().trim();
        if (stageName != null) view.stageName = stageName.getText();
        if (sceneName != null) view.sceneName = sceneName.getText();
        if (sidebar != null) sidebar.save();
        if (device != null) device.save();
        if (stages != null) stageScroll = stages.pane().getScrollY();
    }

    boolean editingAuthKey() {
        return authKey != null && (view.scene.getKeyboardFocus() == authKey || ArcClientRuntime.scene().getKeyboardFocus() == authKey);
    }

    void refreshBody() {
        if (device != null) device.refresh();
        ui.refresh();
        if (sidebar != null) sidebar.refresh();
        chrome.refresh();
    }

    void renderStatus() {
        String value = view.connection.renderStatus();
        if (!value.equals(renderText)) { renderText = value; setText(renderStatus, value); }
    }

    void refreshPeriodic() {
        renderStatus();
        if (device != null) device.refreshPeriodic();
    }

    void updateScroll() {
        if (sidebar != null) sidebar.update();
        if (shows != null) shows.update();
    }

    void refreshChrome() {
        if (status == null) return;
        String state = view.connection.status();
        String label = switch (state) {
            case "connected" -> "已连接";
            case "connecting" -> "连接中";
            case "authenticating" -> "验证中";
            case "auth_required" -> "需要密钥";
            case "auth_failed" -> "密钥错误";
            case "invalid_connection" -> "地址无效";
            case "connect_failed" -> "连接失败";
            case "invalid_response" -> "响应无效";
            default -> "未连接";
        };
        setText(status, label);
        dot.setBg(state.equals("connected") ? OK : OFF);
        notice(view.footer(), view.footerInk());
        if (hostButton != null) hostButton.setText(view.placement.mode.equals("world") ? "返回屏幕" : "放到世界");
        if (saved != null) setText(saved, view.host.lastSavedSummary());
        if (authKey != null && !editingAuthKey() && !authKey.getText().equals(view.authKey)) authKey.setText(view.authKey);
        int layoutVersion = view.host.layoutVersion();
        if (layoutVersion != switcherVersion && !view.host.isRemote()) {
            switcherVersion = layoutVersion;
            setText(title, view.host.count() > 1 ? "MonoKit 控台 #" + view.host.instanceNum() : "MonoKit 控台");
            ArcRuntime.withScene(view.scene, () -> {
                switcher.clearChildren();
                switcherWidgets.clear();
                if (view.host.count() <= 1) return;
                var array = com.google.gson.JsonParser.parseString(view.host.summaryJson());
                int x = 0;
                for (var entry : objects(array)) {
                    int id = (int) num(entry, "id", 0);
                    switcherWidgets.button(switcher, "#" + id, x, 0, 34, 32, () -> view.host.focus(id),
                            () -> id == view.host.id(), ALWAYS, false, false);
                    x += 37;
                }
                switcherWidgets.refresh();
            });
        }
        chrome.refresh();
    }

    void notice(String text, int ink) { if (footer != null) { setText(footer, text); footer.setColor(color(ink)); } }
    void dispose() { chrome.clear(); ui.clear(); switcherWidgets.clear(); sidebar = null; device = null; }
}

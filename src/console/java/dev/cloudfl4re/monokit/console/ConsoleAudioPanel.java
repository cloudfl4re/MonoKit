package dev.cloudfl4re.monokit.console;

import static dev.cloudfl4re.monokit.console.ConsoleJson.*;
import static dev.cloudfl4re.monokit.console.ConsoleWidgets.*;
import static dev.cloudfl4re.monokit.console.ConsoleLightingPanel.f;

import arc.scene.Group;
import arc.scene.ui.TextField;
import arc.util.Align;
import com.github.squi2rel.arc.runtime.ArcClientRuntime;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

final class ConsoleAudioPanel {
    private static final String MIC = "mic.patch", SPEAKER = "speaker.patch";
    private final ConsoleView view;
    private final ConsoleWidgets ui;
    private final Group body;
    private final ConsoleDevicePanel device;
    private TextField videoTarget;
    private List<JsonObject> videoScreens = List.of();
    private List<String> playerNames = List.of();

    ConsoleAudioPanel(ConsoleView view, ConsoleWidgets ui, Group body, ConsoleDevicePanel device) {
        this.view = view;
        this.ui = ui;
        this.body = body;
        this.device = device;
    }

    void build(ConsoleData.Fixture fixture) {
        boolean mic = fixture.tabKind().equals("mic"), batch = view.selection().focus.isEmpty();
        device.names(fixture, mic ? "mic.rename" : "fixture.rename", 336, 632, batch);
        String op = mic ? MIC : SPEAKER;
        ui.button(body, mic ? "开麦" : "开启", 1052, 632, 112, 32,
                () -> set(op, "enabled", true, true), () -> bool(audio(op), "enabled", !mic), view::canEdit, true, false);
        ui.button(body, "静音", 1172, 632, 112, 32,
                () -> set(op, "enabled", false, true), () -> !bool(audio(op), "enabled", !mic), view::canEdit, false, false);
        if (mic) microphone(fixture, batch); else speaker(fixture);
    }

    private void speaker(ConsoleData.Fixture fixture) {
        surface(body, 336, 48, 472, 572, CARD_BOX);
        ui.text(body, "音响控制", 352, 592, 220, 20);
        ui.text(body, "声道", 352, 546, 220, 20, .84f, SECONDARY, Align.left);
        device.choose(body, 352, 506, 440, new String[] {"左声道 (L)", "二合一单声道 (M)", "右声道 (R)"},
                new String[] {"left", "mono", "right"}, () -> str(audio(SPEAKER), "channel", "mono"), v -> set(SPEAKER, "channel", v, true));
        double range = switch (fixture.kind()) { case "long_speaker" -> 96; case "sub_speaker" -> 88; case "stack_speaker" -> 72; case "speaker" -> 28; default -> 64; };
        gain(SPEAKER, "独立增益", 444);
        ui.slider(body, "最大听距", 8, 192, 2, 352, 384, 440,
                () -> audioValue(SPEAKER, "maxDistance", range), f(0, " 格"),
                value -> set(SPEAKER, "maxDistance", Math.round(value), false), view::canEdit);
        ui.button(body, "恢复型号默认", 670, 324, 120, 28, () -> view.patch(SPEAKER, object("gain", 1, "maxDistance", range), true),
                NEVER, view::canEdit, false, false);

        surface(body, 820, 48, 472, 572, CARD_BOX);
        ui.text(body, "VideoPlayer 屏幕绑定", 836, 592, 240, 20);
        ui.button(body, "刷新列表", 1200, 590, 76, 24, view::requestRebuild);
        ui.liveText(body, () -> {
            String target = str(audio(SPEAKER), "videoTarget");
            return target.isEmpty() ? "当前模式：自动跟随所在 VideoArea 主屏幕" : "已绑定：" + target;
        }, 836, 550, 440, 24, INK);
        ui.button(body, "自动跟随当前区域屏幕", 836, 506, 440, 32,
                () -> set(SPEAKER, "videoTarget", "", true), () -> str(audio(SPEAKER), "videoTarget").isEmpty(), view::canEdit, false, false);
        videoScreens = getScreens();
        var scroll = ui.scroll(body, 836, 110, 440, 384, videoScreens.size() * 38 + 8);
        if (videoScreens.isEmpty()) ui.text(scroll.content(), "当前未检测到已加载的 VideoPlayer 屏幕", 12, scroll.height() - 44, 410, 24);
        float y = scroll.height() - 4;
        for (var screen : videoScreens) {
            y -= 38;
            String key = str(screen, "key");
            if (key.isBlank()) continue;
            ui.button(scroll.content(), key, 2, y + 4, 426, 30, () -> set(SPEAKER, "videoTarget", key, true),
                    () -> str(audio(SPEAKER), "videoTarget").equals(key), view::canEdit, false, false);
            String status = bool(screen, "playing") ? "播放中" : bool(screen, "loaded") ? "已加载" : "未加载";
            String backend = str(screen, "backend");
            ui.text(scroll.content(), status + (backend.isEmpty() ? "" : " · " + backend.toUpperCase(Locale.ROOT)),
                    292, y + 9, 128, 20, .74f, bool(screen, "playing") ? OK : MUTED, Align.right);
        }
        videoTarget = ui.field(body, str(fixture.speaker(), "videoTarget"), "例如：main_stage/led_main", 836, 60, 356, 30, 128);
        ui.button(body, "绑定", 1200, 60, 76, 30, () -> set(SPEAKER, "videoTarget", videoTarget.getText().trim(), true), NEVER, view::canEdit, false, false);
    }

    private void microphone(ConsoleData.Fixture fixture, boolean batch) {
        if (batch) {
            ui.button(body, "锁定", 604, 632, 68, 32, () -> set(MIC, "locked", true, true), NEVER, view::canEdit, false, false);
            ui.button(body, "解锁", 678, 632, 68, 32, () -> set(MIC, "locked", false, true), NEVER, view::canEdit, false, false);
            var handheld = view.ids().stream().filter(id -> {
                var selected = view.data.fixture(id);
                return selected != null && selected.kind().equals("handheld_mic");
            }).toList();
            if (!handheld.isEmpty()) ui.button(body, "删除无线麦（" + handheld.size() + "）", 758, 632, 156, 32, () ->
                    view.actions.confirm("mics:" + view.stageId + handheld, "再次点击删除 " + handheld.size() + " 条无线麦记录", () -> {
                        view.actions.flush();
                        view.actions.send("mic.deleteHandheld", object("stageId", view.stageId, "ids", handheld));
                    }), NEVER, view::canEdit, false, false);
        }
        surface(body, 336, 268, 472, 352, CARD_BOX);
        ui.text(body, "占麦状态与安全控制", 352, 592, 240, 20);
        ui.liveText(body, () -> {
            var mic = audio(MIC);
            if (bool(mic, "locked")) return "已锁定";
            String owner = str(mic, "activeUserName");
            return owner.isEmpty() ? "当前无人占麦" : (bool(mic, "enabled") ? "占麦中 · " : "已静音 · ") + owner;
        }, 352, 552, 320, 22, INK);
        ui.button(body, fixture.kind().equals("handheld_mic") ? "强制闭麦" : "踢出占麦", 690, 552, 94, 28,
                () -> view.actions.send("mic.kick", object("stageId", view.stageId, "id", fixture.id())), NEVER,
                () -> view.canEdit() && !str(audio(MIC), "activeUserName").isEmpty(), false, false);
        ui.text(body, "耳返监听（演出者听自己扩音）", 352, 492, 300, 20);
        boolChoice("earMonitor", "耳返关闭", "耳返开启", 452);
        ui.text(body, "权限锁定（禁用所有玩家使用此麦）", 352, 412, 300, 20);
        boolChoice("locked", "正常可用", "锁定禁用", 372);
        surface(body, 336, 48, 472, 208, CARD_BOX);
        ui.text(body, "拾音增益", 352, 228, 160, 20);
        ui.button(body, "恢复 100%", 712, 226, 80, 24, () -> set(MIC, "gain", 1, true), NEVER, view::canEdit, false, false);
        gain(MIC, "麦克风增益", 130);
        ui.text(body, "声音经 Simple Voice Chat 采集后推送至本舞台所有已开启音响", 352, 68, 440, 24, .76f, MUTED, Align.left);
        surface(body, 820, 48, 472, 572, CARD_BOX);
        ui.text(body, "发放舞台无线麦克风", 836, 592, 240, 20);
        ui.button(body, "发给自己", 1184, 590, 92, 26, () -> give(view.host.playerName()), NEVER, view::canEditStage, false, false);
        playerNames = view.data.players().stream().map(ConsoleData.Player::id).toList();
        var scroll = ui.scroll(body, 836, 112, 440, 458, playerNames.size() * 38 + 8);
        if (playerNames.isEmpty()) ui.text(scroll.content(), "当前无在线玩家", 12, scroll.height() - 44, 420, 24);
        float y = scroll.height() - 4;
        for (String player : playerNames) {
            y -= 38;
            ui.text(scroll.content(), player, 14, y + 9, 318, 20);
            ui.button(scroll.content(), "发放无线麦", 340, y + 6, 86, 26, () -> give(player), NEVER, view::canEditStage, false, false);
        }
        if (fixture.kind().equals("handheld_mic") && !batch) {
            ui.button(body, "删除该无线麦克风记录", 836, 66, 440, 36, () -> view.actions.confirm("mic:" + fixture.id(), "再次点击删除无线麦", () ->
                    view.actions.send("mic.deleteHandheld", object("stageId", view.stageId, "id", fixture.id()), "已删除无线麦", false)),
                    NEVER, view::canEdit, false, false);
        } else ui.text(body, "落地麦架由舞台绑定器接入，玩家靠近右键占麦", 836, 72, 440, 24, .76f, MUTED, Align.left);
    }

    private void boolChoice(String key, String off, String on, int y) {
        device.choose(body, 352, y, 440, new String[] {off, on}, new String[] {"false", "true"},
                () -> Boolean.toString(bool(audio(MIC), key)), value -> set(MIC, key, Boolean.parseBoolean(value), true));
    }

    private void gain(String operation, String title, int y) {
        ui.slider(body, title, 0, 200, 5, 352, y, 440, () -> Math.round(audioValue(operation, "gain", 1) * 100),
                f(0, "%"), value -> set(operation, "gain", Math.round(value) / 100., false), view::canEdit);
    }

    private double audioValue(String operation, String key, double fallback) {
        var f = view.fixture();
        if (f == null) return fallback;
        return view.actions.pendingValue(operation, f.id(), key, num(audio(operation), key, fallback));
    }

    private JsonObject audio(String operation) {
        var fixture = view.fixture();
        return fixture == null ? new JsonObject() : MIC.equals(operation) ? fixture.microphone() : fixture.speaker();
    }

    private void set(String operation, String key, Object value, boolean immediate) { view.patch(operation, object(key, value), immediate); }
    private void give(String player) { view.actions.send("mic.giveHandheld", object("stageId", view.stageId, "player", player)); }

    private List<JsonObject> getScreens() {
        return objects(JsonParser.parseString(view.host.videoScreensJson()));
    }

    void refreshPeriodic() {
        if (view.kind.equals("mic")) {
            if (!playerNames.equals(view.data.players().stream().map(ConsoleData.Player::id).toList())) view.requestRebuild();
        } else if (videoTarget != null && view.scene.getKeyboardFocus() != videoTarget
                && ArcClientRuntime.scene().getKeyboardFocus() != videoTarget && !videoScreens.equals(getScreens())) view.requestRebuild();
    }
}

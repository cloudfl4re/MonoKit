package dev.cloudfl4re.monokit.console;

import static dev.cloudfl4re.monokit.console.ConsoleJson.object;
import static dev.cloudfl4re.monokit.console.ConsoleWidgets.*;

import arc.scene.Group;
import arc.scene.ui.Slider;
import arc.util.Align;
import java.util.Locale;
import net.minecraft.network.chat.Component;

final class ConsoleShowPanel {
    private final ConsoleView view;
    private final ConsoleWidgets ui;
    private final Group body;
    private ConsoleData.Show active;
    private Slider progress;
    private int pendingSeek = -1;

    ConsoleShowPanel(ConsoleView view, ConsoleWidgets ui, Group body) {
        this.view = view;
        this.ui = ui;
        this.body = body;
    }

    static String label(String key) {
        return Component.translatable("monokit_console.show." + key).getString();
    }

    void build() {
        var shows = view.data.shows(view.stageId);
        surface(body, 16, 36, 496, 688, PANEL_BOX);
        surface(body, 524, 36, 780, 688, PANEL_BOX);
        ui.text(body, label("library"), 40, 666, 440, 34, 1.1f, INK, Align.left);
        var list = ui.scroll(body, 32, 54, 464, 596, shows.size() * 76);
        float y = list.height();
        for (var show : shows) {
            y -= 76;
            surface(list.content(), 0, y + 6, 452, 68, CARD_BOX);
            ui.text(list.content(), show.name(), 14, y + 38, 264, 24, .96f, INK, Align.left);
            ui.text(list.content(), time(show.durationMs()) + "   " + show.id(), 14, y + 13, 262, 20, .74f, SECONDARY, Align.left);
            if (show.active()) {
                active = show;
                ui.text(list.content(), label(show.status()), 286, y + 22, 150, 34, .9f, OK, Align.center);
            } else {
                ui.button(list.content(), label("play"), 286, y + 23, 72, 34,
                        () -> send(show, "play"), NEVER, view::canEditStage, true, false);
                ui.button(list.content(), label("delete"), 366, y + 23, 72, 34,
                        () -> view.actions.confirm("show:" + show.stageId() + ":" + show.id(), label("confirm"),
                                () -> send(show, "delete")), NEVER, view::canEditStage, false, false);
            }
        }
        if (active == null) {
            String hint = !view.canEditStage() ? "bind" : shows.isEmpty() ? "upload" : "choose";
            ui.text(body, label(hint), 550, 360, 728, 44, 1f, SECONDARY, Align.center);
            return;
        }
        ui.text(body, label(active.status()), 568, 640, 686, 30, .96f, OK, Align.left);
        ui.text(body, active.name(), 568, 578, 686, 50, 1.52f, INK, Align.left);
        var clock = ui.text(body, "", 568, 472, 686, 58, 1.62f, INK, Align.center);
        ui.bind(() -> setText(clock, time(view.data.position(active)) + " / " + time(active.durationMs())));
        progress = ui.slider(body, label("progress"), 0, active.durationMs(), 1, 568, 414, 686,
                () -> view.data.position(active), ms -> time((int) ms), ms -> pendingSeek = (int) ms, view::canEditStage);
        boolean playing = "playing".equals(active.status());
        String action = playing ? "pause" : "play";
        ui.button(body, label(playing ? "pause" : "ended".equals(active.status()) ? "replay" : "resume"),
                682, 322, 144, 46, () -> send(active, action), NEVER, view::canEditStage, true, false);
        ui.button(body, label("restart"), 838, 322, 144, 46, () -> send(active, "play", "timeMs", 0),
                NEVER, view::canEditStage, false, false);
        ui.button(body, label("stop"), 994, 322, 144, 46, () -> send(active, "stop"),
                NEVER, view::canEditStage, false, false);
        ui.text(body, label("back"), 568, 226, 328, 26, .88f, SECONDARY, Align.left);
        ui.text(body, label("forward"), 926, 226, 328, 26, .88f, SECONDARY, Align.right);
        int x = 568;
        for (int delta : new int[]{-10000, -1000, -100, -10, 10, 100, 1000, 10000}) {
            String title = (delta > 0 ? "+" : "") + (Math.abs(delta) >= 1000 ? delta / 1000 + "s" : delta + "ms");
            ui.button(body, title, x, 172, 78, 40, () -> send(active, "nudge", "deltaMs", delta),
                    NEVER, view::canEditStage, false, false);
            x += delta == -10 ? 98 : 85;
        }
        ui.text(body, label("hint"), 568, 76, 686, 32, .84f, SECONDARY, Align.center);
    }

    void update() {
        if (pendingSeek >= 0 && !progress.isDragging()) {
            send(active, "seek", "timeMs", pendingSeek);
            pendingSeek = -1;
        }
    }

    private void send(ConsoleData.Show show, String op) { send(show, op, null, 0); }

    private void send(ConsoleData.Show show, String op, String field, int value) {
        var data = object("stageId", show.stageId(), "id", show.id());
        if (field != null) data.addProperty(field, value);
        view.actions.send("show." + op, data);
    }

    private static String time(int ms) {
        return String.format(Locale.ROOT, "%02d:%02d.%03d", ms / 60000, ms / 1000 % 60, ms % 1000);
    }
}

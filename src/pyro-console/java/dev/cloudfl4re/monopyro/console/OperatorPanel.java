package dev.cloudfl4re.monopyro.console;

import arc.scene.Group;
import arc.scene.ui.TextButton;
import arc.util.Align;
import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.Parameter;
import dev.cloudfl4re.monopyro.api.ShowMode;
import java.util.Locale;
import java.util.function.BooleanSupplier;

import static dev.cloudfl4re.monopyro.console.ConsoleWidgets.*;
import static dev.cloudfl4re.monopyro.console.Lang.t;
import static dev.cloudfl4re.monopyro.console.ShowColumns.INNER;
import static dev.cloudfl4re.monopyro.console.ShowColumns.PADDING;

final class OperatorPanel {
    private static final int HALF = (INNER - 6) / 2;

    private final DeskPanel panel;
    private final ConsoleWidgets ui;
    private final Group body;

    OperatorPanel(DeskPanel panel, ConsoleWidgets ui, Group body) {
        this.panel = panel;
        this.ui = ui;
        this.body = body;
    }

    void build() {
        for (var kind : ShowColumns.ORDER) column(kind);
        int stopX = PanelMount.WIDTH - 16 - PADDING - INNER;
        surface(body, 16, 36, PanelMount.WIDTH - 32, 82, PANEL_BOX);
        ui.text(body, t("live_scope"), 40, 80, stopX - 64, 22, .94f, INK, Align.left);
        ui.text(body, t("stop_tip"), 40, 51, stopX - 64, 20, .82f, SECONDARY, Align.left);
        key(t("stop_all"), stopX, 50, INNER, 54, 0xff7373,
                () -> panel.perform(null, "stop_all", null), () -> !panel.busy && panel.selection.hasBoundStage());
    }

    private void column(DeviceKind kind) {
        int left = ShowColumns.left(kind);
        int x = left + PADDING;
        int right = x + INNER - HALF;
        int barWidth = INNER - 24;
        int accent = ShowColumns.accent(kind);
        surface(body, left, 130, ShowColumns.WIDTH, 642, PANEL_BOX);
        int count = ShowColumns.heading(panel, ui, body, kind, 718);
        BooleanSupplier enabled = () -> !panel.busy && panel.selection.hasBoundStage() && count > 0;
        surface(body, x, 637, INNER, 64, WELL_BOX);
        var status = ui.text(body, "", x + 12, 663, HALF - 12, 24, .80f, INK, Align.left);
        var progress = ui.text(body, "", right, 663, HALF - 12, 24, .76f, SECONDARY, Align.right);
        surface(body, x + 12, 649, barWidth, 4, ConsoleDrawables.solid(BORDER, 2));
        var bar = surface(body, x + 12, 649, barWidth, 4, ConsoleDrawables.solid(accent, 2));
        key(t("fire"), x, 550, INNER, 70, accent,
                () -> panel.perform(kind, "fire", null), enabled);
        ui.button(body, t("hold." + kind.name().toLowerCase(Locale.ROOT)), x, 492, INNER, 46,
                () -> {
                    if (panel.session.show(panel.selection.stageId, kind).mode() == ShowMode.HOLD) panel.perform(kind, "stop", null);
                    else panel.perform(kind, "start", ShowMode.HOLD);
                }, () -> panel.session.show(panel.selection.stageId, kind).mode() == ShowMode.HOLD, enabled, false, false);
        ui.text(body, t("flow"), x, 442, 40, 24, .84f, INK, Align.left);
        var timing = ui.text(body, "", x + 40, 442, INNER - 40, 24, .74f, SECONDARY, Align.right);
        direction(kind, ShowMode.FORWARD, x, 381, enabled);
        direction(kind, ShowMode.REVERSE, right, 381, enabled);
        direction(kind, ShowMode.CENTER_OUT, x, 319, enabled);
        direction(kind, ShowMode.CENTER_IN, right, 319, enabled);
        var loop = ui.button(body, t("loop_off"), x, 258, INNER, 46,
                () -> panel.perform(kind, "loop", null),
                () -> panel.session.show(panel.selection.stageId, kind).loop(), enabled, false, false);
        surface(body, x, 230, INNER, 1, ConsoleDrawables.solid(BORDER, 0));
        ui.button(body, t("stop"), x, 151, INNER, 56,
                () -> panel.perform(kind, "stop", null), NEVER,
                () -> enabled.getAsBoolean() && panel.session.show(panel.selection.stageId, kind).mode() != ShowMode.IDLE, false, false);
        ui.bind(() -> {
            var state = panel.session.show(panel.selection.stageId, kind);
            boolean running = state.mode() != ShowMode.IDLE;
            String label = count == 0 ? t("offline") : modeName(state.mode());
            setText(status, label);
            status.setColor(color(running ? accent : SECONDARY));
            var settings = state.timing();
            String step = state.mode().flow() ? t("page", state.step(), state.count())
                    : state.mode() == ShowMode.HOLD && kind == DeviceKind.FIREWORK
                    ? t("repeat_rate", Parameter.format(settings.repeatTicks() / 20.0)) : "";
            setText(progress, step);
            bar.visible = running;
            bar.setWidth(barWidth * (state.count() == 0 ? 1 : state.step() / (float) state.count()));
            setText(timing, t("flow_rate", Parameter.format(settings.halfStepsPerSecond() / 2.0),
                    Parameter.format(settings.gapTicks() / 20.0)));
            String labelLoop = t(state.loop() ? "loop_on" : "loop_off");
            if (!labelLoop.contentEquals(loop.getText())) loop.setText(labelLoop);
        });
    }

    private static String modeName(ShowMode mode) {
        return t("mode." + mode.name().toLowerCase(Locale.ROOT));
    }

    private void direction(DeviceKind kind, ShowMode mode, int x, int y, BooleanSupplier enabled) {
        ui.button(body, modeName(mode), x, y, HALF, 50,
                () -> panel.perform(kind, "start", mode),
                () -> panel.session.show(panel.selection.stageId, kind).mode() == mode, enabled, false, false);
    }

    private void key(String label, int x, int y, int width, int height, int accent,
                     Runnable click, BooleanSupplier enabled) {
        var button = ConsoleDrawables.actionButton(label, ui.scene.getStyle(TextButton.TextButtonStyle.class),
                accent, accent, accent, accent, INK, DARK, DARK, MUTED, 1, 10,
                false, true, 1.06f, Align.center, false);
        add(body, button, x, y, width, height).clicked(() -> {
            if (enabled.getAsBoolean()) click.run();
        });
        ui.bind(() -> button.setDisabled(!enabled.getAsBoolean()));
    }
}

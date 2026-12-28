package dev.cloudfl4re.monopyro.console;

import arc.scene.Group;
import arc.util.Align;
import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.Parameter;
import dev.cloudfl4re.monopyro.api.ShowTiming;
import java.util.function.ToIntFunction;

import static dev.cloudfl4re.monopyro.console.ConsoleWidgets.*;
import static dev.cloudfl4re.monopyro.console.Lang.t;
import static dev.cloudfl4re.monopyro.console.ShowColumns.PADDING;

final class TimingPanel {
    private static final int CARD_WIDTH = ShowColumns.INNER;
    private static final int INNER = CARD_WIDTH - 2 * PADDING;

    private final DeskPanel panel;
    private final ConsoleWidgets ui;
    private final Group body;

    TimingPanel(DeskPanel panel, ConsoleWidgets ui, Group body) {
        this.panel = panel;
        this.ui = ui;
        this.body = body;
    }

    void build() {
        ui.text(body, t("timing"), 32, 715, 640, 36, 1.18f, INK, Align.left);
        ui.button(body, t("back"), PanelMount.WIDTH - 240, 712, 208, 40, () -> panel.page(0), NEVER,
                () -> !panel.busy && panel.selection.hasBoundStage(), false, false);
        for (var kind : ShowColumns.ORDER) {
            int x = ShowColumns.left(kind);
            surface(body, x, 96, ShowColumns.WIDTH, 590, PANEL_BOX);
            ShowColumns.heading(panel, ui, body, kind, 626);
            slider(kind, "speed", 448, 1, 40, 2, ShowTiming::halfStepsPerSecond);
            slider(kind, "gap", 290, 1, 200, 20, ShowTiming::gapTicks);
            if (kind == DeviceKind.FIREWORK) {
                slider(kind, "repeat", 132, 5, 200, 20, ShowTiming::repeatTicks);
            } else {
                ui.text(body, t("hold_tip"), x + PADDING, 204, CARD_WIDTH, 22, .78f, SECONDARY, Align.left);
                ui.text(body, t("duration_tip"), x + PADDING, 166, CARD_WIDTH, 22, .76f, SECONDARY, Align.left);
            }
        }
    }

    private void slider(DeviceKind kind, String field, int y, int min, int max, double scale,
                        ToIntFunction<ShowTiming> get) {
        int x = ShowColumns.left(kind) + PADDING;
        surface(body, x, y, CARD_WIDTH, 138, CARD_BOX);
        x += PADDING;
        ui.text(body, t("timing." + field), x, y + 89, INNER - 52, 28, .8f, INK, Align.left);
        var value = ui.text(body, "", x + INNER - 52, y + 89, 52, 28, .94f, ShowColumns.accent(kind), Align.right);
        ui.text(body, Parameter.format(min / scale), x, y + 13, INNER / 2, 20, .78f, SECONDARY, Align.left);
        ui.text(body, Parameter.format(max / scale), x + INNER / 2, y + 13, INNER / 2, 20, .78f, SECONDARY, Align.right);
        var slider = ui.slider(body, min, max, 1, get.applyAsInt(panel.session.show(panel.selection.stageId, kind).timing()),
                x, y + 48, INNER, raw -> {
                    setText(value, Parameter.format(raw / scale));
                    panel.timing(kind, field, (int) Math.round(raw));
                }, () -> !panel.busy && panel.selection.hasBoundStage());
        ui.bind(() -> {
            if (slider.isDragging()) return;
            int current = get.applyAsInt(panel.session.show(panel.selection.stageId, kind).timing());
            slider.setValue(current, false);
            setText(value, Parameter.format(current / scale));
        });
    }
}

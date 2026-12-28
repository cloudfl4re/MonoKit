package dev.cloudfl4re.monopyro.console;

import arc.scene.Group;
import arc.util.Align;
import static dev.cloudfl4re.monopyro.console.ConsoleWidgets.*;
import static dev.cloudfl4re.monopyro.console.Lang.t;

final class StagePanel {
    private final DeskPanel panel;
    private ConsoleWidgets.Scroll scroll;
    private float savedScroll;
    private String stageName = "";

    StagePanel(DeskPanel panel) {
        this.panel = panel;
    }

    void save() {
        if (scroll != null) {
            savedScroll = scroll.pane().getScrollY();
            scroll = null;
        }
    }

    void build(ConsoleWidgets ui, Group body) {
        ui.text(body, t("stage_title"), 32, 712, 640, 36, 1.18f, INK, Align.left);
        ui.button(body, t("stage_unbind"), 980, 710, 164, 38, () -> panel.bindStage(""),
                NEVER, () -> !panel.busy && panel.selection.hasBoundStage(), false, false);
        ui.button(body, t("stage_back"), 1156, 710, 132, 38, () -> panel.page(0),
                NEVER, () -> !panel.busy, false, false);

        surface(body, 16, 118, 800, 566, PANEL_BOX);
        var name = ui.field(body, stageName, t("stage_name"), 40, 624, 628, 34, 32,
                this::create, () -> !panel.busy);
        name.changed(() -> stageName = name.getText());
        ui.button(body, t("stage_create"), 680, 624, 120, 34, () -> create(name.getText()),
                NEVER, () -> !panel.busy, true, false);

        var list = panel.session.directory.stageList;
        scroll = ui.scroll(body, 44, 140, 752, 468, list.size() * 44 + 12);
        var rows = scroll.content();
        if (list.isEmpty()) {
            ui.text(rows, t("stage_empty"), 12, scroll.height() - 52, 720, 28, .88f, SECONDARY, Align.left);
        }
        float y = scroll.height() - 6;
        for (var stage : list) {
            y -= 44;
            ui.text(rows, t("stage_row", stage.name(), stage.count()), 12, y + 8, 422, 28);
            ui.button(rows, t("stage_bind"), 450, y + 8, 84, 28, () -> panel.bindStage(stage.id()),
                    () -> panel.selection.stageId.equals(stage.id()), () -> !panel.busy, false, false);
            ui.button(rows, t("stage_binder"), 542, y + 8, 120, 28,
                    () -> panel.sendStage("stage_binder", stage.id(), ""), NEVER, () -> !panel.busy, false, false);
            ui.button(rows, t("delete_short"), 670, y + 8, 56, 28, () -> {
                if (panel.confirm("stage/" + stage.id(), stage.name())) panel.sendStage("stage_delete", stage.id(), "");
            }, NEVER, () -> !panel.busy, false, false);
        }
        scroll.pane().validate();
        scroll.pane().setScrollY(Math.clamp(savedScroll, 0f, Math.max(0f, scroll.pane().getMaxY())));
        scroll.pane().updateVisualScroll();

        details(ui, body);
        surface(body, 16, 36, PanelMount.WIDTH - 32, 66, CARD_BOX);
        ui.text(body, t("stage_usage"), 40, 52, PanelMount.WIDTH - 80, 34, .90f, INK, Align.left);
    }

    private void create(String text) {
        if (text.isBlank()) {
            panel.note(t("stage_name_required"), true);
            return;
        }
        panel.sendStage("stage_create", "", text);
        stageName = "";
        panel.refresh();
    }

    private void details(ConsoleWidgets ui, Group body) {
        var state = panel.selection;
        surface(body, 844, 118, 460, 566, PANEL_BOX);
        ui.text(body, t("stage_current"), 876, 624, 396, 34, 1.04f, INK, Align.left);
        if (!state.hasBoundStage()) {
            ui.text(body, t("desk_unbound"), 876, 574, 396, 28, .94f, WARN, Align.left);
            ui.text(body, t("stage_pick"), 876, 534, 396, 24, .84f, SECONDARY, Align.left);
            return;
        }
        String id = state.stageId;
        String current = state.boundStageName();
        var name = ui.field(body, current, t("stage_name"), 876, 570, 294, 36, 64, text -> {
            if (!text.isBlank() && !text.strip().equals(current)) panel.sendStage("stage_rename", id, text);
        }, () -> !panel.busy);
        name.changed(ui::refresh);
        ui.button(body, t("rename"), 1182, 570, 90, 36, () -> panel.sendStage("stage_rename", id, name.getText()),
                NEVER, () -> !panel.busy && !name.getText().isBlank() && !name.getText().strip().equals(current), false, false);

        var devices = panel.session.directory.devicesInStage(id);
        ui.text(body, t("inventory"), 876, 494, 250, 28, .96f, INK, Align.left);
        ui.text(body, t("loaded", devices.size()), 1136, 494, 136, 28, .84f, SECONDARY, Align.right);
        int y = 436;
        for (var kind : ShowColumns.ORDER) {
            long count = devices.stream().filter(d -> d.kind() == kind).count();
            surface(body, 876, y, 396, 40, CARD_BOX);
            surface(body, 892, y + 10, 4, 20, ConsoleDrawables.solid(ShowColumns.accent(kind), 2));
            ui.text(body, Lang.device(kind), 910, y + 6, 220, 28);
            ui.text(body, t("unit_count", count), 1148, y + 6, 108, 28, .84f, SECONDARY, Align.right);
            y -= 54;
        }
    }
}

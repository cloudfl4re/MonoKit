package dev.cloudfl4re.monopyro.console;

import arc.scene.Group;
import arc.scene.ui.TextField;
import arc.util.Align;
import dev.cloudfl4re.monopyro.api.DeskPose;
import net.minecraft.nbt.CompoundTag;

import static dev.cloudfl4re.monopyro.console.ConsoleWidgets.*;
import static dev.cloudfl4re.monopyro.console.Lang.t;

final class LayoutList {
    private final DeskPanel panel;
    private ConsoleWidgets.Scroll scroll;
    private float savedScroll;

    LayoutList(DeskPanel panel) {
        this.panel = panel;
    }

    void build(ConsoleWidgets ui, Group body) {
        var slots = panel.session.layouts;
        if (!slots.containsKey(panel.selection.layout)) {
            panel.selection.layout = slots.isEmpty() ? 0 : slots.keySet().iterator().next();
        }
        int chosen = panel.selection.layout;

        surface(body, 16, 36, 800, 640, PANEL_BOX);
        surface(body, 844, 36, 460, 640, PANEL_BOX);

        ui.text(body, t("new_label"), 40, 630, 300, 28, 1.04f, INK, Align.left);
        TextField newName = ui.field(body, panel.deskField, t("layout_example"),
                40, 578, 608, 34, 24, text -> {
                    panel.deskField = text;
                    if (slots.size() < 8) panel.createLayout();
                }, () -> !panel.busy && slots.size() < 8);
        newName.changed(() -> panel.deskField = newName.getText());
        ui.button(body, t("new_layout"), 660, 578, 132, 34, panel::createLayout,
                NEVER, () -> !panel.busy && slots.size() < 8, true, false);
        if (slots.size() >= 8) {
            ui.text(body, t("layout_limit"), 40, 548, 420, 20, .78f, WARN, Align.left);
        }

        ui.text(body, t("saved"), 40, 514, 420, 24, .96f, INK, Align.left);
        ui.text(body, t("usage", slots.size()), 656, 514, 136, 24, .84f, SECONDARY, Align.right);

        scroll = ui.scroll(body, 44, 56, 752, 446, slots.size() * 48 + 12);
        if (slots.isEmpty()) {
            ui.text(scroll.content(), t("make_first"), 12, scroll.height() - 52, 720, 24, .92f, SECONDARY, Align.center);
            ui.text(scroll.content(), t("make_help"), 12, scroll.height() - 84, 720, 22, .80f, MUTED, Align.center);
        } else {
            float rowY = scroll.height() - 6;
            for (var entry : slots.entrySet()) {
                rowY -= 48;
                int slot = entry.getKey();
                CompoundTag data = entry.getValue();
                boolean visible = data.getBoolean("visible");
                boolean locked = data.getBoolean("locked");
                String label = "#" + slot + "  " + data.getString("name") + "  ·  " + t(visible ? "in_world" : "hidden");
                ui.button(scroll.content(), label, 4, rowY + 6, 448, 34,
                        () -> panel.change(() -> panel.selection.layout = slot, Dashboard.Section.LAYOUTS),
                        () -> slot == chosen, () -> !panel.busy, false, false, Align.left);
                ui.button(scroll.content(), t(visible ? "hide" : "restore"), 460, rowY + 6, 92, 34,
                        () -> panel.layout(slot, visible ? "hide" : "show", ""),
                        NEVER, () -> !panel.busy, false, false);
                ui.button(scroll.content(), t("front"), 560, rowY + 6, 96, 34,
                        () -> panel.layout(slot, "move", ""),
                        NEVER, () -> !panel.busy && visible && !locked, false, false);
                ui.button(scroll.content(), t("delete_short"), 664, rowY + 6, 60, 34, () -> {
                    if (panel.confirm("delete/" + slot, data.getString("name"))) panel.layout(slot, "delete", "");
                }, NEVER, () -> !panel.busy, false, false);
            }
        }
        scroll.pane().validate();
        scroll.pane().setScrollY(Math.clamp(savedScroll, 0f, Math.max(0f, scroll.pane().getMaxY())));
        scroll.pane().updateVisualScroll();

        ui.text(body, t("layout_edit"), 876, 630, 396, 28, 1.04f, INK, Align.left);
        if (chosen > 0 && slots.containsKey(chosen)) {
            details(ui, body, chosen, slots.get(chosen));
        } else {
            ui.text(body, t("no_layout"), 876, 360, 396, 26, .86f, MUTED, Align.center);
        }
        ui.button(body, t("back"), 876, 56, 396, 40,
                () -> panel.change(() -> panel.selection.tab = 0),
                NEVER, () -> !panel.busy, false, false);
    }

    void save() {
        if (scroll != null) savedScroll = scroll.pane().getScrollY();
    }

    private void details(ConsoleWidgets ui, Group body, int chosen, CompoundTag data) {
        var pose = DeskPose.read(data.getCompound("pose"));
        boolean visible = data.getBoolean("visible");
        boolean locked = data.getBoolean("locked");
        String currentName = data.getString("name");

        TextField field = ui.field(body, currentName, t("layout_example"),
                876, 576, 306, 34, 24, text -> {
                    String trimmed = text.strip();
                    if (!trimmed.isEmpty() && !trimmed.equals(currentName)) panel.layout(chosen, "rename_desk", trimmed);
                }, () -> !panel.busy);
        field.changed(ui::refresh);
        ui.button(body, t("rename"), 1190, 576, 82, 34,
                () -> panel.layout(chosen, "rename_desk", field.getText().strip()),
                NEVER, () -> !panel.busy && !field.getText().isBlank() && !field.getText().strip().equals(currentName), false, false);

        surface(body, 876, 502, 396, 58, WELL_BOX);
        ui.text(body, t("position"), 888, 534, 180, 18, .78f, SECONDARY, Align.left);
        ui.text(body, t(locked ? "locked" : "movable"), 1072, 534, 188, 18, .78f, locked ? WARN : OK, Align.right);
        ui.text(body, t("coordinates", Math.round(pose.x()), Math.round(pose.y()), Math.round(pose.z())),
                888, 510, 372, 22, .90f, INK, Align.left);

        ui.button(body, t("private"), 876, 446, 194, 40,
                () -> { if (panel.slot != 0) panel.send("screen"); },
                () -> panel.slot == 0, () -> !panel.busy && panel.slot != 0, false, false);
        ui.button(body, t("place"), 1078, 446, 194, 40,
                () -> { if (panel.slot == 0) panel.place(); },
                () -> panel.slot != 0, () -> !panel.busy && panel.slot == 0, false, false);

        ui.button(body, t(visible ? "hide_all" : "restore"), 876, 394, 396, 40,
                () -> panel.layout(chosen, visible ? "hide" : "show", ""),
                NEVER, () -> !panel.busy, true, false);

        ui.button(body, t("front"), 876, 342, 194, 40,
                () -> panel.layout(chosen, "move", ""),
                NEVER, () -> !panel.busy && visible && !locked, false, false);
        ui.button(body, t(locked ? "unlock" : "lock"), 1078, 342, 194, 40,
                () -> panel.layout(chosen, "lock", ""),
                () -> locked, () -> !panel.busy && visible, false, false);

        ui.button(body, t("delete_layout"), 876, 290, 396, 40, () -> {
            if (panel.confirm("delete/" + chosen, currentName)) panel.layout(chosen, "delete", "");
        }, NEVER, () -> !panel.busy, false, false);

        ui.text(body, t("layout_grip"), 876, 246, 396, 20, .78f, MUTED, Align.left);
        ui.text(body, t("layout_release"), 876, 224, 396, 20, .78f, MUTED, Align.left);
        ui.text(body, t("remove_tip"), 876, 194, 396, 20, .78f, MUTED, Align.left);
        ui.text(body, t("layout_tip"), 876, 166, 396, 20, .76f, MUTED, Align.left);
    }
}

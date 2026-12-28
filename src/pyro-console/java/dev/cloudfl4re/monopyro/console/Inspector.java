package dev.cloudfl4re.monopyro.console;

import arc.scene.Group;
import arc.scene.ui.Label;
import arc.scene.ui.Slider;
import arc.scene.ui.TextField;
import arc.util.Align;
import dev.cloudfl4re.monopyro.api.BurstShape;
import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.DeviceMount;
import dev.cloudfl4re.monopyro.api.Parameter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static dev.cloudfl4re.monopyro.console.ConsoleWidgets.*;
import static dev.cloudfl4re.monopyro.console.Lang.t;

final class Inspector {
    private record Pose(DeviceMount mount, int tilt) {}
    private static final List<Pose> POSES = List.of(new Pose(DeviceMount.FLOOR, 0), new Pose(DeviceMount.FLOOR, 45),
            new Pose(DeviceMount.WALL, 90), new Pose(DeviceMount.CEILING, 135), new Pose(DeviceMount.CEILING, 180));
    private static final List<Parameter> SLIDERS = List.of(Parameter.LENGTH, Parameter.YAW, Parameter.TILT,
            Parameter.DURATION, Parameter.DIAMETER, Parameter.WIDTH, Parameter.DISSIPATION, Parameter.SPREAD,
            Parameter.FALL, Parameter.LINGER, Parameter.DENSITY, Parameter.LIGHT);

    private final DeskPanel panel;
    private final List<DraftInput> inputs = new ArrayList<>();
    private final EnumSet<DeviceKind> kinds = EnumSet.noneOf(DeviceKind.class);
    private DeviceKind kind;
    private int controlsWidth;
    private Label estimateLabel;
    private ColorEditor colorEditor;

    Inspector(DeskPanel panel) {
        this.panel = panel;
    }

    void clear() {
        inputs.clear();
        kinds.clear();
        estimateLabel = null;
        colorEditor = null;
    }

    void build(ConsoleWidgets ui, Group body) {
        clear();
        var state = panel.selection;
        var devices = state.targets();
        surface(body, 324, 36, 980, 640, PANEL_BOX);

        if (!state.hasBoundStage()) {
            ui.text(body, t("stage_inspector"), 360, 342, 908, 28, 1.0f, SECONDARY, Align.center);
            return;
        }
        if (devices.isEmpty()) {
            ui.text(body, t("pick_left"), 360, 360, 908, 28, 1.0f, SECONDARY, Align.center);
            ui.text(body, t("select_help"), 360, 326, 908, 24, .84f, MUTED, Align.center);
            return;
        }

        kind = devices.getFirst().kind();
        for (var device : devices) kinds.add(device.kind());
        boolean mixed = kinds.size() > 1;
        boolean canColor = kinds.stream().allMatch(Parameter.COLOR::applies);
        controlsWidth = canColor ? 440 : 924;

        String original = devices.size() == 1 ? devices.getFirst().name() : "";
        TextField renameField = ui.field(body, original, t("rename_hint"),
                336, 632, 176, 32, 32, this::rename, () -> !panel.busy);
        ui.button(body, t("rename"), 518, 632, 68, 32,
                () -> rename(renameField.getText()),
                NEVER, () -> !panel.busy, false, false);

        String badge = (mixed ? t("mixed") : Lang.device(kind)) + " · " + t("unit_count", devices.size());
        ui.text(body, badge, 598, 636, 436, 24, .84f, SECONDARY, Align.left);
        String mount = state.varies(Parameter.MOUNT) ? t("varies") : t("mount." + state.value(Parameter.MOUNT, kind));
        ui.text(body, t("param.mount", mount), 1040, 636, 236, 24, .84f, SECONDARY, Align.right);

        surface(body, 336, 48, controlsWidth + 32, 572, CARD_BOX);
        ui.text(body, t("inspector"), 352, 588, 88, 22, .94f, INK, Align.left);
        estimateLabel = ui.text(body, "", 444, 588, controlsWidth - 92, 22, .78f, SECONDARY, Align.right);

        presets(ui, body);
        var rows = SLIDERS.stream().filter(key -> kinds.stream().allMatch(key::applies)).toList();
        int stepY = switch (rows.size()) {
            case 8 -> 56;
            case 7 -> 62;
            case 6 -> 68;
            default -> 76;
        };
        int rowY = 464;
        for (var key : rows) {
            number(ui, body, key, rowY);
            rowY -= stepY;
        }
        estimate();

        if (!mixed && kind == DeviceKind.FIREWORK) {
            ui.text(body, t("shape_label"), 352, rowY + 34, 180, 20, .82f, SECONDARY, Align.left);
            String current = state.varies(Parameter.SHAPE) ? "" : state.value(Parameter.SHAPE, kind);
            var shapes = BurstShape.values();
            int gap = 6;
            int w = (440 - (shapes.length - 1) * gap) / shapes.length;
            for (int i = 0; i < shapes.length; i++) {
                var shape = shapes[i];
                ui.button(body, t("shape." + shape.id()), 352 + i * (w + gap), rowY, w, 30,
                        () -> panel.change(() -> state.patch.putString("shape", shape.id()), Dashboard.Section.INSPECTOR),
                        () -> shape.id().equals(current), () -> !panel.busy, false, false);
            }
        } else if (mixed) {
            int tipY = rowY + 20;
            ui.text(body, t("mixed_tip"), 352, tipY, controlsWidth, 22, .80f, MUTED, Align.left);
            ui.text(body, t("shared"), 352, tipY - 26, controlsWidth, 22, .80f, MUTED, Align.left);
        } else if (kind == DeviceKind.FLAME || kind == DeviceKind.TRIPLE_FLAME) {
            ui.text(body, t("flame_tip"), 352, 76, controlsWidth, 22, .80f, MUTED, Align.left);
        }

        if (canColor) {
            colorEditor = new ColorEditor(panel, ui, body, kind, mixed);
            inputs.add(colorEditor.build());
        }
    }

    boolean hasTargets() {
        return !inputs.isEmpty();
    }

    boolean validate() {
        boolean invalid = false;
        for (int i = 0; i < inputs.size(); i++) invalid |= inputs.get(i).invalid();
        return invalid;
    }

    void syncActions(boolean pendingSave, boolean invalid) {
        if (colorEditor != null) colorEditor.updateSummary(pendingSave, invalid);
    }

    private void rename(String name) {
        if (!panel.selection.selected().isEmpty()) panel.send("rename", name);
    }

    private void presets(ConsoleWidgets ui, Group body) {
        var state = panel.selection;
        float poseStep = (controlsWidth + 4f) / POSES.size();
        for (int i = 0; i < POSES.size(); i++) {
            Pose pose = POSES.get(i);
            String mount = pose.mount().getSerializedName();
            String tilt = Integer.toString(pose.tilt());
            ui.button(body, t("pose." + tilt), 352 + i * poseStep, 556, poseStep - 4, 24,
                    () -> panel.change(() -> {
                        state.patch.putString(Parameter.MOUNT.key(), mount);
                        state.patch.putString(Parameter.TILT.key(), tilt);
                    }, Dashboard.Section.INSPECTOR),
                    () -> !state.varies(Parameter.MOUNT) && !state.varies(Parameter.TILT)
                            && mount.equals(state.value(Parameter.MOUNT, kind)) && tilt.equals(state.value(Parameter.TILT, kind)),
                    () -> !panel.busy, false, false).getLabel().setFontScale(.76f);
        }
        float yawStep = (controlsWidth + 4f) / 4;
        for (int i = 0; i < 4; i++) {
            int yaw = i * 90;
            ui.button(body, t("heading", t("dir." + i * 2), yaw), 352 + i * yawStep, 528, yawStep - 4, 24,
                    () -> panel.change(() -> state.patch.putString(Parameter.YAW.key(), Integer.toString(yaw)),
                            Dashboard.Section.INSPECTOR),
                    () -> !state.varies(Parameter.YAW) && Double.parseDouble(state.value(Parameter.YAW, kind)) % 360 == yaw,
                    () -> !panel.busy, false, false);
        }
    }

    private void number(ConsoleWidgets ui, Group body, Parameter key, int rowY) {
        var state = panel.selection;
        double min = kinds.stream().mapToDouble(key::min).max().orElseThrow();
        double max = kinds.stream().mapToDouble(key::max).min().orElseThrow();
        String raw = state.value(key, kind);
        double value = Double.parseDouble(raw);
        String low = Parameter.format(min), high = Parameter.format(max);

        String label = "param." + key.key();
        if (key == Parameter.DENSITY) {
            if (kinds.size() > 1) label = "param.density.mixed";
            else if (kind == DeviceKind.CONFETTI) label = "param.density.confetti";
            else if (kind == DeviceKind.SPARK) label = "param.density.spark";
        } else if (key == Parameter.SPREAD) {
            if (kinds.size() > 1) label = "param.spread.mixed";
            else if (kind == DeviceKind.TRIPLE_FLAME) label = "param.spread.triple_flame";
        } else if (key == Parameter.LIGHT && kinds.contains(DeviceKind.SPARK)) {
            label = kinds.size() > 1 ? "param.light.mixed" : "param.light.spark";
        }
        ui.text(body, t(label), 352, rowY + 34, 196, 18, .82f, INK, Align.left);
        int right = 352 + controlsWidth;
        Label rangeLabel = ui.text(body, low + " - " + high, right - 240, rowY + 34, 148, 18, .76f, MUTED, Align.right);
        Label errorLabel = ui.text(body, t("range", low, high), right - 240, rowY + 34, 240, 18, .76f, OFF, Align.right);
        rangeLabel.visible(() -> !errorLabel.visible);

        TextField field = ui.field(body, state.varies(key) ? "" : raw, t("varies"),
                right - 84, rowY + 2, 84, 28, 8, null, () -> !panel.busy);
        field.setAlignment(Align.center);

        var control = new NumberControl(key, ui, field, errorLabel, min, max);
        control.slider = ui.slider(body, min, max, key.step, Math.clamp(value, min, max),
                352, rowY + 6, controlsWidth - 92, control::slide, () -> !panel.busy);
        inputs.add(control.draft);
    }

    private void estimate() {
        if (estimateLabel == null) return;
        var state = panel.selection;
        String hText;
        if (state.varies(Parameter.LENGTH) || state.varies(Parameter.TILT)) {
            hText = t("height_mixed");
        } else {
            double length = Double.parseDouble(state.value(Parameter.LENGTH, kind));
            double tilt = Double.parseDouble(state.value(Parameter.TILT, kind));
            String label = tilt == 0 ? "height.up" : tilt < 90 ? "height.rising" : tilt == 90 ? "height.level"
                    : tilt < 180 ? "height.falling" : "height.down";
            double distance = tilt == 90 ? length : Math.abs(length * Math.cos(Math.toRadians(tilt)));
            hText = t(label, Parameter.format(distance));
        }
        String dText;
        if (state.varies(Parameter.YAW)) {
            dText = t("direction_mixed");
        } else {
            double yaw = Double.parseDouble(state.value(Parameter.YAW, kind));
            dText = t("direction", t("dir." + Math.round(yaw / 45) % 8));
        }
        setText(estimateLabel, hText + " · " + dText);
    }

    private final class NumberControl {
        private final Parameter key;
        private final ConsoleWidgets ui;
        private final DraftInput draft;
        private Slider slider;

        NumberControl(Parameter key, ConsoleWidgets ui, TextField field, Label error, double min, double max) {
            this.key = key;
            this.ui = ui;
            draft = new DraftInput(ui.scene, field, error, raw -> {
                String normalized = key.normalize(raw, min, max);
                double value = Double.parseDouble(normalized);
                slider.setValue((float) value, false);
                apply(normalized);
                return normalized;
            });
        }

        void slide(double value) {
            var raw = Parameter.format(value);
            draft.show(raw);
            apply(raw);
        }

        private void apply(String raw) {
            panel.selection.patch.putString(key.key(), raw);
            if (key == Parameter.TILT || key == Parameter.YAW) ui.refresh();
            estimate();
            panel.draft();
        }
    }
}

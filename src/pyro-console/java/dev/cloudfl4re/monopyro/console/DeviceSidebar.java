package dev.cloudfl4re.monopyro.console;

import arc.scene.Group;
import arc.scene.event.Touchable;
import arc.util.Align;
import com.github.squi2rel.arc.backend.minecraft.ArcRuntime;
import dev.cloudfl4re.monopyro.api.DeviceInfo;
import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.Parameter;
import dev.cloudfl4re.monopyro.api.Settings;
import dev.cloudfl4re.monopyro.api.Tags;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static dev.cloudfl4re.monopyro.console.ConsoleWidgets.*;
import static dev.cloudfl4re.monopyro.console.Lang.t;

final class DeviceSidebar {
    private static final int ROW_HEIGHT = 36;
    private record Mounted(Group group, ConsoleWidgets controls, ConsoleDrawables.ActionButton nameBtn, DeviceInfo device) {}

    private final DeskPanel panel;
    private final Map<Integer, Mounted> mounted = new HashMap<>();
    private List<DeviceInfo> rows = List.of();
    private ConsoleWidgets.Scroll scroll;
    private int viewHeight = 580;
    private int first = -1, end = -1;
    private float savedScroll;
    private UUID pendingScroll;

    DeviceSidebar(DeskPanel panel) {
        this.panel = panel;
    }

    void build(ConsoleWidgets ui, Group parent) {
        mounted.clear();
        first = end = -1;
        var state = panel.selection;
        var directory = panel.session.directory;
        rows = state.filtered();
        Set<UUID> selected = state.selected();

        surface(parent, 16, 36, 296, 640, PANEL_BOX);
        if (!state.hasBoundStage()) {
            scroll = null;
            ui.text(parent, t("desk_unbound"), 28, 372, 272, 26, .94f, SECONDARY, Align.center);
            ui.button(parent, t("stage_go"), 64, 316, 200, 36, () -> panel.page(4),
                    NEVER, () -> !panel.busy, true, false);
            return;
        }
        boolean all = !rows.isEmpty() && rows.stream().limit(Tags.MAX_SELECTION).allMatch(d -> selected.contains(d.id()));
        ui.button(parent, t(all ? "unselect_all" : "select_all_kind"), 28, 632, 136, 32, () -> {
            if (all) panel.changeSelection(state::clear);
            else {
                panel.changeSelection(state::all);
                if (rows.size() > Tags.MAX_SELECTION) panel.note(t("select_limit"), true);
            }
        }, () -> all, () -> !panel.busy && !rows.isEmpty(), false, false);
        ui.button(parent, t("clear_short"), 170, 632, 58, 32,
                () -> panel.changeSelection(state::clear),
                NEVER, () -> !panel.busy && (!selected.isEmpty() || !state.groupNames.isEmpty()), false, false);
        int total = directory.devicesInStage(state.stageId).size();
        String countText = rows.size() == total
                ? t("unit_count", rows.size())
                : rows.size() + "/" + total;
        ui.text(parent, countText, 232, 636, 68, 24, .80f, SECONDARY, Align.right);

        long hidden = selected.size() - rows.stream().filter(d -> selected.contains(d.id())).count();
        if (hidden > 0) {
            surface(parent, 24, 600, 280, 24, WELL_BOX);
            ui.text(parent, t("outside", hidden), 32, 602, 264, 20, .76f, INK, Align.left);
            viewHeight = 548;
        } else {
            viewHeight = 580;
        }

        scroll = ui.scroll(parent, 24, 44, 280, viewHeight, rows.size() * ROW_HEIGHT + 12);
        if (rows.isEmpty()) {
            boolean unloaded = total == 0;
            ui.text(scroll.content(), t(unloaded ? "no_devices" : "no_results"),
                    8, scroll.height() - 60, 256, 24, .82f, SECONDARY, Align.center);
            if (unloaded) {
                ui.text(scroll.content(), t("no_devices_tip"),
                        8, scroll.height() - 90, 256, 22, .76f, MUTED, Align.center);
            } else {
                ui.button(scroll.content(), t("unfilter"), 66, scroll.height() - 104, 140, 32, () -> panel.change(() -> {
                    state.filter = state.page = 0;
                    state.search = "";
                }), NEVER, () -> !panel.busy, false, false);
            }
        }
        scroll.pane().validate();
        if (pendingScroll != null) {
            UUID target = pendingScroll;
            pendingScroll = null;
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i).id().equals(target)) {
                    savedScroll = Math.max(0f, i * ROW_HEIGHT - viewHeight * 0.35f);
                    break;
                }
            }
        }
        scroll.pane().setScrollY(Math.clamp(savedScroll, 0f, Math.max(0f, scroll.pane().getMaxY())));
        scroll.pane().updateVisualScroll();
        update();
    }

    void save() {
        if (scroll != null) savedScroll = scroll.pane().getScrollY();
    }

    void resetScroll() {
        scroll = null;
        pendingScroll = null;
        savedScroll = 0f;
    }

    void scrollTo(UUID id) {
        if (id == null) return;
        pendingScroll = id;
        if (rows.isEmpty() || scroll == null) return;
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).id().equals(id)) {
                pendingScroll = null;
                savedScroll = Math.max(0f, i * ROW_HEIGHT - viewHeight * 0.35f);
                scroll.pane().setScrollY(Math.clamp(savedScroll, 0f, Math.max(0f, scroll.pane().getMaxY())));
                scroll.pane().updateVisualScroll();
                return;
            }
        }
    }

    void refresh() {
        for (var entry : mounted.values()) entry.controls.refresh();
    }

    String hoveredHint() {
        for (var entry : mounted.values()) {
            if (entry.nameBtn.isOver()) {
                var d = entry.device;
                String name = panel.session.directory.stages.get(d.stageId());
                String stage = name == null ? t("stage_unbound") : t("stage_bound", name);
                return String.join(" · ", stage, Directory.displayName(d), Lang.device(d.kind()), d.pos().toShortString());
            }
        }
        return "";
    }

    void update() {
        if (scroll == null || rows.isEmpty()) return;
        float offset = Math.max(0, scroll.pane().getVisualScrollY() - 6);
        int nextFirst = Math.max(0, (int) (offset / ROW_HEIGHT) - 2);
        int nextEnd = Math.min(rows.size(), (int) Math.ceil((offset + viewHeight) / ROW_HEIGHT) + 2);
        if (first == nextFirst && end == nextEnd) return;
        first = nextFirst;
        end = nextEnd;
        mounted.entrySet().removeIf(entry -> {
            if (entry.getKey() >= first && entry.getKey() < end) return false;
            entry.getValue().group.remove();
            return true;
        });
        ArcRuntime.withScene(panel.mount.scene, () -> {
            for (int i = first; i < end; i++) {
                if (mounted.containsKey(i)) continue;
                var group = ConsoleDrawables.batchGroup();
                group.setTransform(false);
                group.touchable = Touchable.childrenOnly;
                add(scroll.content(), group, 0, scroll.height() - 6 - (i + 1) * ROW_HEIGHT, 272, ROW_HEIGHT);
                var rowUi = new ConsoleWidgets(panel.mount.scene);
                var device = rows.get(i);
                var nameBtn = renderRow(device, group, rowUi);
                mounted.put(i, new Mounted(group, rowUi, nameBtn, device));
                rowUi.refresh();
            }
        });
    }

    private ConsoleDrawables.ActionButton renderRow(DeviceInfo device, Group parent, ConsoleWidgets ui) {
        var state = panel.selection;
        UUID id = device.id();
        ui.button(parent, "", 2, 6, 24, 24, () -> {
            var current = state.selected();
            boolean checked = current.contains(id);
            if (!checked && current.size() >= Tags.MAX_SELECTION) {
                panel.note(t("select_limit"), true);
                return;
            }
            panel.changeSelection(() -> state.pick(id));
        }, () -> state.selected().contains(id), () -> !panel.busy, false, true);

        int dotRgb = device.settings().color();
        if (dotRgb < 0 || device.kind() == DeviceKind.TRIPLE_FLAME) {
            dotRgb = switch (device.kind()) {
                case FLAME -> Settings.FLAME_COLOR;
                case TRIPLE_FLAME, SPARK -> ShowColumns.accent(device.kind());
                case FIREWORK -> 0xffd170;
                case SMOKE -> 0xe6eef8;
                case CONFETTI -> 0xff6fa8;
            };
        }
        surface(parent, 32, 12, 12, 12, ConsoleDrawables.box(dotRgb, BORDER, 1, 4));

        var nameBtn = ui.button(parent, Directory.displayName(device), 50, 4, 174, 28,
                () -> panel.changeSelection(() -> state.focusSingle(id)),
                () -> state.groupNames.isEmpty() && state.individual.size() == 1 && state.individual.contains(id),
                () -> !panel.busy, false, false, Align.left);

        ui.text(parent, device.settings().value(Parameter.LENGTH), 228, 8, 40, 20, .78f, SECONDARY, Align.right);
        return nameBtn;
    }
}

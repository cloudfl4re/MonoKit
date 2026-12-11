package dev.cloudfl4re.monokit.console;

import static dev.cloudfl4re.monokit.console.ConsoleJson.*;
import static dev.cloudfl4re.monokit.console.ConsoleWidgets.*;

import arc.scene.Group;
import arc.scene.event.Touchable;
import com.github.squi2rel.arc.backend.minecraft.ArcRuntime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class ConsoleSidebar {
    private static final int ROW_HEIGHT = 36, VIEW_HEIGHT = 580;
    private record Row(String key, List<String> members) { boolean group() { return members != null; } }
    private record Mounted(Group group, ConsoleWidgets controls) {}

    private final ConsoleView view;
    private final Map<Integer, Mounted> mounted = new HashMap<>();
    private final List<Row> rows = new ArrayList<>();
    private ConsoleWidgets.Scroll scroll;
    private ConsoleView.Selection selection;
    private int first = -1, end = -1;

    ConsoleSidebar(ConsoleView view) { this.view = view; }

    void build(ConsoleWidgets ui, Group parent) {
        selection = view.selection();
        var fixtures = view.data.fixtures(view.stageId, view.kind);
        surface(parent, 16, 36, 296, 640, PANEL_BOX);
        boolean all = !fixtures.isEmpty() && selection.selected.size() == fixtures.size();
        ui.button(parent, all ? "取消全选" : "全选本类", 28, 632, 204, 32, () -> {
            selection.selected.clear();
            if (!all) fixtures.forEach(f -> selection.selected.add(f.id()));
            selection.focus = "";
            view.selectionChanged();
        }, () -> all, view::canEditStage, false, false);
        ui.text(parent, fixtures.size() + (view.kind.equals("speaker") ? " 台" : view.kind.equals("mic") ? " 支" : " 盏"), 240, 636, 60, 24);
        var groups = new TreeMap<String, List<String>>();
        var singles = new ArrayList<Row>();
        for (var f : fixtures) {
            if (f.group().isEmpty()) singles.add(new Row(f.id(), null));
            else groups.computeIfAbsent(f.group(), ignored -> new ArrayList<>()).add(f.id());
        }
        groups.forEach((group, members) -> {
            rows.add(new Row(group, members));
            if (!selection.collapsed.contains(group)) for (String id : members) rows.add(new Row(id, null));
        });
        rows.addAll(singles);
        scroll = ui.scroll(parent, 24, 44, 280, VIEW_HEIGHT, rows.size() * ROW_HEIGHT + 12);
        if (rows.isEmpty() && view.connected()) {
            String message = view.stageId.isEmpty() ? "未绑定舞台" : switch (view.kind) {
                case "speaker" -> "暂无音响";
                case "mic" -> "暂无麦克风";
                default -> "暂无灯具";
            };
            ui.text(scroll.content(), message, 12, scroll.height() - 44, 244, 24);
        }
        scroll.pane().validate();
        scroll.pane().setScrollY(selection.scroll);
        scroll.pane().updateVisualScroll();
        update();
    }

    void save() { if (scroll != null) selection.scroll = scroll.pane().getScrollY(); }
    void refresh() { mounted.values().forEach(row -> row.controls.refresh()); }

    void update() {
        if (scroll == null || rows.isEmpty()) return;
        float offset = Math.max(0, scroll.pane().getVisualScrollY() - 6);
        int nextFirst = Math.max(0, (int) (offset / ROW_HEIGHT) - 2);
        int nextEnd = Math.min(rows.size(), (int) Math.ceil((offset + VIEW_HEIGHT) / ROW_HEIGHT) + 2);
        if (first == nextFirst && end == nextEnd) return;
        first = nextFirst;
        end = nextEnd;
        mounted.entrySet().removeIf(entry -> {
            if (entry.getKey() >= first && entry.getKey() < end) return false;
            entry.getValue().group.remove();
            return true;
        });
        ArcRuntime.withScene(view.scene, () -> {
            for (int i = first; i < end; i++) {
                if (mounted.containsKey(i)) continue;
                var group = ConsoleDrawables.batchGroup();
                group.setTransform(false);
                group.touchable = Touchable.childrenOnly;
                add(scroll.content(), group, 0, scroll.height() - 6 - (i + 1) * ROW_HEIGHT, 272, ROW_HEIGHT);
                var ui = new ConsoleWidgets(view.scene);
                renderRow(rows.get(i), group, ui);
                mounted.put(i, new Mounted(group, ui));
                ui.refresh();
            }
        });
    }

    private void renderRow(Row row, Group parent, ConsoleWidgets ui) {
        if (row.group()) {
            boolean collapsed = selection.collapsed.contains(row.key);
            ui.button(parent, collapsed ? ">" : "v", 2, 4, 28, 28, () -> {
                if (!selection.collapsed.add(row.key)) selection.collapsed.remove(row.key);
                view.requestRebuild();
            });
            ui.button(parent, row.key + "  " + row.members.size(), 34, 4, 232, 28, () -> {
                if (selection.selected.containsAll(row.members)) selection.selected.removeAll(row.members);
                else selection.selected.addAll(row.members);
                selection.focus = "";
                view.selectionChanged();
            }, () -> selection.selected.containsAll(row.members), ALWAYS, false, false);
            return;
        }
        var f = view.data.fixture(row.key);
        if (f == null) return;
        ui.button(parent, "", 2, 6, 24, 24, () -> {
            if (!selection.selected.add(row.key)) selection.selected.remove(row.key);
            selection.focus = "";
            view.selectionChanged();
        }, () -> selection.selected.contains(row.key), ALWAYS, false, true);
        var dot = ConsoleDrawables.box(MUTED, BORDER, 1, 4);
        surface(parent, 32, 12, 12, 12, dot);
        ui.button(parent, f.name(), 50, 4, 184, 28, () -> {
            selection.selected.clear();
            selection.focus = row.key;
            view.selectionChanged();
        }, () -> selection.selected.isEmpty() && selection.focus.equals(row.key), ALWAYS, false, false);
        var status = ui.text(parent, "", 238, 8, 28, 20);
        ui.bind(() -> {
            var latest = view.data.fixture(row.key);
            if (latest == null) return;
            int color;
            String text;
            if (latest.tabKind().equals("speaker")) {
                boolean enabled = bool(latest.speaker(), "enabled", true);
                String channel = str(latest.speaker(), "channel");
                text = !enabled ? "静" : channel.equals("left") ? "L" : channel.equals("right") ? "R" : "M";
                color = !enabled ? 0x2c2c32 : channel.equals("left") ? 0x38bdf8 : channel.equals("right") ? 0xf59e0b : 0xa78bfa;
            } else if (latest.tabKind().equals("mic")) {
                boolean locked = bool(latest.microphone(), "locked"), enabled = bool(latest.microphone(), "enabled");
                text = locked ? "锁" : !enabled ? "静" : str(latest.microphone(), "activeUserName").isEmpty() ? "待" : "活";
                color = locked ? OFF : enabled ? OK : 0x2c2c32;
            } else {
                boolean enabled = bool(latest.lighting(), "enabled");
                text = enabled ? "开" : "关";
                color = enabled ? (int) num(latest.lighting(), "color", 0xffffff) & 0xffffff : 0x2c2c32;
            }
            dot.setBg(color);
            setText(status, text);
        });
    }
}

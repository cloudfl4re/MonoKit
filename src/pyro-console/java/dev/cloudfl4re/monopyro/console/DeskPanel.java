package dev.cloudfl4re.monopyro.console;

import arc.scene.ui.TextField;
import com.github.squi2rel.arc.backend.minecraft.ArcRuntime;
import dev.cloudfl4re.monopyro.api.DeskPose;
import dev.cloudfl4re.monopyro.api.DeskView;
import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.ShowMode;
import dev.cloudfl4re.monopyro.api.Tags;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import static dev.cloudfl4re.monopyro.console.Dashboard.Section.*;
import static dev.cloudfl4re.monopyro.console.Lang.t;

final class DeskPanel implements AutoCloseable {
    final ConsoleSession session;
    final Selection selection;
    final int slot;
    final PanelMount mount;
    private final Dashboard dashboard;
    boolean locked, busy;
    String title, editor = "", groupField = "", deskField = "";
    String notice = "";
    int noticeId;
    boolean warning;
    private boolean dragging, localEdit, dirty, resetNext, wasDragging;
    private int tick, sentAt, noticeUntil, confirmUntil, autoSaveAt = -1;
    private long revision = -1;
    private CompoundTag lastView;
    private DeskView saving;
    private CompoundTag pendingTiming;
    private DeskPose sentPose;
    private String pendingRemoval = "";
    private String createdStage = "";

    DeskPanel(ConsoleSession session, int slot, CompoundTag data) {
        this.session = session;
        this.slot = slot;
        selection = new Selection(session.directory);
        title = t("private");
        mount = new PanelMount(slot != 0, this::closePanel);
        dashboard = new Dashboard(this);
        if (data != null) apply(data);
    }

    void refresh(Dashboard.Section... sections) { dashboard.refresh(sections); }

    void showChanged() {
        if (selection.tab == 2 || selection.tab == 3) dashboard.refresh(HEADER);
    }

    void directoryChanged(boolean inventory, boolean groups, boolean stages) {
        String previous = selection.stageId;
        boolean changed = selection.directoryChanged();
        if (!selection.stageId.equals(previous)) {
            pendingTiming = null;
            autoSaveAt = -1;
            groupField = "";
            mount.scene.unfocus(mount.root);
        }
        if (!createdStage.isEmpty()) {
            if (!selection.hasBoundStage() && session.directory.stages.containsKey(createdStage)) {
                bindStage(createdStage);
                note(t("done.stage_create", selection.boundStageName()), false);
            }
            createdStage = "";
        }
        if (stages || inventory && selection.tab == 4) {
            refresh();
            return;
        }
        if ((selection.tab == 2 || selection.tab == 3) && inventory) refresh(DEVICES);
        if (selection.tab != 0) return;
        if (inventory || changed) refresh(DEVICES);
        if (groups || changed) refresh(GROUPS);
        if (changed) refresh(INSPECTOR, FOOTER);
    }

    void select(UUID id) {
        flushAutoSave();
        mount.scene.unfocus(mount.root);
        selection.only(id);
        dashboard.scrollTo(id);
        refresh();
    }

    void bindStage(String id) {
        if (busy || selection.stageId.equals(id)) return;
        flushAutoSave();
        mount.scene.unfocus(mount.root);
        groupField = "";
        autoSaveAt = -1;
        createdStage = "";
        dashboard.resetScroll();
        change(() -> selection.bindStage(id));
        if (slot != 0) send("view");
    }

    void apply(CompoundTag data) {
        long next = data.getLong("rev");
        boolean own = revision >= 0 && !resetNext && data.hasUUID("writer") && data.getUUID("writer").equals(session.playerId());
        boolean previousBusy = busy;
        boolean previousLock = locked;
        boolean renamed = !title.equals(data.getString("name"));
        title = data.getString("name");
        revision = next;
        locked = data.getBoolean("locked");
        busy = data.hasUUID("editor") && !session.playerId().equals(data.getUUID("editor"));
        editor = busy ? data.getString("editorName") : "";
        mount.allowDrag(!locked && !busy);
        if (!own || !mount.dragging() && !dragging) {
            sentPose = DeskPose.read(data.getCompound("pose"));
            mount.pose(sentPose);
        }
        var view = data.getCompound("view");
        boolean reload = !own && (resetNext || !view.equals(lastView) || localEdit || dirty);
        lastView = view;
        if (reload) {
            selection.load(DeskView.read(view));
            dirty = localEdit = dragging = false;
            pendingTiming = null;
            autoSaveAt = -1;
            mount.scene.unfocus(mount.root);
        }
        if (reload || previousBusy != busy) refresh();
        else if (renamed || previousLock != locked) refresh(HEADER);
        resetNext = false;
    }

    void changeSelection(Runnable change) {
        if (busy) return;
        flushAutoSave();
        autoSaveAt = -1;
        change(change, GROUPS, DEVICES, INSPECTOR, FOOTER);
    }

    void page(int tab) {
        if (busy || selection.tab == tab) return;
        if (dashboard.invalid()) {
            note(t("invalid_short"), true);
            return;
        }
        flushAutoSave();
        mount.scene.unfocus(mount.root);
        change(() -> selection.tab = tab);
    }

    void change(Runnable change, Dashboard.Section... sections) {
        if (busy) return;
        change.run();
        draft();
        refresh(sections);
    }

    void draft() {
        notice = "";
        pendingRemoval = "";
        dirty = true;
        if (!selection.patch.isEmpty()) scheduleAutoSave();
    }

    private void scheduleAutoSave() {
        if (dashboard.dragging()) autoSaveAt = tick + 6;
        else if (editingText()) autoSaveAt = tick + 12;
        else autoSaveAt = tick + 2;
    }

    private boolean editingText() {
        var focus = mount.scene.getKeyboardFocus();
        return focus instanceof TextField && focus.isDescendantOf(mount.root);
    }

    void flushAutoSave() {
        if (!busy && pendingTiming != null) {
            pendingTiming.putLong("rev", revision);
            pendingTiming.put("view", outgoingView().tag(true));
            session.send(pendingTiming);
            pendingTiming = null;
        }
        if (busy || selection.patch.isEmpty() || selection.selected().isEmpty() || dashboard.invalid()) return;
        if (saving != null && saving.stageId().equals(selection.stageId) && saving.selection().equals(selection.individual)
                && saving.groups().equals(selection.groupNames)
                && saving.patch().equals(selection.patch)) {
            return;
        }
        autoSaveAt = -1;
        send("save");
    }

    boolean saving() { return saving != null; }

    DeskView outgoingView() {
        var view = selection.snapshot();
        if (saving != null && saving.stageId().equals(view.stageId())
                && saving.selection().equals(view.selection()) && saving.groups().equals(view.groups())) {
            for (String key : saving.patch().getAllKeys()) {
                if (saving.patch().getString(key).equals(view.patch().getString(key))) view.patch().remove(key);
            }
        }
        return view;
    }

    void timing(DeviceKind kind, String field, int value) {
        if (busy || !selection.hasBoundStage()) return;
        if (pendingTiming != null && (!pendingTiming.getString("op").equals(field)
                || !pendingTiming.getString("kind").equals(kind.name()))) flushAutoSave();
        pendingTiming = message("timing");
        pendingTiming.putString("stageId", selection.stageId);
        pendingTiming.putString("kind", kind.name());
        pendingTiming.putString("op", field);
        pendingTiming.putInt("value", value);
    }

    void perform(DeviceKind kind, String op, ShowMode mode) {
        if (busy || !selection.hasBoundStage()) return;
        var request = message("perform");
        request.putString("stageId", selection.stageId);
        request.put("view", outgoingView().tag(true));
        request.putString("op", op);
        if (kind != null) request.putString("kind", kind.name());
        if (mode != null) request.putString("mode", mode.name());
        if (op.equals("loop")) request.putBoolean("enabled", !session.show(selection.stageId, kind).loop());
        session.send(request);
    }

    void sendStage(String op, String stageId, String name) {
        if (busy) return;
        mount.scene.unfocus(mount.root);
        var request = message(op);
        request.putString("stageId", stageId);
        request.putString("name", name.strip());
        request.put("view", outgoingView().tag(true));
        session.send(request);
    }

    void send(String op) { send(op, ""); }

    void send(String op, String name) {
        if (busy) return;
        if (op.equals("screen") || op.equals("hide")) flushAutoSave();
        if (op.equals("save") && selection.patch.isEmpty()) return;
        var view = op.equals("save") ? selection.snapshot() : outgoingView();
        if (op.equals("save")) saving = view;
        var request = message(op);
        request.putString("name", name);
        request.put("view", view.tag(true));
        session.send(request);
        dirty = false;
        localEdit = false;
    }

    private CompoundTag message(String op) {
        var request = Tags.action(op);
        request.putInt("slot", slot);
        request.putLong("rev", revision);
        return request;
    }

    void place() {
        flushAutoSave();
        int id = session.rememberedSlot;
        var previous = session.layouts.get(id);
        if (previous != null && !previous.getBoolean("visible")) {
            var packet = Tags.action("show");
            packet.putInt("slot", id);
            packet.putLong("rev", previous.getLong("rev"));
            packet.put("view", outgoingView().tag(true));
            session.send(packet);
        } else createLayout();
    }

    void createLayout() {
        flushAutoSave();
        var packet = Tags.action("new");
        packet.put("pose", nextPlacement().tag());
        packet.putString("name", deskField.isBlank() ? nextTitle() : deskField);
        var view = outgoingView().tag(true);
        if (selection.tab == 1) view.putInt("tab", 0);
        packet.put("view", view);
        session.send(packet);
    }

    private DeskPose nextPlacement() {
        var pose = PanelMount.front(0);
        int n = 0;
        while (session.occupied(pose)) {
            n++;
            pose = PanelMount.front((n % 2 == 0 ? 1 : -1) * ((n + 1) / 2) * 3.55);
        }
        return pose;
    }

    private String nextTitle() {
        int index = 1;
        while (session.layouts.containsKey(index)) index++;
        return t("numbered", index);
    }

    void layout(int id, String op, String value) {
        var data = session.layouts.get(id);
        if (data == null) return;
        var request = Tags.action(op);
        request.putInt("slot", id);
        request.putLong("rev", data.getLong("rev"));
        request.putString("name", value);
        if (op.equals("move")) request.put("pose", PanelMount.front(0).tag());
        session.send(request);
    }

    boolean confirm(String action, String name) {
        if (pendingRemoval.equals(action) && tick < confirmUntil) {
            pendingRemoval = "";
            return true;
        }
        pendingRemoval = action;
        note(t("confirm", Lang.cut(name, 16)), true);
        confirmUntil = noticeUntil;
        return false;
    }

    void error(String text) {
        saving = null;
        autoSaveAt = -1;
        resetNext = true;
        note(text, true);
    }

    void success(CompoundTag data) {
        String op = data.getString("op");
        if (op.startsWith("stage_")) {
            if (op.equals("stage_create") && !selection.hasBoundStage()) {
                String id = data.getString("stageId");
                if (session.directory.stages.containsKey(id)) bindStage(id);
                else createdStage = id;
            }
            note(t("done." + op, data.getString("name")), false);
            return;
        }
        if (op.equals("save")) {
            if (saving != null && saving.stageId().equals(selection.stageId) && saving.selection().equals(selection.individual)
                    && saving.groups().equals(selection.groupNames)) {
                for (String key : saving.patch().getAllKeys()) {
                    if (saving.patch().getString(key).equals(selection.patch.getString(key))) {
                        selection.patch.remove(key);
                    }
                }
            }
            saving = null;
            if (!selection.patch.isEmpty()) scheduleAutoSave();
            return;
        }
        if (op.equals("delete_group")) groupField = "";
        note(t("done." + op, data.getInt("count")), false);
        if (op.equals("delete_group")) refresh(GROUPS);
    }

    void note(String text, boolean error) {
        noticeId++;
        warning = error;
        notice = text;
        noticeUntil = tick + 80;
    }

    void closePanel() {
        flushAutoSave();
        if (slot == 0) session.closeLater();
        else send("hide");
    }

    void tick() {
        tick++;
        mount.resize();
        if (tick >= noticeUntil) notice = "";
        boolean controlDrag = dashboard.dragging();
        if (!controlDrag && pendingTiming != null) flushAutoSave();
        if (wasDragging && !controlDrag && !selection.patch.isEmpty()) autoSaveAt = tick;
        wasDragging = controlDrag;
        if (!busy && !selection.patch.isEmpty()) {
            if (controlDrag) {
                autoSaveAt = tick + 4;
            } else if (!dashboard.invalid() && saving == null) {
                if (autoSaveAt < 0) scheduleAutoSave();
                else if (tick >= autoSaveAt) flushAutoSave();
            }
        }
        if (slot != 0 && !busy) sync();
        if (dashboard.needsBuild() && !mount.dragging() && !controlDrag && !editingText()) {
            ArcRuntime.withScene(mount.scene, dashboard::build);
        }
        dashboard.update();
    }

    private void sync() {
        boolean moving = mount.dragging();
        var pose = mount.pose();
        if (moving || dragging || !locked && !pose.equals(sentPose)) {
            if (!moving || !dragging || tick - sentAt >= 2) {
                var update = message("move");
                update.put("pose", pose.tag());
                update.putBoolean("holding", moving);
                session.send(update);
                sentPose = pose;
                sentAt = tick;
            }
            dragging = moving;
            return;
        }
        var focus = mount.scene.getKeyboardFocus();
        boolean editing = dashboard.dragging() || focus instanceof TextField && focus.isDescendantOf(mount.root);
        if (editing != localEdit || dirty && (!editing || tick - sentAt >= 2) || editing && tick - sentAt >= 20) {
            var request = message("view");
            request.put("view", outgoingView().tag(true));
            request.putBoolean("holding", editing);
            session.send(request);
            dirty = false;
            localEdit = editing;
            sentAt = tick;
        }
    }

    @Override
    public void close() {
        dashboard.dispose();
        mount.close();
    }
}

package dev.cloudfl4re.monopyro.server;

import dev.cloudfl4re.monopyro.api.DeskPose;
import dev.cloudfl4re.monopyro.api.DeskView;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

final class Desk {
    private final int slot;
    private String name;
    private DeskPose pose;
    private DeskView view;
    private boolean locked;
    private boolean visible;
    private UUID editor;
    private String editorName = "";
    private int until;
    private long revision;
    private UUID lastWriter;

    Desk(int slot, String name, DeskPose pose, DeskView view) {
        this.slot = slot;
        rename(name);
        this.pose = pose;
        this.view = view;
        this.visible = true;
    }

    int slot() { return slot; }
    boolean visible() { return visible; }
    DeskView view() { return view; }

    void rename(String label) {
        if (label.isBlank() || label.length() > 24 || label.chars().anyMatch(Character::isISOControl)) throw new StageError("name");
        name = label;
    }

    void edit(ServerPlayer player, long expected) {
        var id = player.getUUID();
        if (editor != null && !editor.equals(id)) throw new StageError("busy");
        if (expected != revision && !id.equals(lastWriter)) throw new StageError("stale");
    }

    void changedBy(ServerPlayer player, boolean holding) {
        lastWriter = player.getUUID();
        revision++;
        if (holding && visible) {
            editor = lastWriter;
            editorName = player.getGameProfile().getName();
            until = player.getServer().getTickCount() + 60;
        } else {
            editor = null;
            editorName = "";
        }
    }

    boolean expire(int tick, UUID departing) {
        if (editor == null || (tick < until && !editor.equals(departing))) return false;
        editor = null;
        editorName = "";
        revision++;
        return true;
    }

    void move(DeskPose pose) {
        if (locked) throw new StageError("locked");
        this.pose = pose;
    }

    void lock() { locked = !locked; }
    void show(boolean show) { visible = show; }
    void view(DeskView view) { this.view = view; }

    void unbind() {
        view = view.unbound();
        lastWriter = null;
        editor = null;
        editorName = "";
        revision++;
    }

    CompoundTag saved() {
        var data = new CompoundTag();
        data.putInt("slot", slot);
        data.putString("name", name);
        data.putBoolean("locked", locked);
        data.putBoolean("visible", visible);
        data.put("pose", pose.tag());
        data.put("view", view.tag(false));
        return data;
    }

    CompoundTag snapshot() {
        var data = saved();
        data.put("view", view.tag(true));
        data.putLong("rev", revision);
        if (lastWriter != null) data.putUUID("writer", lastWriter);
        if (editor != null) {
            data.putUUID("editor", editor);
            data.putString("editorName", editorName);
        }
        return data;
    }

    static Desk load(CompoundTag data) {
        var desk = new Desk(data.getInt("slot"), data.getString("name"),
                DeskPose.read(data.getCompound("pose")), DeskView.read(data.getCompound("view")));
        desk.locked = data.getBoolean("locked");
        desk.visible = data.getBoolean("visible");
        return desk;
    }
}

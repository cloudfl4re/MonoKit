package dev.cloudfl4re.monopyro.console;

import com.github.squi2rel.arc.backend.minecraft.ArcRuntime;
import dev.cloudfl4re.monopyro.api.DeskPose;
import dev.cloudfl4re.monopyro.api.DeskView;
import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.ShowState;
import dev.cloudfl4re.monopyro.api.StageAccess;
import dev.cloudfl4re.monopyro.api.Tags;
import dev.cloudfl4re.monopyro.net.ConsolePacket;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import static dev.cloudfl4re.monopyro.console.Lang.t;

final class ConsoleSession {
    final Directory directory = new Directory();
    final Map<Integer, CompoundTag> layouts = new TreeMap<>();
    final Map<Integer, DeskPanel> panels = new TreeMap<>();
    private final Map<String, EnumMap<DeviceKind, ShowState>> stageShows = new HashMap<>();
    private Directory incoming;
    private ResourceLocation dimension;
    private boolean requested, ready, toggleAfterReady;
    private BlockPos pending;
    private DeskView screenMemory = DeskView.empty();
    private boolean closeRequested;
    int rememberedSlot;

    ShowState show(String stageId, DeviceKind kind) {
        var channels = stageShows.get(stageId);
        return channels == null ? ShowState.IDLE : channels.getOrDefault(kind, ShowState.IDLE);
    }

    boolean allowed() {
        var mc = Minecraft.getInstance();
        return mc.level != null && mc.player != null && StageAccess.manage(mc.player);
    }

    UUID playerId() { return Minecraft.getInstance().player.getUUID(); }

    boolean occupied(DeskPose pose) {
        for (var layout : layouts.values()) {
            if (!layout.getBoolean("visible")) continue;
            var other = DeskPose.read(layout.getCompound("pose"));
            if (Math.abs(other.y() - pose.y()) < 2.17 && Math.hypot(other.x() - pose.x(), other.z() - pose.z()) < 3.4)
                return true;
        }
        return false;
    }

    void tick() {
        var mc = Minecraft.getInstance();
        if (!allowed()) {
            if (requested) reset();
            return;
        }
        if (!mc.level.dimension().location().equals(dimension)) {
            reset();
            dimension = mc.level.dimension().location();
        }
        if (!requested) {
            requested = true;
            send(Tags.action("hello"));
        }
        if (closeRequested) closeScreen();
        if (!ready) return;
        if (pending != null || toggleAfterReady) {
            if (!panels.containsKey(0)) showScreen(screenMemory);
            if (pending != null) {
                var panel = panels.get(0);
                var device = directory.devices.values().stream().filter(item -> item.pos().equals(pending))
                        .findFirst().orElse(null);
                if (device == null || !directory.stages.containsKey(device.stageId())) {
                    panel.page(4);
                    panel.note(t("device_unbound"), true);
                } else {
                    panel.bindStage(device.stageId());
                    panel.select(device.id());
                }
            }
            pending = null;
            toggleAfterReady = false;
        }
        for (var panel : List.copyOf(panels.values())) panel.tick();
    }

    void toggle() {
        if (!allowed()) {
            if (Minecraft.getInstance().player != null)
                Minecraft.getInstance().player.displayClientMessage(Component.literal(t("denied")), true);
            return;
        }
        if (panels.containsKey(0)) closeRequested = true;
        else toggleAfterReady = true;
    }

    void closeLater() { closeRequested = true; }

    void openAt(BlockPos pos) {
        pending = pos.immutable();
    }

    private void closeScreen() {
        var open = panels.remove(0);
        if (open != null) {
            open.flushAutoSave();
            screenMemory = open.outgoingView();
            open.close();
        }
        closeRequested = false;
    }

    private void initArc() {
        if (!ArcRuntime.initialized()) ArcRuntime.init(Minecraft.getInstance());
    }

    private void showScreen(DeskView view) {
        initArc();
        var panel = panels.computeIfAbsent(0, slot -> new DeskPanel(this, 0, null));
        panel.selection.load(view);
        panel.refresh();
    }

    void send(CompoundTag tag) {
        if (dimension != null && allowed()) PacketDistributor.sendToServer(new ConsolePacket(dimension, tag));
    }

    private void apply(CompoundTag data) {
        int slot = data.getInt("slot");
        var prior = layouts.put(slot, data);
        if (!data.getBoolean("visible")) {
            var closed = panels.remove(slot);
            if (closed != null) closed.close();
        } else {
            initArc();
            var existing = panels.get(slot);
            if (existing == null) panels.put(slot, new DeskPanel(this, slot, data));
            else existing.apply(data);
        }
        if (prior == null || prior.getBoolean("visible") != data.getBoolean("visible")
                || prior.getBoolean("locked") != data.getBoolean("locked")
                || !prior.getString("name").equals(data.getString("name"))
                || !data.hasUUID("editor") && !prior.getCompound("pose").equals(data.getCompound("pose"))) refreshLayouts();
    }

    private void refreshLayouts() {
        for (var panel : panels.values()) {
            panel.refresh(panel.selection.tab == 1 ? Dashboard.Section.LAYOUTS : Dashboard.Section.HEADER);
        }
    }

    void reloadResources() {
        for (var panel : panels.values()) {
            panel.refresh(Dashboard.Section.FRAME);
            panel.refresh();
        }
    }

    private void completeDirectory() {
        boolean inventory = !directory.devices.equals(incoming.devices);
        boolean groups = !directory.groups.equals(incoming.groups);
        boolean stages = !directory.stageList.equals(incoming.stageList);
        if (inventory || groups || stages) {
            directory.replace(incoming);
            stageShows.keySet().retainAll(directory.stages.keySet());
            for (var panel : panels.values()) panel.directoryChanged(inventory, groups, stages);
        }
        incoming = null;
    }

    void receive(ConsolePacket packet) {
        if (!packet.dimension().equals(dimension)) return;
        CompoundTag data = packet.data();
        int slot = data.getInt("slot");
        var panel = panels.get(slot);
        switch (data.getString("action")) {
            case "denied" -> reset();
            case "ready" -> ready = true;
            case "open" -> toggleAfterReady = true;
            case "directory" -> {
                incoming = new Directory();
                incoming.begin(data);
            }
            case "devices" -> incoming.page(data);
            case "complete" -> completeDirectory();
            case "show_state" -> {
                String stageId = data.getString("stageId");
                stageShows.computeIfAbsent(stageId, id -> new EnumMap<>(DeviceKind.class))
                        .put(DeviceKind.valueOf(data.getString("kind")), ShowState.read(data));
                for (var desk : panels.values()) {
                    if (desk.selection.stageId.equals(stageId)) desk.showChanged();
                }
            }
            case "desk" -> apply(data);
            case "deleted" -> {
                layouts.remove(slot);
                var removed = panels.remove(slot);
                if (removed != null) removed.close();
                if (rememberedSlot == slot) rememberedSlot = 0;
                refreshLayouts();
            }
            case "placed" -> {
                rememberedSlot = 0;
                closeScreen();
            }
            case "screen" -> {
                rememberedSlot = slot;
                showScreen(DeskView.read(data.getCompound("view")));
            }
            case "result" -> {
                if (panel != null) panel.success(data);
            }
            case "error" -> {
                var recipient = panel == null ? panels.get(0) : panel;
                if (recipient != null) recipient.error(I18n.get(data.getString("key")));
            }
        }
    }

    void reset() {
        for (var panel : panels.values()) panel.close();
        panels.clear();
        layouts.clear();
        stageShows.clear();
        directory.replace(new Directory());
        incoming = null;
        requested = ready = toggleAfterReady = closeRequested = false;
        dimension = null;
        pending = null;
        rememberedSlot = 0;
        screenMemory = DeskView.empty();
    }
}

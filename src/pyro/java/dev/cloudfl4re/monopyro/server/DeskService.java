package dev.cloudfl4re.monopyro.server;

import dev.cloudfl4re.monopyro.api.DeskPose;
import dev.cloudfl4re.monopyro.api.DeskView;
import dev.cloudfl4re.monopyro.api.DeviceInfo;
import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.StageAccess;
import dev.cloudfl4re.monopyro.api.StageInfo;
import dev.cloudfl4re.monopyro.api.Tags;
import dev.cloudfl4re.monopyro.item.PyroBinderItem;
import dev.cloudfl4re.monopyro.net.ConsolePacket;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

public final class DeskService {
    private final Stage stage;
    private final StageData data;
    private final ServerLevel level;
    private final Set<UUID> subscribers = new HashSet<>();
    private boolean directoryDirty;

    DeskService(Stage stage, StageData data, ServerLevel level) {
        this.stage = stage;
        this.data = data;
        this.level = level;
    }

    void directoryChanged() { directoryDirty = true; }

    void clearStage(String stageId) {
        for (var desk : data.desks.values()) {
            if (!desk.view().stageId().equals(stageId)) continue;
            desk.unbind();
            data.setDirty();
            broadcast(snapshot(desk));
        }
    }

    private void send(ServerPlayer player, CompoundTag tag) {
        PacketDistributor.sendToPlayer(player, new ConsolePacket(level.dimension().location(), tag));
    }

    void broadcast(CompoundTag tag) {
        if (subscribers.isEmpty()) return;
        for (var player : level.players()) {
            if (subscribers.contains(player.getUUID()) && StageAccess.manage(player)) send(player, tag);
        }
    }

    void leave(UUID id) {
        if (!subscribers.remove(id)) return;
        for (var desk : data.desks.values()) {
            if (desk.expire(level.getServer().getTickCount(), id)) {
                data.setDirty();
                broadcast(snapshot(desk));
            }
        }
    }

    public void open(ServerPlayer player) {
        if (!subscribers.contains(player.getUUID())) throw new StageError("install");
        send(player, Tags.action("open"));
    }

    public void handle(ServerPlayer player, CompoundTag request) {
        if (!StageAccess.manage(player)) {
            leave(player.getUUID());
            send(player, Tags.action("denied"));
            return;
        }
        try {
            String action = request.getString("action");
            if (action.equals("hello")) {
                subscribers.add(player.getUUID());
                directory(player);
                var dimensions = Stages.allActive();
                for (var info : StageRegistry.of(level.getServer()).all()) {
                    String stageId = info.id().toString();
                    for (var kind : DeviceKind.values()) send(player, Performance.snapshot(dimensions, stageId, kind));
                }
                for (Desk desk : data.desks.values()) send(player, snapshot(desk));
                send(player, Tags.action("ready"));
                return;
            }
            if (!subscribers.contains(player.getUUID())) throw new StageError("install");
            if (action.equals("new")) {
                create(player, request);
                return;
            }
            int slot = request.getInt("slot");
            var desk = data.desks.get(slot);
            if (slot != 0) {
                if (desk == null) throw new StageError("missing");
                desk.edit(player, request.getLong("rev"));
                if (!desk.visible() && !Set.of("show", "delete", "rename_desk").contains(action)) throw new StageError("stale");
            }
            if (action.startsWith("stage_")) {
                stageAction(player, request, action);
                return;
            }
            if (action.equals("perform") || action.equals("timing")) {
                String stageId = request.getString("stageId");
                requireBinding(desk, stageId);
                Performance.handle(stageId, action, request);
                return;
            }
            if (desk != null && action.equals("delete")) {
                data.desks.remove(slot);
                data.setDirty();
                var removed = Tags.action("deleted");
                removed.putInt("slot", slot);
                broadcast(removed);
                return;
            }
            if (desk != null) {
                switch (action) {
                    case "move" -> desk.move(DeskPose.read(request.getCompound("pose")));
                    case "lock" -> {
                        if (request.contains("view")) desk.view(layoutView(request));
                        desk.lock();
                    }
                    case "rename_desk" -> desk.rename(request.getString("name").strip());
                    case "hide", "screen", "show" -> {
                        if (request.contains("view")) desk.view(layoutView(request));
                        desk.show(action.equals("show"));
                    }
                    case "view" -> desk.view(layoutView(request));
                    default -> operate(player, request, action, desk);
                }
                desk.changedBy(player, request.getBoolean("holding"));
                if (!request.getBoolean("holding")) data.setDirty();
                broadcast(snapshot(desk));
                if (action.equals("screen")) {
                    var message = Tags.action("screen");
                    message.putInt("slot", slot);
                    message.put("view", desk.view().tag(true));
                    send(player, message);
                } else if (action.equals("show") && request.contains("view")) placed(player, slot);
            } else operate(player, request, action, null);
        } catch (StageError failure) {
            error(player, failure, request.getInt("slot"));
        } catch (IllegalArgumentException failure) {
            error(player, new StageError("invalid"), request.getInt("slot"));
        }
    }

    private void stageAction(ServerPlayer player, CompoundTag request, String action) {
        var registry = StageRegistry.of(level.getServer());
        String id = request.getString("stageId");
        StageInfo target;
        switch (action) {
            case "stage_create" -> target = registry.create(request.getString("name"));
            case "stage_rename" -> target = registry.rename(id, request.getString("name"));
            case "stage_delete", "stage_binder" -> {
                target = registry.byId(id);
                if (target == null) throw new StageError("stage_not_found");
                if (action.equals("stage_delete")) registry.delete(id);
                else PyroBinderItem.giveOrUpdate(player, target);
            }
            default -> throw new StageError("invalid");
        }
        var reply = Tags.action("result");
        reply.putInt("slot", request.getInt("slot"));
        reply.putString("op", action);
        reply.putString("stageId", target.id().toString());
        reply.putString("name", target.name());
        send(player, reply);
    }

    private DeskView layoutView(CompoundTag request) {
        var view = DeskView.read(request.getCompound("view"));
        if (view.stageId().isEmpty()) return view.unbound();
        StageRegistry.of(level.getServer()).requireStage(view.stageId());
        return view;
    }

    private void requireBinding(Desk desk, String stageId) {
        var registry = StageRegistry.of(level.getServer());
        registry.requireStage(stageId);
        if (desk != null && !desk.view().stageId().equals(stageId)) {
            registry.requireStage(desk.view().stageId());
            throw new StageError("stage_mismatch");
        }
    }

    private void error(ServerPlayer player, StageError failure, int slot) {
        var reply = Tags.action("error");
        reply.putString("key", failure.key());
        reply.putInt("slot", slot);
        send(player, reply);
        if (data.desks.containsKey(slot)) send(player, snapshot(data.desks.get(slot)));
    }

    private void create(ServerPlayer player, CompoundTag request) {
        int slot = 1;
        while (data.desks.containsKey(slot)) slot++;
        if (slot > 8) throw new StageError("limit");
        var desk = new Desk(slot, request.getString("name").strip(), DeskPose.read(request.getCompound("pose")),
                layoutView(request));
        data.desks.put(slot, desk);
        data.setDirty();
        broadcast(snapshot(desk));
        placed(player, slot);
    }

    private void placed(ServerPlayer player, int slot) {
        var placed = Tags.action("placed");
        placed.putInt("slot", slot);
        send(player, placed);
    }

    private void operate(ServerPlayer player, CompoundTag request, String action, Desk desk) {
        String name = request.getString("name").strip();
        var view = DeskView.read(request.getCompound("view"));
        requireBinding(desk, view.stageId());
        int count;
        if (action.equals("create") || action.equals("delete_group")) {
            count = stage.group(action.equals("create") ? "create" : "delete", name, List.of());
        } else {
            if (!view.groups().isEmpty() && !view.selection().isEmpty()) throw new StageError("invalid");
            var devices = view.groups().isEmpty() ? stage.select(view.selection()) : stage.inGroupsOnStage(view.groups(), view.stageId());
            stage.requireBound(devices);
            for (var device : devices) {
                if (!view.stageId().equals(device.stageId())) throw new StageError("stage_mismatch");
            }
            count = switch (action) {
                case "rename" -> stage.rename(devices, name);
                case "add", "remove" -> stage.group(action, name, devices);
                case "save" -> stage.operate(action, devices, view.patch());
                default -> throw new StageError("invalid");
            };
        }
        if (action.equals("save")) {
            for (var key : Set.copyOf(view.patch().getAllKeys())) view.patch().remove(key);
        }
        if (desk != null) desk.view(view);
        var reply = Tags.action("result");
        reply.putString("op", action);
        reply.putInt("count", count);
        reply.putInt("slot", request.getInt("slot"));
        send(player, reply);
    }

    private CompoundTag snapshot(Desk desk) {
        var tag = desk.snapshot();
        tag.putString("action", "desk");
        return tag;
    }

    private void directory(ServerPlayer recipient) {
        var header = Tags.action("directory");
        header.put("groups", Tags.names(data.groups.keySet()));
        var counts = new HashMap<String, Integer>();
        for (var dimension : Stages.allActive()) {
            for (var device : dimension.devices()) {
                if (!device.isRemoved() && !device.stageId().isEmpty()) counts.merge(device.stageId(), 1, Integer::sum);
            }
        }
        var stages = new ListTag();
        for (var info : StageRegistry.of(level.getServer()).all()) {
            var entry = new CompoundTag();
            String id = info.id().toString();
            entry.putString("id", id);
            entry.putString("name", info.name());
            entry.putInt("count", counts.getOrDefault(id, 0));
            stages.add(entry);
        }
        header.put("stages", stages);
        deliver(recipient, header);
        var items = new ListTag();
        for (var device : stage.devices()) {
            var row = DeviceInfo.of(device).encode();
            row.put("groups", Tags.names(stage.groups(device.id())));
            items.add(row);
            if (items.size() == 24) {
                page(recipient, items);
                items = new ListTag();
            }
        }
        if (!items.isEmpty()) page(recipient, items);
        deliver(recipient, Tags.action("complete"));
    }

    private void page(ServerPlayer recipient, ListTag list) {
        var tag = Tags.action("devices");
        tag.put("items", list);
        deliver(recipient, tag);
    }

    private void deliver(ServerPlayer recipient, CompoundTag payload) {
        if (recipient == null) broadcast(payload);
        else send(recipient, payload);
    }

    void tick() {
        if (subscribers.isEmpty()) return;
        if (directoryDirty) {
            directoryDirty = false;
            directory(null);
        }
        int tick = level.getServer().getTickCount();
        if (tick % 10 != 0) return;
        for (var player : level.players()) {
            if (subscribers.contains(player.getUUID()) && !StageAccess.manage(player)) {
                leave(player.getUUID());
                send(player, Tags.action("denied"));
            }
        }
        for (var desk : data.desks.values()) {
            if (desk.expire(tick, null)) {
                data.setDirty();
                broadcast(snapshot(desk));
            }
        }
    }
}

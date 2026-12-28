package dev.cloudfl4re.monopyro.server;

import dev.cloudfl4re.monopyro.api.Settings;
import dev.cloudfl4re.monopyro.block.DeviceBlock;
import dev.cloudfl4re.monopyro.block.DeviceEntity;
import dev.cloudfl4re.monopyro.net.Shot;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

public final class Stage {
    private static final int MAX_GROUPS = 256;
    private final ServerLevel level;
    private final StageData data;
    private final CueDispatcher cues;
    private final DeskService desks;
    private final StageChannels channels;
    private final Map<UUID, DeviceEntity> loaded = new LinkedHashMap<>();
    private final Map<BlockPos, UUID> positions = new HashMap<>();
    private boolean inventoryChanged;
    private boolean jetsChanged;

    Stage(ServerLevel level) {
        this.level = level;
        data = StageData.get(level);
        cues = new CueDispatcher(level);
        desks = new DeskService(this, data, level);
        channels = new StageChannels(this, level);
    }

    public CueDispatcher cues() { return cues; }
    public DeskService desks() { return desks; }
    public StageChannels channels() { return channels; }
    public DeviceEntity device(UUID id) { return loaded.get(id); }
    public Set<String> groups() { return data.groups.keySet(); }
    public Collection<DeviceEntity> devices() { return loaded.values(); }

    public List<String> groups(UUID id) {
        return data.groups.entrySet().stream().filter(entry -> entry.getValue().contains(id)).map(Map.Entry::getKey).toList();
    }

    public boolean active(DeviceEntity device) {
        return !device.isRemoved() && (cues.recent(device.id()) || channels.holding(device));
    }

    public void release(DeviceEntity device) {
        channels.release(device);
        cues.forget(device.id());
        jetsChanged();
        Stages.directoryChanged();
    }

    public void deleteStage(String stageId) {
        channels.delete(stageId);
        desks.clearStage(stageId);
    }

    void jetsChanged() {
        jetsChanged = true;
    }

    private void devicesChanged() {
        inventoryChanged = true;
        jetsChanged();
        desks.directoryChanged();
    }

    public void loaded(DeviceEntity device) {
        var old = loaded.get(device.id());
        if (old != null && !old.getBlockPos().equals(device.getBlockPos())) device.reidentify();
        var replaced = positions.put(device.getBlockPos(), device.id());
        if (replaced != null && !replaced.equals(device.id())) {
            var previous = loaded.remove(replaced);
            if (previous != null) release(previous);
        }
        var previous = loaded.put(device.id(), device);
        if (previous != null && previous != device) release(previous);
        if (!device.stageId().isEmpty()) Stages.directoryChanged();
        devicesChanged();
    }

    public void changed(DeviceEntity device) {
        if (loaded.get(device.id()) == device) devicesChanged();
    }

    void unloaded(DeviceEntity device) {
        if (loaded.remove(device.id(), device)) {
            positions.remove(device.getBlockPos(), device.id());
            release(device);
            devicesChanged();
        }
    }

    public void removed(DeviceEntity device) {
        for (var members : data.groups.values()) {
            if (members.remove(device.id())) data.setDirty();
        }
        unloaded(device);
    }

    public DeviceEntity at(BlockPos pos) {
        var device = lookup(pos);
        if (device == null) throw new StageError("missing");
        return device;
    }

    private DeviceEntity lookup(BlockPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk != null && chunk.getBlockEntity(pos) instanceof DeviceEntity device && !device.isRemoved()) {
            if (loaded.get(device.id()) != device) loaded(device);
            return device;
        }
        return null;
    }

    public List<DeviceEntity> select(Collection<UUID> ids) {
        List<DeviceEntity> devices = new ArrayList<>();
        for (UUID id : ids) {
            var device = loaded.get(id);
            if (device != null && lookup(device.getBlockPos()) == device) devices.add(device);
        }
        if (devices.isEmpty()) throw new StageError("empty");
        return devices;
    }

    public List<DeviceEntity> area(BlockPos a, BlockPos b) {
        BlockPos lo = BlockPos.min(a, b), hi = BlockPos.max(a, b);
        var ids = new LinkedHashSet<UUID>();
        positions.forEach((pos, id) -> {
            if (pos.getX() >= lo.getX() && pos.getX() <= hi.getX() && pos.getY() >= lo.getY() && pos.getY() <= hi.getY()
                    && pos.getZ() >= lo.getZ() && pos.getZ() <= hi.getZ()) ids.add(id);
        });
        return select(ids);
    }

    public List<DeviceEntity> inGroups(Collection<String> names) {
        var ids = new LinkedHashSet<UUID>();
        for (String name : names) ids.addAll(members(name));
        return select(ids);
    }

    public List<DeviceEntity> inGroupsOnStage(Collection<String> names, String stageId) {
        var ids = new LinkedHashSet<UUID>();
        for (String name : names) ids.addAll(members(name));
        List<DeviceEntity> devices = new ArrayList<>();
        for (UUID id : ids) {
            var device = loaded.get(id);
            if (device != null && lookup(device.getBlockPos()) == device && stageId.equals(device.stageId())) devices.add(device);
        }
        if (devices.isEmpty()) throw new StageError("empty");
        return devices;
    }

    private Set<UUID> members(String name) {
        var set = data.groups.get(name);
        if (set == null) throw new StageError("unknown_group");
        return set;
    }

    private static boolean validGroupName(String name) {
        return name.matches("[\\p{L}\\p{N}_.-]{1,24}");
    }

    public boolean canAssignGroup(String group) {
        return group.isBlank() || validGroupName(group) && (data.groups.containsKey(group) || data.groups.size() < MAX_GROUPS);
    }

    public void assignGroup(Collection<DeviceEntity> devices, String group) {
        requireBound(devices);
        if (!group.isBlank() && !data.groups.containsKey(group)) group("create", group, List.of());
        boolean changed = false;
        for (var entry : data.groups.entrySet()) {
            boolean target = entry.getKey().equals(group);
            var members = entry.getValue();
            for (var device : devices) {
                changed |= target ? members.add(device.id()) : members.remove(device.id());
            }
        }
        if (changed) groupsChanged();
    }

    private void groupsChanged() {
        data.setDirty();
        desks.directoryChanged();
    }

    public void requireBound(Collection<DeviceEntity> devices) {
        var registry = StageRegistry.of(level.getServer());
        for (var device : devices) {
            if (device.stageId().isEmpty() || !registry.exists(device.stageId())) throw new StageError("device_unbound");
        }
    }

    public int group(String action, String name, Collection<DeviceEntity> devices) {
        requireBound(devices);
        if (!validGroupName(name)) throw new StageError("group_name");
        if (action.equals("area") && !data.groups.containsKey(name)) group("create", name, List.of());
        int affected = 0;
        switch (action) {
            case "create" -> {
                if (data.groups.size() >= MAX_GROUPS) throw new StageError("group_limit");
                if (data.groups.putIfAbsent(name, new LinkedHashSet<>()) != null) throw new StageError("exists");
                affected = 1;
            }
            case "delete" -> {
                if (data.groups.remove(name) == null) throw new StageError("unknown_group");
                affected = 1;
            }
            case "add", "area", "remove" -> {
                var set = members(name);
                for (var device : devices) {
                    if (action.equals("remove") ? set.remove(device.id()) : set.add(device.id())) affected++;
                }
            }
            default -> throw new StageError("invalid");
        }
        if (affected > 0) groupsChanged();
        return affected;
    }

    public int rename(Collection<DeviceEntity> devices, String label) {
        requireBound(devices);
        if (label.length() > 32 || label.chars().anyMatch(Character::isISOControl)) throw new StageError("name");
        for (var device : devices) device.configure(label.strip(), device.settings());
        return devices.size();
    }

    public int operate(String action, Collection<DeviceEntity> devices, CompoundTag patch) {
        requireBound(devices);
        if (!action.equals("save") && !action.equals("fire")) throw new StageError("invalid");
        Map<DeviceEntity, Settings> prepared = new LinkedHashMap<>();
        try {
            for (var device : devices) {
                Settings settings = device.settings();
                if (!action.equals("fire")) settings = settings.patch(device.kind(), patch);
                prepared.put(device, settings);
            }
        } catch (IllegalArgumentException e) {
            throw new StageError("parameter");
        }
        int count = 0;
        for (var entry : prepared.entrySet()) {
            var device = entry.getKey();
            if (action.equals("save")) {
                if (!device.settings().equals(entry.getValue())) {
                    device.configure(device.name(), entry.getValue());
                    count++;
                }
            } else if (cues.queue(device, entry.getValue())) count++;
        }
        return count;
    }

    void tick() {
        for (var device : new ArrayList<>(loaded.values())) {
            if (device.isRemoved() || !(level.getBlockState(device.getBlockPos()).getBlock() instanceof DeviceBlock)
                    || level.getBlockEntity(device.getBlockPos()) != device) removed(device);
        }
        channels.tick(inventoryChanged);
        inventoryChanged = false;
        if (jetsChanged) {
            Map<UUID, Shot> merged = new LinkedHashMap<>();
            for (var device : loaded.values()) {
                if (device.isRemoved()) continue;
                var channel = channels.channel(device);
                if (channel != null && channel.sustained() && channel.holding(device)) merged.put(device.id(), channel.jet(device));
            }
            channels.merge(merged);
            cues.jets(List.copyOf(merged.values()));
            jetsChanged = false;
        }
        channels.fireworkHolds();
        cues.flush();
        cues.updateJets();
        desks.tick();
    }
}

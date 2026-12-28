package dev.cloudfl4re.monopyro.console;

import dev.cloudfl4re.monopyro.api.DeviceInfo;
import dev.cloudfl4re.monopyro.api.Tags;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

final class Directory {
    record StageEntry(String id, String name, int count) {}

    final Map<UUID, DeviceInfo> devices = new LinkedHashMap<>();
    final Map<String, Set<UUID>> groups = new LinkedHashMap<>();
    final Map<String, String> stages = new LinkedHashMap<>();
    final List<StageEntry> stageList = new ArrayList<>();
    private final Map<String, List<DeviceInfo>> byStage = new LinkedHashMap<>();

    void begin(CompoundTag message) {
        for (var entry : message.getList("stages", Tag.TAG_COMPOUND)) {
            var stage = (CompoundTag) entry;
            var item = new StageEntry(stage.getString("id"), stage.getString("name"), stage.getInt("count"));
            stageList.add(item);
            stages.put(item.id(), item.name());
        }
        for (var name : Tags.names(message, "groups")) groups.put(name, new LinkedHashSet<>());
    }

    void page(CompoundTag message) {
        for (var entry : message.getList("items", Tag.TAG_COMPOUND)) {
            var data = (CompoundTag) entry;
            var item = DeviceInfo.read(data);
            devices.put(item.id(), item);
            for (String group : Tags.names(data, "groups")) groups.get(group).add(item.id());
        }
    }

    void replace(Directory incoming) {
        devices.clear();
        devices.putAll(incoming.devices);
        groups.clear();
        groups.putAll(incoming.groups);
        stages.clear();
        stages.putAll(incoming.stages);
        stageList.clear();
        stageList.addAll(incoming.stageList);
        byStage.clear();
        for (var device : devices.values()) {
            if (!device.stageId().isEmpty() && stages.containsKey(device.stageId())) {
                byStage.computeIfAbsent(device.stageId(), id -> new ArrayList<>()).add(device);
            }
        }
        var order = Comparator.comparing(DeviceInfo::name).thenComparing(DeviceInfo::pos);
        byStage.values().forEach(list -> list.sort(order));
    }

    List<DeviceInfo> devicesInStage(String stageId) {
        return byStage.getOrDefault(stageId, List.of());
    }

    Set<UUID> members(Collection<String> names) {
        var selected = new LinkedHashSet<UUID>();
        for (var name : names) selected.addAll(groups.getOrDefault(name, Set.of()));
        return selected;
    }

    static String label(DeviceInfo item) {
        return I18n.get(item.kind().translationKey()) + " " + displayName(item);
    }

    static String displayName(DeviceInfo item) {
        return item.name().isBlank() ? item.id().toString().substring(0, 4).toUpperCase(java.util.Locale.ROOT) : item.name();
    }
}

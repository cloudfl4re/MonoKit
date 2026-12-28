package dev.cloudfl4re.monopyro.server;

import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.ShowTiming;
import dev.cloudfl4re.monopyro.api.StageInfo;
import dev.cloudfl4re.monopyro.api.Tags;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

final class StageData extends SavedData {
    final Map<String, Set<UUID>> groups = new LinkedHashMap<>();
    final Map<Integer, Desk> desks = new LinkedHashMap<>();
    final Map<DeviceKind, ShowTiming> timing = new EnumMap<>(DeviceKind.class);
    final Map<String, StageInfo> stages = new LinkedHashMap<>();
    final Map<String, EnumMap<DeviceKind, ShowTiming>> stageTiming = new LinkedHashMap<>();

    static StageData shared(ServerLevel level) {
        var overworld = level.getServer().overworld();
        return get(overworld != null ? overworld : level);
    }

    static StageData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(StageData::new, StageData::load), "monopyro_stage");
    }

    private static StageData load(CompoundTag tag, HolderLookup.Provider provider) {
        var data = new StageData();
        data.timing.putAll(readTiming(tag.getCompound("timing")));
        for (Tag value : tag.getList("stages", Tag.TAG_COMPOUND)) {
            if (data.stages.size() >= StageInfo.LIMIT) break;
            var stage = StageInfo.read((CompoundTag) value);
            data.stages.put(stage.id().toString(), stage);
        }
        var stageTiming = tag.getCompound("stageTiming");
        for (String id : stageTiming.getAllKeys()) data.stageTiming.put(id, readTiming(stageTiming.getCompound(id)));
        var groups = tag.getCompound("groups");
        for (var name : new TreeSet<>(groups.getAllKeys())) data.groups.put(name, Tags.ids(groups, name));
        for (Tag value : tag.getList("desks", Tag.TAG_COMPOUND)) {
            var desk = Desk.load((CompoundTag) value);
            data.desks.put(desk.slot(), desk);
        }
        return data;
    }

    private static EnumMap<DeviceKind, ShowTiming> readTiming(CompoundTag tag) {
        var result = new EnumMap<DeviceKind, ShowTiming>(DeviceKind.class);
        for (var kind : DeviceKind.values()) {
            if (tag.contains(kind.id)) result.put(kind, ShowTiming.read(tag.getCompound(kind.id)));
        }
        return result;
    }

    private static CompoundTag encodeTiming(Map<DeviceKind, ShowTiming> timing) {
        var tag = new CompoundTag();
        timing.forEach((kind, values) -> tag.put(kind.id, values.tag()));
        return tag;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        CompoundTag saved = new CompoundTag();
        groups.forEach((name, members) -> saved.put(name, Tags.ids(members)));
        tag.put("groups", saved);
        ListTag layouts = new ListTag();
        for (Desk desk : desks.values()) layouts.add(desk.saved());
        tag.put("desks", layouts);
        tag.put("timing", encodeTiming(timing));
        var directory = new ListTag();
        stages.values().forEach(stage -> directory.add(stage.encode()));
        tag.put("stages", directory);
        var rhythms = new CompoundTag();
        stageTiming.forEach((id, values) -> rhythms.put(id, encodeTiming(values)));
        tag.put("stageTiming", rhythms);
        return tag;
    }
}

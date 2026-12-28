package dev.cloudfl4re.monopyro.api;

import dev.cloudfl4re.monopyro.block.DeviceEntity;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

public record DeviceInfo(UUID id, BlockPos pos, DeviceKind kind, String name, Settings settings, String stageId) {
    public DeviceInfo(UUID id, BlockPos pos, DeviceKind kind, String name, Settings settings) {
        this(id, pos, kind, name, settings, "");
    }

    public static DeviceInfo of(DeviceEntity device) {
        return new DeviceInfo(device.id(), device.getBlockPos(), device.kind(), device.name(), device.settings(), device.stageId());
    }

    public CompoundTag encode() {
        var data = new CompoundTag();
        data.putUUID("id", id);
        data.putLong("pos", pos.asLong());
        data.putString("kind", kind.name());
        data.putString("name", name);
        data.putString("stageId", stageId);
        data.put("settings", settings.tag(kind));
        return data;
    }

    public static DeviceInfo read(CompoundTag data) {
        var kind = DeviceKind.valueOf(data.getString("kind"));
        return new DeviceInfo(data.getUUID("id"), BlockPos.of(data.getLong("pos")), kind,
                data.getString("name"), Settings.defaults(kind).patch(kind, data.getCompound("settings")),
                data.getString("stageId"));
    }
}

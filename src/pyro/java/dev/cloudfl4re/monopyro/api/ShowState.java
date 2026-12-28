package dev.cloudfl4re.monopyro.api;

import net.minecraft.nbt.CompoundTag;

public record ShowState(ShowMode mode, boolean loop, int step, int count, ShowTiming timing) {
    public static final ShowState IDLE = new ShowState(ShowMode.IDLE, false, 0, 0, ShowTiming.DEFAULT);

    public CompoundTag message(DeviceKind kind) {
        var tag = Tags.action("show_state");
        tag.putString("kind", kind.name());
        tag.putString("mode", mode.name());
        tag.putBoolean("loop", loop);
        tag.putInt("step", step);
        tag.putInt("count", count);
        tag.put("timing", timing.tag());
        return tag;
    }

    public static ShowState read(CompoundTag tag) {
        return new ShowState(ShowMode.valueOf(tag.getString("mode")), tag.getBoolean("loop"),
                tag.getInt("step"), tag.getInt("count"), ShowTiming.read(tag.getCompound("timing")));
    }
}

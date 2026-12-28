package dev.cloudfl4re.monopyro.api;

import net.minecraft.nbt.CompoundTag;

public record ShowTiming(int halfStepsPerSecond, int gapTicks, int repeatTicks) {
    public static final ShowTiming DEFAULT = new ShowTiming(8, 10, 20);

    public ShowTiming {
        if (halfStepsPerSecond < 1 || halfStepsPerSecond > 40 || gapTicks < 1 || gapTicks > 200
                || repeatTicks < 5 || repeatTicks > 200) throw new IllegalArgumentException();
    }

    public double ticksPerStep() {
        return 40.0 / halfStepsPerSecond;
    }

    public ShowTiming change(String field, int value) {
        return switch (field) {
            case "speed" -> new ShowTiming(value, gapTicks, repeatTicks);
            case "gap" -> new ShowTiming(halfStepsPerSecond, value, repeatTicks);
            case "repeat" -> new ShowTiming(halfStepsPerSecond, gapTicks, value);
            default -> throw new IllegalArgumentException();
        };
    }

    public CompoundTag tag() {
        var tag = new CompoundTag();
        tag.putInt("speed", halfStepsPerSecond);
        tag.putInt("gap", gapTicks);
        tag.putInt("repeat", repeatTicks);
        return tag;
    }

    public static ShowTiming read(CompoundTag tag) {
        return new ShowTiming(tag.getInt("speed"), tag.getInt("gap"), tag.getInt("repeat"));
    }
}

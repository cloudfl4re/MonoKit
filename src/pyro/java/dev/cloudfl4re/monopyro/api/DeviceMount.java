package dev.cloudfl4re.monopyro.api;

import java.util.Locale;
import net.minecraft.util.StringRepresentable;

public enum DeviceMount implements StringRepresentable {
    FLOOR("floor"),
    WALL("wall"),
    CEILING("ceiling");

    private final String name;

    DeviceMount(String name) {
        this.name = name;
    }

    @Override
    public String getSerializedName() {
        return name;
    }

    public static DeviceMount parse(String value) {
        return valueOf(value.toUpperCase(Locale.ROOT));
    }
}

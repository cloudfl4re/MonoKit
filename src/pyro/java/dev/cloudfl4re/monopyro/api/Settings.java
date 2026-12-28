package dev.cloudfl4re.monopyro.api;

import java.util.HexFormat;
import java.util.Locale;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;

public record Settings(float length, float yaw, float tilt, int ticks, float diameter, int color, BurstShape shape,
                       float width, int dissipationTicks, int light, int density, float spread, int fallTicks,
                       DeviceMount mount, int lingerTicks) {
    public static final int FLAME_COLOR = 0xff881e;

    public Settings(float length, float yaw, float tilt, int ticks, float diameter, int color, BurstShape shape,
                    float width, int dissipationTicks) {
        this(length, yaw, tilt, ticks, diameter, color, shape, width, dissipationTicks, 100, 100);
    }

    public Settings(float length, float yaw, float tilt, int ticks, float diameter, int color, BurstShape shape,
                    float width, int dissipationTicks, int light, int density) {
        this(length, yaw, tilt, ticks, diameter, color, shape, width, dissipationTicks, light, density, 28f, 140);
    }

    public Settings(float length, float yaw, float tilt, int ticks, float diameter, int color, BurstShape shape,
                    float width, int dissipationTicks, int light, int density, float spread, int fallTicks) {
        this(length, yaw, tilt, ticks, diameter, color, shape, width, dissipationTicks, light, density,
                spread, fallTicks, DeviceMount.FLOOR, 160);
    }

    public static Settings defaults(DeviceKind kind) {
        int ticks = switch (kind) {
            case SMOKE -> 12;
            case CONFETTI -> 7;
            case SPARK -> 20;
            default -> 8;
        };
        int color = kind == DeviceKind.FLAME || kind == DeviceKind.TRIPLE_FLAME ? FLAME_COLOR : -1;
        return new Settings(kind.defaultLength, 0, 0, ticks, 20,
                color, BurstShape.RANDOM, 2.4f, 30, kind == DeviceKind.SPARK ? 80 : 100, 100,
                kind == DeviceKind.TRIPLE_FLAME ? 32f : 28f, 140);
    }

    public Settings withPose(DeviceMount mount, float yaw, float tilt) {
        return new Settings(length, yaw, tilt, ticks, diameter, color, shape, width, dissipationTicks,
                light, density, spread, fallTicks, mount, lingerTicks);
    }

    public Direction facingFromYaw() {
        return Direction.fromYRot(yaw);
    }

    public static float yawOf(Direction facing) {
        return facing.toYRot();
    }

    public String value(Parameter key) {
        return switch (key) {
            case LENGTH -> Parameter.format(length);
            case YAW -> Parameter.formatAngle(yaw);
            case TILT -> Parameter.formatAngle(tilt);
            case MOUNT -> mount.getSerializedName();
            case DURATION -> Parameter.format(ticks / 20.0);
            case DIAMETER -> Parameter.format(diameter);
            case WIDTH -> Parameter.format(width);
            case DISSIPATION -> Parameter.format(dissipationTicks / 20.0);
            case LIGHT -> Integer.toString(light);
            case DENSITY -> Integer.toString(density);
            case SPREAD -> Parameter.format(spread);
            case FALL -> Parameter.format(fallTicks / 20.0);
            case LINGER -> Parameter.format(lingerTicks / 20.0);
            case COLOR -> color < 0 ? "random" : HexFormat.of().withUpperCase().toHexDigits(color, 6);
            case SHAPE -> shape.id();
        };
    }

    public Settings patch(DeviceKind kind, CompoundTag changes) {
        Settings next = this;
        for (String name : changes.getAllKeys()) {
            Parameter p = Parameter.valueOf(name.toUpperCase(Locale.ROOT));
            if (!p.applies(kind)) continue;
            String value = p.normalize(kind, changes.getString(name));
            next = next.replace(p, value);
        }
        return next;
    }

    private Settings replace(Parameter p, String value) {
        return new Settings(
                p == Parameter.LENGTH ? Float.parseFloat(value) : length,
                p == Parameter.YAW ? Float.parseFloat(value) : yaw,
                p == Parameter.TILT ? Float.parseFloat(value) : tilt,
                p == Parameter.DURATION ? Math.round(Float.parseFloat(value) * 20) : ticks,
                p == Parameter.DIAMETER ? Float.parseFloat(value) : diameter,
                p == Parameter.COLOR ? (value.equals("random") ? -1 : Integer.parseInt(value, 16)) : color,
                p == Parameter.SHAPE ? BurstShape.valueOf(value.toUpperCase(Locale.ROOT)) : shape,
                p == Parameter.WIDTH ? Float.parseFloat(value) : width,
                p == Parameter.DISSIPATION ? Math.round(Float.parseFloat(value) * 20) : dissipationTicks,
                p == Parameter.LIGHT ? Integer.parseInt(value) : light,
                p == Parameter.DENSITY ? Integer.parseInt(value) : density,
                p == Parameter.SPREAD ? Float.parseFloat(value) : spread,
                p == Parameter.FALL ? Math.round(Float.parseFloat(value) * 20) : fallTicks,
                p == Parameter.MOUNT ? DeviceMount.parse(value) : mount,
                p == Parameter.LINGER ? Math.round(Float.parseFloat(value) * 20) : lingerTicks);
    }

    public CompoundTag tag(DeviceKind kind) {
        CompoundTag tag = new CompoundTag();
        for (Parameter p : Parameter.values()) if (p.applies(kind)) tag.putString(p.key(), value(p));
        return tag;
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeFloat(length).writeFloat(yaw).writeFloat(tilt).writeByte(ticks).writeFloat(diameter).writeInt(color);
        buf.writeEnum(shape);
        buf.writeFloat(width).writeByte(dissipationTicks).writeByte(light).writeByte(density);
        buf.writeFloat(spread).writeShort(fallTicks);
        buf.writeEnum(mount);
        buf.writeShort(lingerTicks);
    }

    public static Settings read(FriendlyByteBuf buf) {
        return new Settings(buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readUnsignedByte(),
                buf.readFloat(), buf.readInt(), buf.readEnum(BurstShape.class), buf.readFloat(), buf.readUnsignedByte(),
                buf.readUnsignedByte(), buf.readUnsignedByte(), buf.readFloat(), buf.readUnsignedShort(),
                buf.readEnum(DeviceMount.class), buf.readUnsignedShort());
    }
}

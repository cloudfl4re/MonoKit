package dev.cloudfl4re.monopyro.api;

import java.util.Locale;
import java.util.Set;

public enum Parameter {
    LENGTH(1, 96, .1),
    YAW(0, 360, .01),
    TILT(0, 180, .01),
    DURATION(.1, 2, .05, DeviceKind.FLAME, DeviceKind.SMOKE, DeviceKind.CONFETTI, DeviceKind.TRIPLE_FLAME, DeviceKind.SPARK),
    DIAMETER(4, 48, .5, DeviceKind.FIREWORK),
    COLOR(0, 0, 0, DeviceKind.FIREWORK, DeviceKind.SMOKE, DeviceKind.CONFETTI, DeviceKind.SPARK),
    SHAPE(0, 0, 0, DeviceKind.FIREWORK),
    WIDTH(.8, 6, .1, DeviceKind.SMOKE),
    DISSIPATION(.5, 3, .05, DeviceKind.SMOKE),
    LIGHT(0, 200, 5, DeviceKind.FLAME, DeviceKind.TRIPLE_FLAME, DeviceKind.SPARK),
    DENSITY(0, 200, 5, DeviceKind.SMOKE, DeviceKind.CONFETTI, DeviceKind.SPARK),
    SPREAD(10, 60, 1, DeviceKind.CONFETTI, DeviceKind.TRIPLE_FLAME),
    FALL(3, 12, .5, DeviceKind.CONFETTI),
    MOUNT(0, 0, 0),
    LINGER(0, 30, .5, DeviceKind.CONFETTI);

    private final Set<DeviceKind> kinds;
    public final double step;
    private final double minimum;
    private final double maximum;

    Parameter(double minimum, double maximum, double step, DeviceKind... kinds) {
        this.kinds = Set.of(kinds);
        this.step = step;
        this.minimum = minimum;
        this.maximum = maximum;
    }

    public boolean applies(DeviceKind device) {
        return kinds.isEmpty() || kinds.contains(device);
    }

    public double min(DeviceKind device) {
        return this == LENGTH ? device.minLength : minimum;
    }

    public double max(DeviceKind device) {
        return this == LENGTH ? device.maxLength : maximum;
    }

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String normalize(DeviceKind device, String value) {
        return normalize(value, min(device), max(device));
    }

    public String normalizeDraft(String value) {
        return normalize(value, minimum, maximum);
    }

    public String normalize(String value, double min, double max) {
        String raw = value.strip().toLowerCase(Locale.ROOT);
        if (this == MOUNT) return DeviceMount.parse(raw).getSerializedName();
        if (this == SHAPE) return BurstShape.valueOf(raw.toUpperCase(Locale.ROOT)).id();
        if (this == COLOR) {
            if (raw.equals("random")) return raw;
            if (raw.startsWith("#")) raw = raw.substring(1);
            if (!raw.matches("[0-9a-f]{6}")) throw new IllegalArgumentException();
            return raw.toUpperCase(Locale.ROOT);
        }
        double n = Double.parseDouble(raw);
        if (!Double.isFinite(n) || n < min || n > max) throw new IllegalArgumentException();
        if (this == YAW || this == TILT) return formatAngle((float) n);
        return format(Math.round(n / step) * step);
    }

    static String formatAngle(float angle) {
        return angle == (int) angle ? Integer.toString((int) angle) : Float.toString(angle);
    }

    public static String format(double n) {
        return java.math.BigDecimal.valueOf(Math.round(n * 100) / 100.0).stripTrailingZeros().toPlainString();
    }
}

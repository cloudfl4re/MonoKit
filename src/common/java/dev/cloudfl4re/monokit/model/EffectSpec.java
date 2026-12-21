package dev.cloudfl4re.monokit.model;

import java.util.Set;

public record EffectSpec(
        String movement,
        double amplitude,
        double freq,
        double rotateSpeed,
        String colorMode,
        double hsvSpeed,
        double phase,
        double saturation,
        double value,
        boolean strobe,
        int strobeTicks,
        boolean holdStrobe,
        boolean breathe,
        double breathePeriod,
        boolean flow,
        String flowDirection,
        double flowSpeed,
        double flowWidth,
        double flowGap,
        int flowSlot,
        int flowCount,
        int delayTicks,
        int carouselSlot,
        int carouselCount,
        int carouselTicks,
        boolean instantSwitch,
        boolean streamSmooth,
        long startTime) {

    public EffectSpec(
            String movement,
            double amplitude,
            double freq,
            double rotateSpeed,
            String colorMode,
            double hsvSpeed,
            double phase,
            double saturation,
            double value,
            boolean strobe,
            int strobeTicks,
            boolean holdStrobe,
            boolean breathe,
            double breathePeriod,
            boolean flow,
            String flowDirection,
            double flowSpeed,
            double flowWidth,
            double flowGap,
            int flowSlot,
            int flowCount,
            int delayTicks,
            int carouselSlot,
            int carouselCount,
            int carouselTicks,
            boolean instantSwitch,
            long startTime) {
        this(movement, amplitude, freq, rotateSpeed, colorMode, hsvSpeed, phase, saturation, value,
                strobe, strobeTicks, holdStrobe, breathe, breathePeriod, flow, flowDirection, flowSpeed,
                flowWidth, flowGap, flowSlot, flowCount, delayTicks, carouselSlot, carouselCount,
                carouselTicks, instantSwitch, false, startTime);
    }

    public static final Set<String> MOVEMENTS = Set.of("STATIC", "SWING_YAW", "SWING_PITCH", "ROTATE");
    public static final Set<String> COLOR_MODES = Set.of("MANUAL", "HSV_GRADIENT");
    public static final Set<String> FLOW_DIRECTIONS = Set.of("FORWARD", "REVERSE", "CENTER_OUT", "CENTER_IN");

    public static EffectSpec none() {
        return new EffectSpec("STATIC", 45, 0.15, 4.0, "MANUAL", 3.0, 0, 1.0, 1.0,
                false, 4, false, false, 3.0, false, "FORWARD", 4.0, 3.0, 2.0, 0, 0, 0, 0, 0, 5, false, false, 0);
    }

    public EffectSpec normalized() {
        boolean legacy = movement == null || colorMode == null;
        String mov = movement != null && MOVEMENTS.contains(movement) ? movement : "STATIC";
        String cm = colorMode != null && COLOR_MODES.contains(colorMode) ? colorMode : "MANUAL";
        String fDir = flowDirection != null && FLOW_DIRECTIONS.contains(flowDirection) ? flowDirection : "FORWARD";
        double amp = legacy && amplitude == 0 ? 45 : clamp(amplitude, 0, 180);
        double frq = legacy && freq == 0 ? 0.15 : clamp(freq, 0, 6.283);
        double rot = legacy && rotateSpeed == 0 ? 4.0 : clamp(rotateSpeed, -45, 45);
        double hsv = legacy && hsvSpeed == 0 ? 3.0 : clamp(hsvSpeed, 0, 60);
        double ph = Double.isFinite(phase) ? ((phase % 360.0) + 360.0) % 360.0 : 0;
        double sat = legacy && saturation == 0 ? 1.0 : clamp(saturation, 0, 1);
        double val = legacy && value == 0 ? 1.0 : clamp(value, 0, 1);
        int st = strobeTicks <= 0 ? 4 : Math.clamp(strobeTicks, 1, 100);
        double bp = breathePeriod <= 0 || !Double.isFinite(breathePeriod) ? 3.0 : clamp(breathePeriod, 0.3, 20.0);
        double fs = flowSpeed <= 0 || !Double.isFinite(flowSpeed) ? 4.0 : clamp(flowSpeed, 0.5, 20.0);
        double fw = flowWidth <= 0 || !Double.isFinite(flowWidth) ? 3.0 : clamp(flowWidth, 1.0, 12.0);
        double fg = flowGap <= 0 || !Double.isFinite(flowGap) ? 2.0 : clamp(flowGap, 0.5, 12.0);
        int fc = Math.clamp(flowCount, 0, 2047);
        int fls = fc > 0 ? Math.clamp(flowSlot, 0, fc - 1) : 0;
        int ct = carouselTicks <= 0 ? 5 : Math.clamp(carouselTicks, 1, 100);
        int cc = Math.max(0, carouselCount);
        int cs = cc > 0 ? Math.clamp(carouselSlot, 0, cc - 1) : 0;
        return new EffectSpec(mov, amp, frq, rot, cm, hsv, ph, sat, val,
                strobe, st, holdStrobe, breathe, bp, flow, fDir, fs, fw, fg, fls, fc,
                Math.max(0, delayTicks), cs, cc, ct, instantSwitch, streamSmooth, startTime);
    }

    public EffectSpec restart(long now) {
        return new EffectSpec(movement, amplitude, freq, rotateSpeed, colorMode, hsvSpeed, phase, saturation, value,
                strobe, strobeTicks, false, breathe, breathePeriod, flow, flowDirection, flowSpeed, flowWidth, flowGap,
                flowSlot, flowCount, delayTicks, carouselSlot, carouselCount, carouselTicks, false, false, now);
    }

    public EffectSpec withRuntime(boolean hold, int delay, int slot, int count, int ticks, int fSlot, int fCount, boolean instant) {
        return withRuntime(hold, delay, slot, count, ticks, fSlot, fCount, instant, false);
    }

    public EffectSpec withRuntime(boolean hold, int delay, int slot, int count, int ticks, int fSlot, int fCount, boolean instant, boolean smooth) {
        int fc = Math.clamp(fCount, 0, 2047);
        int fls = fc > 0 ? Math.clamp(fSlot, 0, fc - 1) : 0;
        return new EffectSpec(movement, amplitude, freq, rotateSpeed, colorMode, hsvSpeed, phase, saturation, value,
                strobe, strobeTicks, hold, breathe, breathePeriod, flow, flowDirection, flowSpeed, flowWidth, flowGap,
                fls, fc, Math.max(0, delay), count > 0 ? slot : 0, Math.max(0, count),
                Math.clamp(ticks <= 0 ? 5 : ticks, 1, 100), instant, !instant && smooth, startTime);
    }

    public EffectSpec fixedForward() {
        if ("STATIC".equals(movement)) return this;
        return new EffectSpec("STATIC", amplitude, freq, rotateSpeed, colorMode, hsvSpeed, phase, saturation, value,
                strobe, strobeTicks, holdStrobe, breathe, breathePeriod, flow, flowDirection, flowSpeed, flowWidth, flowGap,
                flowSlot, flowCount, delayTicks, carouselSlot, carouselCount, carouselTicks, instantSwitch, streamSmooth, startTime);
    }

    private static double clamp(double v, double lo, double hi) {
        return Double.isFinite(v) ? Math.clamp(v, lo, hi) : lo;
    }
}

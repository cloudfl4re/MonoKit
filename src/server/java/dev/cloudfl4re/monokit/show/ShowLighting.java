package dev.cloudfl4re.monokit.show;

import dev.cloudfl4re.monokit.model.EffectEvaluator;
import dev.cloudfl4re.monokit.model.EffectSpec;
import dev.cloudfl4re.monokit.model.LightingState;

public final class ShowLighting {
    private ShowLighting() {}

    public static boolean animated(LightingState cue) {
        var effect = cue.effect();
        return cue.enabled() && (effect.breathe() || effect.strobe() || effect.flow()
                || !"STATIC".equals(effect.movement()) || !"MANUAL".equals(effect.colorMode()));
    }

    public static LightingState frame(LightingState cue, int timeMs, int slot, int count) {
        var effect = cue.effect();
        var runtime = effect.withRuntime(false, effect.delayTicks(), -1, 0, 5, slot, count, effect.instantSwitch(), effect.streamSmooth());
        var output = EffectEvaluator.evaluateElapsed(cue.withEffect(runtime, 0), timeMs);
        return new LightingState(cue.enabled() && output.brightness() > 0, output.color(), output.brightness(),
                output.pan(), output.tilt(), cue.angle(), cue.length(), cue.beamCount(), cue.fanAngle(), cue.fanRoll(),
                cue.thickness(), cue.laserSheet(), EffectSpec.none(), 0, cue.followTarget());
    }
}

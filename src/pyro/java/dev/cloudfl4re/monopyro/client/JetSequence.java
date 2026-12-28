package dev.cloudfl4re.monopyro.client;

import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.Settings;
import dev.cloudfl4re.monopyro.audio.StageSounds;
import dev.cloudfl4re.monopyro.net.Shot;
import net.minecraft.sounds.SoundEvent;

abstract class JetSequence extends Sequence {
    private final SoundEvent startSound, loopSound, endSound;
    private final float startGain, loopGain, endGain;
    final double phase;
    private final double lengthFactor;
    private final double widthFactor;
    private int transition;
    private boolean held;
    boolean present;
    int sprayTicks;
    double reach, width, flight;
    double spread, fallTicks, lingerTicks;
    float strength, light;
    int color;

    JetSequence(Shot shot, int detail, PyroPool pool) {
        super(shot, detail, pool);
        switch (shot.kind()) {
            case FLAME, TRIPLE_FLAME -> {
                boolean triple = shot.kind() == DeviceKind.TRIPLE_FLAME;
                lengthFactor = random.nextDouble(.88, 1.12);
                widthFactor = random.nextDouble(.86, 1.16);
                startSound = StageSounds.FLAME_START.get();
                loopSound = StageSounds.FLAME_LOOP.get();
                endSound = StageSounds.FLAME_END.get();
                startGain = triple ? .9f : .75f;
                loopGain = triple ? .69f : .57f;
                endGain = triple ? .86f : .72f;
            }
            case SPARK -> {
                lengthFactor = widthFactor = 1;
                startSound = StageSounds.SPARK_START.get();
                loopSound = StageSounds.SPARK_LOOP.get();
                endSound = StageSounds.SPARK_END.get();
                startGain = .74f;
                loopGain = .51f;
                endGain = .58f;
            }
            case SMOKE -> {
                lengthFactor = random.nextDouble(.93, 1.07);
                widthFactor = random.nextDouble(.93, 1.07);
                startSound = StageSounds.SMOKE_START.get();
                loopSound = StageSounds.SMOKE_LOOP.get();
                endSound = StageSounds.SMOKE_END.get();
                startGain = .62f;
                loopGain = .55f;
                endGain = .66f;
            }
            case CONFETTI -> {
                lengthFactor = widthFactor = 1;
                startSound = StageSounds.CONFETTI_START.get();
                loopSound = StageSounds.CONFETTI_LOOP.get();
                endSound = StageSounds.CONFETTI_END.get();
                startGain = .85f;
                loopGain = .46f;
                endGain = .58f;
            }
            default -> throw new IllegalArgumentException();
        }
        phase = random.nextDouble(Math.TAU);
        sprayTicks = settings.ticks();
        interpolate(1);
    }

    void hold() {
        held = present = true;
    }

    boolean held() {
        return held;
    }

    void release() {
        held = false;
        sprayTicks = age;
    }

    void retarget(Shot target) {
        if (settings.equals(target.settings())) return;
        settings = target.settings();
        transition = 5;
    }

    private void interpolate(double weight) {
        double length = settings.length() * lengthFactor;
        reach += (length - reach) * weight;
        switch (shot.kind()) {
            case FLAME, TRIPLE_FLAME -> {
                spread += (settings.spread() - spread) * weight;
                width += ((.14 + length * .077) * widthFactor - width) * weight;
                flight = 4.6 + Math.sqrt(reach) * 1.4;
                color = Settings.FLAME_COLOR;
            }
            case SPARK -> {
                flight = 3.5 + Math.sqrt(reach) * .8;
                color = mix(color, settings.color() < 0 ? 0xffb732 : settings.color(), weight);
            }
            case SMOKE -> {
                width += (settings.width() * widthFactor - width) * weight;
                flight = 4.0 + .75 * Math.sqrt(reach);
                color = mix(color, settings.color() < 0 ? 0xf3faff : settings.color(), weight);
            }
            case CONFETTI -> {
                spread += (settings.spread() - spread) * weight;
                fallTicks += (settings.fallTicks() - fallTicks) * weight;
                lingerTicks += (settings.lingerTicks() - lingerTicks) * weight;
                color = settings.color();
            }
        }
        strength += (float) ((settings.density() * .01f - strength) * weight);
        light += (float) ((settings.light() * .01f - light) * weight);
    }

    @Override
    final boolean frame(int age, PyroAudio audio) {
        if (held) sprayTicks = age + 64;
        if (age > 0 && age < sprayTicks) alignMuzzle();
        if (transition > 0) interpolate(1.0 / transition--);
        if (age == 0 && sprayTicks > 0) {
            audio.hit(startSound, origin, startGain, shot.seed());
        }
        if (age < sprayTicks) {
            audio.loop(this, loopSound, loopGain);
        } else if (age == sprayTicks && age != 0) {
            audio.hit(endSound, origin, endGain, ~shot.seed());
        }
        return sprayTicks > 0 && jetFrame(age);
    }

    abstract boolean jetFrame(int age);
}

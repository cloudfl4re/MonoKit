package dev.cloudfl4re.monopyro.audio;

import dev.cloudfl4re.monopyro.MonoPyro;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class StageSounds {
    private static final DeferredRegister<SoundEvent> EVENTS = DeferredRegister.create(Registries.SOUND_EVENT, MonoPyro.RESOURCE_ID);
    public static final DeferredHolder<SoundEvent, SoundEvent> FLAME_START = sound("flame_start", 72);
    public static final DeferredHolder<SoundEvent, SoundEvent> FLAME_LOOP = sound("flame_loop", 64);
    public static final DeferredHolder<SoundEvent, SoundEvent> FLAME_END = sound("flame_end", 48);
    public static final DeferredHolder<SoundEvent, SoundEvent> SPARK_START = sound("spark_start", 56);
    public static final DeferredHolder<SoundEvent, SoundEvent> SPARK_LOOP = sound("spark_loop", 48);
    public static final DeferredHolder<SoundEvent, SoundEvent> SPARK_END = sound("spark_end", 36);
    public static final DeferredHolder<SoundEvent, SoundEvent> SMOKE_START = sound("smoke_start", 52);
    public static final DeferredHolder<SoundEvent, SoundEvent> SMOKE_LOOP = sound("smoke_loop", 48);
    public static final DeferredHolder<SoundEvent, SoundEvent> SMOKE_END = sound("smoke_end", 36);
    public static final DeferredHolder<SoundEvent, SoundEvent> CONFETTI_START = sound("confetti_start", 64);
    public static final DeferredHolder<SoundEvent, SoundEvent> CONFETTI_LOOP = sound("confetti_loop", 48);
    public static final DeferredHolder<SoundEvent, SoundEvent> CONFETTI_END = sound("confetti_end", 36);
    public static final DeferredHolder<SoundEvent, SoundEvent> FIREWORK_LAUNCH = sound("firework_launch", 80);
    public static final DeferredHolder<SoundEvent, SoundEvent> FIREWORK_BURST = sound("firework_burst", 176);

    private StageSounds() {}

    private static DeferredHolder<SoundEvent, SoundEvent> sound(String key, int radius) {
        return EVENTS.register(key, () -> SoundEvent.createFixedRangeEvent(MonoPyro.id(key), radius));
    }

    public static void register(IEventBus bus) {
        EVENTS.register(bus);
    }
}

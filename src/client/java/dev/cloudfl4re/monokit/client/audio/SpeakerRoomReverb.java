package dev.cloudfl4re.monokit.client.audio;

import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.EXTEfx;

final class SpeakerRoomReverb implements AutoCloseable {
    private final int effect;
    private final int slot;

    private SpeakerRoomReverb(int effect, int slot) {
        this.effect = effect;
        this.slot = slot;
    }

    static SpeakerRoomReverb create() {
        int effect = EXTEfx.alGenEffects();
        int slot = EXTEfx.alGenAuxiliaryEffectSlots();
        var reverb = new SpeakerRoomReverb(effect, slot);
        if (effect == 0 || slot == 0) {
            reverb.close();
            AL10.alGetError();
            return null;
        }
        EXTEfx.alEffecti(effect, EXTEfx.AL_EFFECT_TYPE, EXTEfx.AL_EFFECT_REVERB);
        EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DENSITY, 0.80f);
        EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DIFFUSION, 0.90f);
        EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_GAIN, 0.32f);
        EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_GAINHF, 0.85f);
        EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DECAY_TIME, 0.46f);
        EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DECAY_HFRATIO, 0.80f);
        EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_REFLECTIONS_GAIN, 0.55f);
        EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_REFLECTIONS_DELAY, 0.012f);
        EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_LATE_REVERB_GAIN, 0.90f);
        EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_LATE_REVERB_DELAY, 0.020f);
        EXTEfx.alAuxiliaryEffectSloti(slot, EXTEfx.AL_EFFECTSLOT_EFFECT, effect);
        EXTEfx.alAuxiliaryEffectSlotf(slot, EXTEfx.AL_EFFECTSLOT_GAIN, 0.42f);
        if (AL10.alGetError() != AL10.AL_NO_ERROR) {
            reverb.close();
            return null;
        }
        return reverb;
    }

    void attach(int source) {
        AL11.alSource3i(source, EXTEfx.AL_AUXILIARY_SEND_FILTER, slot, 0, EXTEfx.AL_FILTER_NULL);
    }

    @Override
    public void close() {
        if (slot != 0) EXTEfx.alDeleteAuxiliaryEffectSlots(slot);
        if (effect != 0) EXTEfx.alDeleteEffects(effect);
    }
}

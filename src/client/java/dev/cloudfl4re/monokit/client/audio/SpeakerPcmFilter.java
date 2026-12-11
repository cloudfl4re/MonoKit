package dev.cloudfl4re.monokit.client.audio;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.UUID;

final class SpeakerPcmFilter {
    private static final float TONE_CROSSOVER_HZ = 1500.0f;
    private static final float BLEND_SECONDS = 0.025f;
    private static final float EARLY_FEEDBACK = 0.5f;
    private static final float LATE_FEEDBACK = 0.4f;
    private final int pattern;
    private AllPass early;
    private AllPass late;
    private int sampleRate;
    private float low;
    private float lowBlend;
    private float blend;
    private float lowGain = 1.0f;
    private float highGain = 1.0f;
    private float blendStep;

    SpeakerPcmFilter(UUID speakerId) {
        pattern = speakerId.hashCode();
    }

    boolean shouldProcess(float targetBlend, float targetLowGain, float targetHighGain) {
        return targetBlend > 0.0f || blend > 0.0f
                || targetLowGain != 1.0f || lowGain != 1.0f || targetHighGain != 1.0f || highGain != 1.0f;
    }

    void write(byte[] pcm, int length, int rate, float targetBlend, float targetLowGain, float targetHighGain, ByteBuffer output) {
        if (sampleRate != rate) configure(rate);
        for (int i = 0; i < length; i += 2) {
            float sample = (short) ((pcm[i] & 0xff) | (pcm[i + 1] << 8));
            low += lowBlend * (sample - low);
            lowGain = approach(lowGain, targetLowGain);
            highGain = approach(highGain, targetHighGain);
            float shaped = low * lowGain + (sample - low) * highGain;
            if (blend != targetBlend) {
                blend = approach(blend, targetBlend);
                early.setBlend(blend, EARLY_FEEDBACK);
                late.setBlend(blend, LATE_FEEDBACK);
            }
            if (blend > 0.0f) shaped = late.apply(early.apply(shaped));
            output.putShort((short) Math.clamp(Math.round(shaped), Short.MIN_VALUE, Short.MAX_VALUE));
        }
    }

    private float approach(float current, float target) {
        return current + Math.clamp(target - current, -blendStep, blendStep);
    }

    void reset() {
        sampleRate = 0;
        resetState();
    }

    private void configure(int rate) {
        sampleRate = rate;
        resetState();
        lowBlend = (float) -Math.expm1(-2.0 * Math.PI * TONE_CROSSOVER_HZ / rate);
        blendStep = 1.0f / (BLEND_SECONDS * rate);
        double earlyDelay = 0.0005 + (pattern & 0xffff) / 65535.0 * 0.0012;
        double lateDelay = 0.0024 + (pattern >>> 16) / 65535.0 * 0.0022;
        early = new AllPass(Math.max(1, (int) Math.round(rate * earlyDelay)));
        late = new AllPass(Math.max(1, (int) Math.round(rate * lateDelay)));
    }

    private void resetState() {
        low = 0.0f;
        blend = 0.0f;
        lowGain = 1.0f;
        highGain = 1.0f;
    }

    private static final class AllPass {
        private final float[] delay;
        private float feedback = 1.0f;
        private float transfer;
        private int index;

        private AllPass(int samples) {
            delay = new float[samples];
        }

        private void setBlend(float blend, float fullFeedback) {
            feedback = 1.0f - (1.0f - fullFeedback) * blend;
            transfer = (float) Math.sqrt(1.0f - feedback * feedback);
            if (blend == 0.0f) {
                Arrays.fill(delay, 0.0f);
                index = 0;
            }
        }

        private float apply(float sample) {
            float delayed = delay[index];
            float result = feedback * sample + transfer * delayed;
            delay[index] = transfer * sample - feedback * delayed;
            if (++index == delay.length) index = 0;
            return result;
        }
    }
}

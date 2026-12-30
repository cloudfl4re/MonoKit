package dev.cloudfl4re.monokit.client.audio;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.UUID;

final class SpeakerPcmFilter {
    enum CrossoverMode {
        FULL_RANGE,
        SUB_LPF,
        TOP_HPF
    }

    private static final float TONE_CROSSOVER_HZ = 1500.0f;
    private static final float SUB_CROSSOVER_HZ = 100.0f;
    private static final float SUB_MAKEUP_GAIN = 1.48f;
    private static final float SOFT_CLIP_THRESHOLD = 28000.0f;
    private static final float SOFT_CLIP_HEADROOM = Short.MAX_VALUE - SOFT_CLIP_THRESHOLD;
    private static final float EXCURSION_NORM_SCALE = 11000.0f;
    private static final float BLEND_SECONDS = 0.025f;
    private static final float EARLY_FEEDBACK = 0.5f;
    private static final float LATE_FEEDBACK = 0.4f;
    private final int pattern;
    private final Biquad lp1 = new Biquad();
    private final Biquad lp2 = new Biquad();
    private final Biquad hp1 = new Biquad();
    private final Biquad hp2 = new Biquad();
    private AllPass early;
    private AllPass late;
    private int sampleRate;
    private float low;
    private float lowBlend;
    private float blend;
    private float hpfMix;
    private float lowGain = 1.0f;
    private float highGain = 1.0f;
    private float blendStep;

    SpeakerPcmFilter(UUID speakerId) {
        pattern = speakerId.hashCode();
    }

    boolean shouldProcess(CrossoverMode mode, float targetBlend, float targetLowGain, float targetHighGain) {
        if (mode == CrossoverMode.SUB_LPF || mode == CrossoverMode.TOP_HPF || hpfMix > 0.0f) return true;
        return targetBlend > 0.0f || blend > 0.0f
                || targetLowGain != 1.0f || lowGain != 1.0f || targetHighGain != 1.0f || highGain != 1.0f;
    }

    float write(byte[] pcm, int length, int rate, CrossoverMode mode,
                float targetBlend, float targetLowGain, float targetHighGain, ByteBuffer output) {
        if (sampleRate != rate) configure(rate);
        if (mode == CrossoverMode.SUB_LPF) {
            return writeSubwoofer(pcm, length, output);
        }
        float targetHpfMix = mode == CrossoverMode.TOP_HPF ? 1.0f : 0.0f;
        for (int i = 0; i < length; i += 2) {
            float sample = (short) ((pcm[i] & 0xff) | (pcm[i + 1] << 8));
            if (targetHpfMix > 0.0f || hpfMix > 0.0f) {
                hpfMix = approach(hpfMix, targetHpfMix);
                float highPassed = hp2.apply(hp1.apply(sample));
                sample = sample + hpfMix * (highPassed - sample);
                if (hpfMix == 0.0f && targetHpfMix == 0.0f) {
                    hp1.resetState();
                    hp2.resetState();
                }
            }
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
        return 0.0f;
    }

    private float writeSubwoofer(byte[] pcm, int length, ByteBuffer output) {
        double sumSq = 0.0;
        float peak = 0.0f;
        int count = length >>> 1;
        for (int i = 0; i < length; i += 2) {
            float sample = (short) ((pcm[i] & 0xff) | (pcm[i + 1] << 8));
            float filtered = lp2.apply(lp1.apply(sample)) * SUB_MAKEUP_GAIN;
            float limited = softLimit(filtered);
            float abs = Math.abs(limited);
            if (abs > peak) peak = abs;
            sumSq += (double) limited * limited;
            output.putShort((short) Math.clamp(Math.round(limited), Short.MIN_VALUE, Short.MAX_VALUE));
        }
        if (count <= 0) return 0.0f;
        float rms = (float) Math.sqrt(sumSq / count);
        return Math.clamp((rms * 0.70f + peak * 0.30f) / EXCURSION_NORM_SCALE, 0.0f, 1.0f);
    }

    private static float softLimit(float value) {
        float abs = Math.abs(value);
        if (abs <= SOFT_CLIP_THRESHOLD) return value;
        float excess = (abs - SOFT_CLIP_THRESHOLD) / SOFT_CLIP_HEADROOM;
        float compressed = SOFT_CLIP_THRESHOLD + SOFT_CLIP_HEADROOM * (float) Math.tanh(excess);
        return Math.copySign(compressed, value);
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
        double w0 = 2.0 * Math.PI * SUB_CROSSOVER_HZ / rate;
        double cos = Math.cos(w0);
        double alpha = Math.sin(w0) / Math.sqrt(2.0);
        double a0 = 1.0 + alpha;
        float a1 = (float) (-2.0 * cos / a0);
        float a2 = (float) ((1.0 - alpha) / a0);
        float lpB0 = (float) ((1.0 - cos) * 0.5 / a0);
        float lpB1 = (float) ((1.0 - cos) / a0);
        float hpB0 = (float) ((1.0 + cos) * 0.5 / a0);
        float hpB1 = (float) (-(1.0 + cos) / a0);
        lp1.setCoefficients(lpB0, lpB1, lpB0, a1, a2);
        lp2.setCoefficients(lpB0, lpB1, lpB0, a1, a2);
        hp1.setCoefficients(hpB0, hpB1, hpB0, a1, a2);
        hp2.setCoefficients(hpB0, hpB1, hpB0, a1, a2);
        double earlyDelay = 0.0005 + (pattern & 0xffff) / 65535.0 * 0.0012;
        double lateDelay = 0.0024 + (pattern >>> 16) / 65535.0 * 0.0022;
        early = new AllPass(Math.max(1, (int) Math.round(rate * earlyDelay)));
        late = new AllPass(Math.max(1, (int) Math.round(rate * lateDelay)));
    }

    private void resetState() {
        low = 0.0f;
        blend = 0.0f;
        hpfMix = 0.0f;
        lowGain = 1.0f;
        highGain = 1.0f;
        lp1.resetState();
        lp2.resetState();
        hp1.resetState();
        hp2.resetState();
    }

    private static final class Biquad {
        private float b0 = 1.0f;
        private float b1;
        private float b2;
        private float a1;
        private float a2;
        private float z1;
        private float z2;

        private void setCoefficients(float b0, float b1, float b2, float a1, float a2) {
            this.b0 = b0;
            this.b1 = b1;
            this.b2 = b2;
            this.a1 = a1;
            this.a2 = a2;
            resetState();
        }

        private void resetState() {
            z1 = 0.0f;
            z2 = 0.0f;
        }

        private float apply(float x) {
            float y = b0 * x + z1;
            z1 = b1 * x - a1 * y + z2;
            z2 = b2 * x - a2 * y;
            return y;
        }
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

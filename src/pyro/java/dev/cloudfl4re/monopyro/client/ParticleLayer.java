package dev.cloudfl4re.monopyro.client;

enum ParticleLayer {
    CORE(Pass.GLOW, true, 1.86f, 0.02f, false, 1f, 0f, false, false, false, 0f, 0f, 0f, 0f, false, 0f, 0f,
            0.45f, 0f, 0.90f, 1.60f,
            curve(0.76f, 1.52f, 1.67f, 0.33f),
            gradient(0xdfffffff, 0xffffffff, 0x88fff4cc, 0x00ffeeb4)),
    TONGUE(Pass.FLAME, false, 0f, 0f, false, 1f, 0f, true, false, false, 1.3f, 0.105f, 0.6f, 0.48f, false, 0f, 0f,
            0.45f, 0.16f, 0.14f, 1.65f,
            curve(0.42f, 1.18f, 1.49f, 0.78f),
            gradient(0xffffffff, 0xf0ffffeb, 0xd9ffd7a0, 0x9eff9747, 0x00f87124)),
    HAZE(Pass.GLOW, false, 0f, 0f, false, 1f, 0f, false, false, false, 0f, 0f, 0f, 0f, false, 0f, 0f,
            0.55f, 0f, 0.20f, 1.55f,
            curve(0.60f, 1.10f, 1.45f, 1.65f),
            gradient(0xffffffff, 0x75ffffff, 0x16ffffff, 0x00ffffff)),
    EMBER(Pass.GLOW, true, 2.2f, 0.02f, true, 0.928f, 1.0f, false, false, false, 0f, 0f, 0f, 0f, false, 0f, 0f,
            0.40f, 1f, 1.05f, 1.45f,
            curve(1f, 0.92f, 0.80f, 0.24f),
            gradient(0xffffffff, 0xebffffff, 0x66fff1d9, 0x00ffecd5)),
    SPARK_STREAM(Pass.GLOW, true, 3.2f, .02f, true, .935f, .95f, false, false, false, 0f, 0f, 0f, 0f, false, 0f, 0f,
            .4f, 1f, 1.18f, 1.15f,
            curve(1f, .96f, .78f, .28f),
            gradient(0xffffffff, 0xfffffdf6, 0xe6fff5e0, 0x00ffeac4)),
    SPARK_FLECK(Pass.GLOW, true, 1.55f, .02f, true, .945f, 1.18f, false, false, false, 0f, 0f, 0f, 0f, true, .22f, .05f,
            .4f, 1f, 1.04f, 1.15f,
            curve(.85f, .98f, .79f, .32f),
            gradient(0xffffffff, 0xfffffaf0, 0xfafff2d8, 0xaaffe6ba, 0x00ffdca0)),
    PLUME(Pass.SMOKE, false, 0f, 0f, false, 1f, 0f, true, false, false, 0.43f, 0.22f, 0.6f, 0.48f, false, 0f, 0f,
            0.58f, 0.042f, 0.18f, 1.0f,
            curve(0.20f, 0.65f, 0.91f, 1.28f),
            gradient(0x00ffffff, 0xbdffffff, 0x49e1e3e9, 0x00dbdfe9)),
    COMET(Pass.GLOW, false, 0f, 0f, true, FireworkSequence.DRAG, 0f, false, false, false, 0f, 0f, 0f, 0f, true, 0.43f, 0.06f,
            0.40f, 0f, 0.95f, 1.40f,
            curve(1.12f, 0.84f, 0.71f, 0.60f),
            gradient(0xffffffff, 0xffffffff, 0xffffffff)),
    STAR(Pass.GLOW, false, 0f, 0f, true, 0.955f, 0.43f, false, false, false, 0f, 0f, 0f, 0f, true, 0.43f, 0.06f,
            0.40f, 0f, 1.15f, 1.40f,
            curve(1f, 0.92f, 0.80f, 0.24f),
            gradient(0xffffffff, 0xffffffff, 0xeafff1dd, 0xafffe6cf, 0x00ffe2ba)),
    WILLOW(Pass.GLOW, false, 0f, 0f, true, 0.955f, 0.83f, false, false, false, 0f, 0f, 0f, 0f, true, 0.58f, 0.06f,
            0.40f, 0f, 1.15f, 1.40f,
            curve(1f, 0.92f, 0.80f, 0.24f),
            gradient(0xffffffff, 0xffffffff, 0xeafff1dd, 0xafffe6cf, 0x00ffe2ba)),
    DUST(Pass.GLOW, false, 0f, 0f, true, 0.955f, 0.66f, false, false, false, 0f, 0f, 0f, 0f, false, 0f, 0f,
            0.40f, 1f, 1.05f, 1.40f,
            curve(1f, 0.92f, 0.80f, 0.24f),
            gradient(0xffffffff, 0xebffffff, 0x66fff1d9, 0x00ffecd5)),
    FLASH(Pass.GLOW, false, 0f, 0f, false, 1f, 0f, false, false, false, 0f, 0f, 0f, 0f, false, 0f, 0f,
            0.55f, 0f, 0.85f, 1.45f,
            curve(0.60f, 1.10f, 1.45f, 1.65f),
            gradient(0xffffffff, 0x75ffffff, 0x16ffffff, 0x00ffffff)),
    VAPOR(Pass.SMOKE, false, 0f, 0f, true, 0.78f, -0.10f, true, true, true, 0.40f, 0.11f, 0.55f, 0.55f, false, 0f, 0f,
            0.58f, 0.042f, 0.18f, 1.0f,
            bezierCurve(0.24f, 0.72f, 1.18f, 1.56f),
            gradient(new float[]{0f, 0.20f, 0.48f, 0.76f, 1f},
                    new int[]{0xf2ffffff, 0xffffffff, 0xebf2f6ff, 0x7ae5ecf7, 0x00e2eaf5})),
    JET_LIGHT(Pass.SMOKE, false, 0f, 0f, true, 0.78f, -0.06f, false, false, false, 0f, 0f, 0f, 0f, false, 0f, 0f,
            0.0f, 0.018f, 0.18f, 1.0f,
            bezierCurve(0.26f, 0.46f, 0.76f, 1.06f),
            gradient(new float[]{0f, 0.24f, 0.58f, 0.84f, 1f},
                    new int[]{0xf5ffffff, 0xffffffff, 0xb8ffffff, 0x44ffffff, 0x00ffffff})),
    BILLOW(Pass.SMOKE, false, 0f, 0f, true, 0.90f, -0.09f, true, true, false, 0.42f, 0.16f, 0.70f, 0.60f, false, 0f, 0f,
            0.58f, 0.042f, 0.18f, 1.0f,
            bezierCurve(0.58f, 1.04f, 1.40f, 1.84f),
            gradient(new float[]{0f, 0.16f, 0.42f, 0.72f, 1f},
                    new int[]{0x08ffffff, 0xeaffffff, 0xd4edf3fc, 0x66e1e9f6, 0x00e6eaf1})),
    MIST(Pass.SMOKE, false, 0f, 0f, true, 0.89f, -0.08f, true, true, false, 0.42f, 0.20f, 0.70f, 0.58f, false, 0f, 0f,
            0.58f, 0.042f, 0.18f, 1.0f,
            bezierCurve(0.44f, 0.86f, 1.38f, 1.90f),
            gradient(new float[]{0f, 0.18f, 0.48f, 0.76f, 1f},
                    new int[]{0x00ffffff, 0xb8ffffff, 0x80e6edf7, 0x34e2e9f5, 0x00e1e8f6})),
    RIBBON(0.35f, 0.82f, 0.895f),
    CONFETTI(1f, 0.84f, 0.865f);

    enum Pass {
        SMOKE,
        CONFETTI,
        FLAME,
        GLOW
    }

    static final int LUT_SIZE = 64;
    static final float GRAVITY_PER_TICK_SQ = 0.024525002f;
    static final ParticleLayer[] VALUES = values();
    static final float[] TRAIL_WIDTH_LUT = curve(0.12f, 0.24f, 0.33f, 0.42f);
    static final float[] TRAIL_COLOR_LUT = gradient(0x00ffffff, 0x55ffddb3, 0xa6fff4da, 0xf0ffffff);
    static final float[] TRAIL_LIFE_COLOR_LUT = gradient(0xffffffff, 0xfaffefd5, 0xbfffc488);

    final Pass pass;
    final boolean stretched;
    final float lengthScale;
    final float velocityScale;
    final boolean physics;
    final float friction;
    final float gravityPerTick;
    final boolean noise;
    final boolean coherentNoise;
    final boolean rampNoise;
    final float noiseFreq;
    final float noiseAmp;
    final float noiseVert;
    final float noiseSpeed;
    final boolean trail;
    final float trailLifeRatio;
    final float trailMinDist;
    final float softDepthFactor;
    final float shaderParam0;
    final float shaderParam1;
    final float colorGamma;
    final float[] sizeLut;
    final float[] colorLut;

    ParticleLayer(float initialSize, float fadeStart, float launchDrag) {
        this(Pass.CONFETTI, false, 0f, 0f, false, launchDrag, 0f, false, false, false, 0f, 0f, 0f, 0f,
                false, 0f, 0f, 0f, 0f, 0f, 1f, new float[LUT_SIZE + 1], new float[(LUT_SIZE + 1) * 4]);
        for (int i = 0; i <= LUT_SIZE; i++) {
            float t = i / (float) LUT_SIZE;
            float u = Math.min(1f, t / .065f);
            sizeLut[i] = initialSize + (1f - initialSize) * u * u * (3f - 2f * u);
            float fade = Math.max(0f, (t - fadeStart) / (1f - fadeStart));
            int base = i * 4;
            colorLut[base] = colorLut[base + 1] = colorLut[base + 2] = 1f;
            colorLut[base + 3] = 1f - fade * fade * (3f - 2f * fade);
        }
    }

    ParticleLayer(Pass pass, boolean stretched, float lengthScale, float velocityScale,
                  boolean physics, float friction, float gravityFactor,
                  boolean noise, boolean coherentNoise, boolean rampNoise,
                  float noiseFreq, float noiseAmp, float noiseVert, float noiseSpeed,
                  boolean trail, float trailLifeRatio, float trailMinDist,
                  float softDepthFactor, float shaderParam0, float shaderParam1, float colorGamma,
                  float[] sizeLut, float[] colorLut) {
        this.pass = pass;
        this.stretched = stretched;
        this.lengthScale = lengthScale;
        this.velocityScale = velocityScale;
        this.physics = physics;
        this.friction = friction;
        this.gravityPerTick = gravityFactor * GRAVITY_PER_TICK_SQ;
        this.noise = noise;
        this.coherentNoise = coherentNoise;
        this.rampNoise = rampNoise;
        this.noiseFreq = noiseFreq;
        this.noiseAmp = noiseAmp;
        this.noiseVert = noiseVert;
        this.noiseSpeed = noiseSpeed;
        this.trail = trail;
        this.trailLifeRatio = trailLifeRatio;
        this.trailMinDist = trailMinDist;
        this.softDepthFactor = softDepthFactor;
        this.shaderParam0 = shaderParam0;
        this.shaderParam1 = shaderParam1;
        this.colorGamma = colorGamma;
        this.sizeLut = sizeLut;
        this.colorLut = colorLut;
    }

    boolean trail() {
        return trail;
    }

    float sampleSize(float t) {
        float pos = Math.clamp(t, 0f, 1f) * LUT_SIZE;
        int idx = (int) pos;
        if (idx >= LUT_SIZE) return sizeLut[LUT_SIZE];
        float frac = pos - idx;
        return sizeLut[idx] + (sizeLut[idx + 1] - sizeLut[idx]) * frac;
    }

    static float sampleScalar(float[] lut, float t) {
        float pos = Math.clamp(t, 0f, 1f) * LUT_SIZE;
        int idx = (int) pos;
        if (idx >= LUT_SIZE) return lut[LUT_SIZE];
        float frac = pos - idx;
        return lut[idx] + (lut[idx + 1] - lut[idx]) * frac;
    }

    static void sampleColor(float[] lut, float t, float[] out4) {
        float pos = Math.clamp(t, 0f, 1f) * LUT_SIZE;
        int idx = (int) pos;
        if (idx >= LUT_SIZE) {
            int base = LUT_SIZE * 4;
            out4[0] = lut[base];
            out4[1] = lut[base + 1];
            out4[2] = lut[base + 2];
            out4[3] = lut[base + 3];
            return;
        }
        float frac = pos - idx;
        int a = idx * 4;
        int b = a + 4;
        out4[0] = lut[a] + (lut[b] - lut[a]) * frac;
        out4[1] = lut[a + 1] + (lut[b + 1] - lut[a + 1]) * frac;
        out4[2] = lut[a + 2] + (lut[b + 2] - lut[a + 2]) * frac;
        out4[3] = lut[a + 3] + (lut[b + 3] - lut[a + 3]) * frac;
    }

    private static float[] curve(float a, float b, float c, float d) {
        float[] lut = new float[LUT_SIZE + 1];
        float[] xs = {0f, 0.33f, 0.67f, 1f};
        float[] ys = {a, b, c, d};
        for (int i = 0; i <= LUT_SIZE; i++) {
            float t = i / (float) LUT_SIZE;
            int seg = t < xs[1] ? 0 : t < xs[2] ? 1 : 2;
            float u = (t - xs[seg]) / (xs[seg + 1] - xs[seg]);
            float s = u * u * (3f - 2f * u);
            lut[i] = ys[seg] + (ys[seg + 1] - ys[seg]) * s;
        }
        return lut;
    }

    private static float[] bezierCurve(float a, float b, float c, float d) {
        float[] lut = new float[LUT_SIZE + 1];
        for (int i = 0; i <= LUT_SIZE; i++) {
            float t = i / (float) LUT_SIZE;
            float inv = 1f - t;
            lut[i] = inv * inv * inv * a
                    + 3f * inv * inv * t * b
                    + 3f * inv * t * t * c
                    + t * t * t * d;
        }
        return lut;
    }

    private static float[] gradient(int... argb) {
        float[] lut = new float[(LUT_SIZE + 1) * 4];
        int last = argb.length - 1;
        for (int i = 0; i <= LUT_SIZE; i++) {
            float pos = (i / (float) LUT_SIZE) * last;
            int seg = Math.min(last - 1, (int) pos);
            float frac = pos - seg;
            int c0 = argb[seg];
            int c1 = argb[Math.min(last, seg + 1)];
            int base = i * 4;
            lut[base] = lerpChannel((c0 >> 16) & 255, (c1 >> 16) & 255, frac);
            lut[base + 1] = lerpChannel((c0 >> 8) & 255, (c1 >> 8) & 255, frac);
            lut[base + 2] = lerpChannel(c0 & 255, c1 & 255, frac);
            lut[base + 3] = lerpChannel((c0 >>> 24) & 255, (c1 >>> 24) & 255, frac);
        }
        return lut;
    }

    private static float[] gradient(float[] stops, int[] argb) {
        float[] lut = new float[(LUT_SIZE + 1) * 4];
        int last = argb.length - 1;
        for (int i = 0; i <= LUT_SIZE; i++) {
            float t = i / (float) LUT_SIZE;
            int seg = 0;
            while (seg < last - 1 && t > stops[seg + 1]) {
                seg++;
            }
            float span = stops[seg + 1] - stops[seg];
            float frac = span > 1e-6f ? Math.clamp((t - stops[seg]) / span, 0f, 1f) : 0f;
            int c0 = argb[seg];
            int c1 = argb[seg + 1];
            int base = i * 4;
            lut[base] = lerpChannel((c0 >> 16) & 255, (c1 >> 16) & 255, frac);
            lut[base + 1] = lerpChannel((c0 >> 8) & 255, (c1 >> 8) & 255, frac);
            lut[base + 2] = lerpChannel(c0 & 255, c1 & 255, frac);
            lut[base + 3] = lerpChannel((c0 >>> 24) & 255, (c1 >>> 24) & 255, frac);
        }
        return lut;
    }

    private static float lerpChannel(int a, int b, float f) {
        return (a + (b - a) * f) / 255f;
    }
}

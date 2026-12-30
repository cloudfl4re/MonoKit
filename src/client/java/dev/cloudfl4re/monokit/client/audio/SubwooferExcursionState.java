package dev.cloudfl4re.monokit.client.audio;

import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;

public final class SubwooferExcursionState {
    private static final float MAX_EXCURSION = 0.024f;
    private static final float MAX_ANIM_DIST_SQ = 48.0f * 48.0f;
    private static final float FADE_START_DIST_SQ = 32.0f * 32.0f;
    private static final long STALE_TIMEOUT_MS = 140L;
    private static final ConcurrentHashMap<BlockPos, Entry> ENTRIES = new ConcurrentHashMap<>();

    private SubwooferExcursionState() {
    }

    public static void update(BlockPos pos, float level) {
        if (pos == null) return;
        float clamped = Math.clamp(level, 0.0f, 1.0f);
        Entry entry = ENTRIES.computeIfAbsent(pos.immutable(), ignored -> new Entry());
        float prev = entry.envelope;
        float alpha = clamped > prev ? 0.65f : 0.28f;
        entry.envelope = prev + (clamped - prev) * alpha;
        entry.updatedMs = System.currentTimeMillis();
    }

    public static void remove(BlockPos pos) {
        if (pos != null) ENTRIES.remove(pos);
    }

    public static void clear() {
        ENTRIES.clear();
    }

    public static float sampleLocalZOffset(BlockPos pos, float distSq) {
        if (pos == null || distSq > MAX_ANIM_DIST_SQ) return 0.0f;
        Entry entry = ENTRIES.get(pos);
        if (entry == null) return 0.0f;
        long age = System.currentTimeMillis() - entry.updatedMs;
        if (age > STALE_TIMEOUT_MS) return 0.0f;
        float decay = age <= 30L ? 1.0f : (float) Math.exp(-(age - 30L) / 42.0);
        float env = Math.clamp(entry.envelope * decay, 0.0f, 1.0f);
        if (env < 0.005f) return 0.0f;
        float distAtten = distSq > FADE_START_DIST_SQ
                ? 1.0f - (distSq - FADE_START_DIST_SQ) / (MAX_ANIM_DIST_SQ - FADE_START_DIST_SQ)
                : 1.0f;
        double seconds = System.nanoTime() * 1.0e-9;
        float wave = (float) (0.72 * Math.sin(seconds * 2.0 * Math.PI * 38.0)
                + 0.28 * Math.sin(seconds * 2.0 * Math.PI * 63.0));
        float offset = Math.clamp((0.35f * env + 0.65f * env * wave) * MAX_EXCURSION * distAtten,
                -MAX_EXCURSION, MAX_EXCURSION);
        return -offset;
    }

    private static final class Entry {
        volatile float envelope;
        volatile long updatedMs;
    }
}

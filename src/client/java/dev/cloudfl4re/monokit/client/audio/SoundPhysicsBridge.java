package dev.cloudfl4re.monokit.client.audio;

import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.EXTEfx;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class SoundPhysicsBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("MonoKit-Audio");
    private static final String MOD_ID = "sound_physics_remastered";
    private static final String API_CLASS = "com.sonicether.soundphysics.SoundPhysics";
    private static volatile Boolean available;
    private static volatile boolean contextReady;
    private static volatile long lastErrorLogMs;

    private SoundPhysicsBridge() {
    }

    public static boolean isAvailable() {
        Boolean cached = available;
        if (cached != null) return cached;
        boolean ok = false;
        if (ModList.get() != null && ModList.get().isLoaded(MOD_ID)) {
            try {
                Class.forName(API_CLASS, false, SoundPhysicsBridge.class.getClassLoader());
                ok = true;
            } catch (Throwable ignored) {
            }
        }
        available = ok;
        return ok;
    }

    public static void onContextCreated() {
        contextReady = false;
        if (!isAvailable()) return;
        try {
            SoundPhysicsBridgeImpl.initOnCurrentContext();
            contextReady = true;
            LOGGER.info("MonoKit spatial OpenAL initialized Sound Physics Remastered EFX integration");
        } catch (Throwable t) {
            logRateLimited("Failed to initialize Sound Physics Remastered EFX on MonoKit context", t);
        }
    }

    public static void onContextClosed() {
        contextReady = false;
    }

    public static boolean isActive() {
        if (!contextReady || !isAvailable()) return false;
        try {
            return SoundPhysicsBridgeImpl.isEnabled();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void syncConfigIfNeeded() {
        if (!contextReady || !isAvailable()) return;
        try {
            SoundPhysicsBridgeImpl.syncReverbParams();
        } catch (Throwable t) {
            logRateLimited("Failed to sync Sound Physics Remastered reverb params", t);
        }
    }

    public static Vec3 processSource(int sourceId, double x, double y, double z, boolean isMic) {
        if (!contextReady || !isAvailable()) return null;
        try {
            return SoundPhysicsBridgeImpl.processSource(sourceId, x, y, z, isMic);
        } catch (Throwable t) {
            logRateLimited("Sound Physics Remastered processing error", t);
            return null;
        }
    }

    public static void resetSource(int sourceId) {
        if (!contextReady || sourceId == 0) return;
        try {
            clearDirectOcclusion(sourceId);
            for (int send = 0; send < 4; send++) {
                AL11.alSource3i(sourceId, EXTEfx.AL_AUXILIARY_SEND_FILTER, EXTEfx.AL_EFFECTSLOT_NULL, send, EXTEfx.AL_FILTER_NULL);
            }
            AL10.alGetError();
        } catch (Throwable ignored) {
        }
    }

    static void clearDirectOcclusion(int sourceId) {
        AL11.alSourcei(sourceId, EXTEfx.AL_DIRECT_FILTER, EXTEfx.AL_FILTER_NULL);
        AL11.alSourcef(sourceId, EXTEfx.AL_AIR_ABSORPTION_FACTOR, 0.0f);
    }

    private static void logRateLimited(String message, Throwable t) {
        long now = System.currentTimeMillis();
        if (now - lastErrorLogMs >= 10_000L) {
            lastErrorLogMs = now;
            LOGGER.warn("{}: {}", message, t.getMessage());
        }
    }
}

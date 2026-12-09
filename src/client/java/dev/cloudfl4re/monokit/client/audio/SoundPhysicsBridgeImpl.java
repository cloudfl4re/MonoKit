package dev.cloudfl4re.monokit.client.audio;

import com.sonicether.soundphysics.SoundPhysics;
import com.sonicether.soundphysics.SoundPhysicsMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

final class SoundPhysicsBridgeImpl {
    private static final ResourceLocation SPEAKER_SOUND = ResourceLocation.fromNamespaceAndPath("monokit", "speaker");
    private static final ResourceLocation MIC_SOUND = ResourceLocation.fromNamespaceAndPath("monokit", "microphone");

    private SoundPhysicsBridgeImpl() {
    }

    static void initOnCurrentContext() {
        SoundPhysics.init();
    }

    static boolean isEnabled() {
        return SoundPhysicsMod.CONFIG != null
                && SoundPhysicsMod.CONFIG.enabled != null
                && Boolean.TRUE.equals(SoundPhysicsMod.CONFIG.enabled.get());
    }

    static void syncReverbParams() {
        if (isEnabled()) {
            SoundPhysics.syncReverbParams();
        }
    }

    static Vec3 processSource(int sourceId, double x, double y, double z, boolean isMic) {
        if (!isEnabled()) return null;
        SoundSource category = isMic ? SoundSource.VOICE : SoundSource.MASTER;
        ResourceLocation soundId = isMic ? MIC_SOUND : SPEAKER_SOUND;
        return SoundPhysics.processSound(sourceId, x, y, z, category, soundId, false);
    }
}

package dev.cloudfl4re.monokit;

import dev.cloudfl4re.monokit.client.audio.SpatialAudioEngine;
import dev.cloudfl4re.monokit.client.audio.SpeakerStreamRouter;
import dev.cloudfl4re.monokit.client.audio.VideoPlayerAudioBridge;
import dev.cloudfl4re.monokit.network.NetworkRegistration;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

@Mod(value = "monokit", dist = Dist.CLIENT)
public final class MonoKit {
    public MonoKit(IEventBus bus) {
        bus.addListener(NetworkRegistration::register);
        bus.addListener(MonoKit::clientSetup);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            VideoPlayerAudioBridge.shutdown();
            SpatialAudioEngine.shutdown();
        }, "MonoKit-AudioShutdown"));
    }

    private static void clientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            SpeakerStreamRouter.install();
            VideoPlayerAudioBridge.install();
        });
    }
}

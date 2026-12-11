package dev.cloudfl4re.monokit.console;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

@EventBusSubscriber(modid = "monokit_console", bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ConsoleRegistration {
    private ConsoleRegistration() {}

    @SubscribeEvent
    public static void keys(RegisterKeyMappingsEvent event) {
        event.register(ConsoleHost.KEY);
        event.register(ConsoleHost.SPAWN_IN_FRONT_KEY);
    }
}

package dev.cloudfl4re.monokit.console;

import dev.cloudfl4re.monokit.console.region.MkcSelectionState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@EventBusSubscriber(modid = "monokit_console", value = Dist.CLIENT)
public final class ConsoleEvents {
    private ConsoleEvents() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        while (ConsoleHost.KEY.consumeClick()) {
            ConsoleHost.toggle();
        }
        ConsoleHost.tick();
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        ConsoleHost.close();
        MkcSelectionState.clear();
    }
}

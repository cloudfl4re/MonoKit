package dev.cloudfl4re.monokit.console;

import dev.cloudfl4re.monokit.console.region.MkcSelectionState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@EventBusSubscriber(modid = "monokit_console", value = Dist.CLIENT)
public final class ConsoleEvents {
    private static boolean spawnKeyHeld;

    private ConsoleEvents() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        while (ConsoleHost.KEY.consumeClick()) {
            ConsoleHost.toggle();
        }
        while (ConsoleHost.SPAWN_IN_FRONT_KEY.consumeClick()) {
            if (!spawnKeyHeld) {
                spawnKeyHeld = true;
                ConsoleHost.spawnInFront();
            }
        }
        spawnKeyHeld = ConsoleHost.SPAWN_IN_FRONT_KEY.isDown();
        ConsoleHost.tick();
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        spawnKeyHeld = false;
        ConsoleHost.close();
        MkcSelectionState.clear();
    }
}

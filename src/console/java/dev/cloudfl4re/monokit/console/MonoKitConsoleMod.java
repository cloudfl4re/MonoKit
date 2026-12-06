package dev.cloudfl4re.monokit.console;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

@Mod(value = "monokit_console", dist = Dist.CLIENT)
public final class MonoKitConsoleMod {
    public MonoKitConsoleMod(IEventBus bus) {
        bus.addListener(MonoKitConsoleMod::clientSetup);
    }

    private static void clientSetup(FMLClientSetupEvent event) {
        ClientBridgeHook.install();
    }
}

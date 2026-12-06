package dev.cloudfl4re.monokit;

import dev.cloudfl4re.monokit.network.NetworkRegistration;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

@Mod(value = "monokit", dist = Dist.CLIENT)
public final class MonoKit {
    public MonoKit(IEventBus bus) { bus.addListener(NetworkRegistration::register); }
}

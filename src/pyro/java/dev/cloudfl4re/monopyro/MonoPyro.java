package dev.cloudfl4re.monopyro;

import dev.cloudfl4re.monopyro.audio.StageSounds;
import dev.cloudfl4re.monopyro.block.StageBlocks;
import dev.cloudfl4re.monopyro.command.StageCommands;
import dev.cloudfl4re.monopyro.net.Network;
import dev.cloudfl4re.monopyro.item.PyroBinderItem;
import dev.cloudfl4re.monopyro.server.Stages;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

@Mod(MonoPyro.ID)
public final class MonoPyro {
    public static final String ID = "monokit";
    public static final String RESOURCE_ID = "monopyro";

    public MonoPyro(IEventBus bus) {
        StageBlocks.register(bus);
        StageSounds.register(bus);
        bus.addListener(Network::register);
        NeoForge.EVENT_BUS.addListener(StageCommands::register);
        NeoForge.EVENT_BUS.addListener(Stages::afterTick);
        NeoForge.EVENT_BUS.addListener(Stages::unload);
        NeoForge.EVENT_BUS.addListener(Stages::logout);
        NeoForge.EVENT_BUS.addListener(Stages::changeDimension);
        NeoForge.EVENT_BUS.addListener(PyroBinderItem::leftClick);
        NeoForge.EVENT_BUS.addListener(PyroBinderItem::rightClick);
        NeoForge.EVENT_BUS.addListener(PyroBinderItem::logout);
        NeoForge.EVENT_BUS.addListener(PyroBinderItem::dimensionChange);
        NeoForge.EVENT_BUS.addListener(PyroBinderItem::unload);
        NeoForge.EVENT_BUS.addListener(PyroBinderItem::stopped);
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(RESOURCE_ID, path);
    }
}

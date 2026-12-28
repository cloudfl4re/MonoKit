package dev.cloudfl4re.monopyro.block;

import dev.cloudfl4re.monopyro.MonoPyro;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

final class StageCreativeTabs {
    static void register(IEventBus bus, DeferredRegister.Items devices) {
        var machines = devices.getEntries().stream().filter(item -> item != StageBlocks.PYRO_BINDER).toList();
        var tabs = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MonoPyro.RESOURCE_ID);
        tabs.register("stage", () -> CreativeModeTab.builder()
                .title(Component.translatable("itemGroup.monopyro.stage"))
                .icon(() -> new ItemStack(StageBlocks.FLAME.get()))
                .displayItems(machines)
                .build());
        tabs.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.REDSTONE_BLOCKS) {
                machines.forEach(device -> event.accept(device.get()));
            }
        });
    }

    private StageCreativeTabs() {}
}

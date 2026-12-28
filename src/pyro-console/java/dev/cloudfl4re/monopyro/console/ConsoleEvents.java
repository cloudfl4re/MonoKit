package dev.cloudfl4re.monopyro.console;

import com.mojang.blaze3d.platform.InputConstants;
import dev.cloudfl4re.monopyro.block.DeviceBlock;
import dev.cloudfl4re.monopyro.block.StageBlocks;
import dev.cloudfl4re.monopyro.net.ClientChannels;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

final class ConsoleEvents {
    private final KeyMapping open = new KeyMapping("key.monopyro.open", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, InputConstants.KEY_K, "key.categories.monopyro");
    private final ConsoleSession session = new ConsoleSession();

    ConsoleEvents(IEventBus bus) {
        bus.addListener(this::keys);
        bus.addListener(this::reload);
        ClientChannels.registerConsole(session::receive);
        NeoForge.EVENT_BUS.addListener(this::tick);
        NeoForge.EVENT_BUS.addListener(this::interact);
        NeoForge.EVENT_BUS.addListener(this::quit);
        NeoForge.EVENT_BUS.addListener(this::unload);
    }

    private void keys(RegisterKeyMappingsEvent event) { event.register(open); }

    private void reload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> session.reloadResources());
    }

    private void tick(ClientTickEvent.Post event) {
        session.tick();
        while (open.consumeClick()) session.toggle();
    }

    private void interact(PlayerInteractEvent.RightClickBlock event) {
        var mc = Minecraft.getInstance();
        if (!event.getLevel().isClientSide() || event.getEntity() != mc.player || event.getHand() != InteractionHand.MAIN_HAND
                || event.getEntity().isShiftKeyDown() || !session.allowed()) return;
        if (event.getEntity().isHolding(StageBlocks.PYRO_BINDER.get())) return;
        if (event.getLevel().getBlockState(event.getPos()).getBlock() instanceof DeviceBlock) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            session.openAt(event.getPos());
        }
    }

    private void quit(ClientPlayerNetworkEvent.LoggingOut event) { session.reset(); }
    private void unload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) session.reset();
    }
}

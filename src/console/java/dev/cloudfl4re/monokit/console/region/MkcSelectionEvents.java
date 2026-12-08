package dev.cloudfl4re.monokit.console.region;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;

@EventBusSubscriber(modid = "monokit_console", value = Dist.CLIENT)
public final class MkcSelectionEvents {
    private MkcSelectionEvents() {}

    @SubscribeEvent
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (!MkcSelectionState.isToolActive()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.screen != null) return;
        var held = mc.player.getMainHandItem();
        if (!held.isEmpty() && !held.is(Items.STICK)) return;
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return;

        ResourceLocation dim = mc.level.dimension().location();
        BlockPos pos = hit.getBlockPos();
        if (event.isAttack()) {
            MkcSelectionState.setPos1(dim, pos);
            event.setCanceled(true);
            event.setSwingHand(false);
            mc.player.displayClientMessage(Component.literal(
                    "[MKC] Pos1 (原点 0, 0, 0): " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ()), false);
        } else if (event.isUseItem()) {
            MkcSelectionState.setPos2(dim, pos);
            event.setCanceled(true);
            event.setSwingHand(false);
            String sizeText = MkcSelectionState.hasBoth()
                    ? (" (" + MkcSelectionState.sizeX() + "×" + MkcSelectionState.sizeY() + "×" + MkcSelectionState.sizeZ()
                    + ", " + MkcSelectionState.volume() + " 格)")
                    : "";
            mc.player.displayClientMessage(Component.literal(
                    "[MKC] Pos2: " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + sizeText), false);
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        ResourceLocation cur = MkcSelectionState.dimension();
        if (cur != null && !cur.equals(mc.level.dimension().location())) {
            MkcSelectionState.clear();
        }
    }
}

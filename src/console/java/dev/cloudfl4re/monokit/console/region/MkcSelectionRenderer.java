package dev.cloudfl4re.monokit.console.region;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid = "monokit_console", value = Dist.CLIENT)
public final class MkcSelectionRenderer {
    private MkcSelectionRenderer() {}

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        BlockPos p1 = MkcSelectionState.pos1();
        BlockPos p2 = MkcSelectionState.pos2();
        ResourceLocation dim = MkcSelectionState.dimension();
        if ((p1 == null && p2 == null) || dim == null) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !dim.equals(mc.level.dimension().location())) return;

        Vec3 cam = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        var bufferSource = mc.renderBuffers().bufferSource();
        var consumer = bufferSource.getBuffer(RenderType.lines());

        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);

        if (p1 != null && p2 != null) {
            BlockPos min = MkcSelectionState.minPos();
            BlockPos max = MkcSelectionState.maxPos();
            LevelRenderer.renderLineBox(
                    pose, consumer,
                    min.getX() - 0.002, min.getY() - 0.002, min.getZ() - 0.002,
                    max.getX() + 1.002, max.getY() + 1.002, max.getZ() + 1.002,
                    0.95f, 0.95f, 0.96f, 0.85f);
        }
        if (p1 != null) {
            LevelRenderer.renderLineBox(
                    pose, consumer,
                    p1.getX() - 0.006, p1.getY() - 0.006, p1.getZ() - 0.006,
                    p1.getX() + 1.006, p1.getY() + 1.006, p1.getZ() + 1.006,
                    0.30f, 0.76f, 0.54f, 1.0f);
        }
        if (p2 != null) {
            LevelRenderer.renderLineBox(
                    pose, consumer,
                    p2.getX() - 0.005, p2.getY() - 0.005, p2.getZ() - 0.005,
                    p2.getX() + 1.005, p2.getY() + 1.005, p2.getZ() + 1.005,
                    0.63f, 0.63f, 0.67f, 0.95f);
        }

        pose.popPose();
        bufferSource.endBatch(RenderType.lines());
    }
}

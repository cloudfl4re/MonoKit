package dev.cloudfl4re.monopyro.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.cloudfl4re.monopyro.api.DevicePose;
import dev.cloudfl4re.monopyro.block.DeviceBlock;
import dev.cloudfl4re.monopyro.block.DeviceEntity;
import dev.cloudfl4re.monopyro.client.DeviceModels.Part;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Quaternionf;

public final class DeviceBlockEntityRenderer implements BlockEntityRenderer<DeviceEntity> {
    private final ModelBlockRenderer renderer;

    public DeviceBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
        renderer = context.getBlockRenderDispatcher().getModelRenderer();
    }

    @Override
    public void render(DeviceEntity entity, float partialTick, PoseStack pose, MultiBufferSource buffers,
                       int packedLight, int packedOverlay) {
        var state = entity.getBlockState();
        var kind = entity.kind();
        var mount = entity.settings().mount();
        var facing = state.getValue(DeviceBlock.FACING);
        boolean powered = state.getValue(DeviceBlock.POWERED) || PyroClient.isActivelyFiring(entity.getBlockPos());
        entity.updatePose(partialTick);
        var art = DevicePose.articulate(kind, mount, facing, entity.smoothYaw(), entity.smoothTilt());
        var consumer = buffers.getBuffer(RenderType.cutout());

        pose.pushPose();
        pose.rotateAround(new Quaternionf(art.mountRot()), .5f, .5f, .5f);

        pose.pushPose();
        pose.rotateAround(Axis.YP.rotationDegrees((float) art.baseLocalYawDeg()), .5f, 0, .5f);
        renderPart(pose, consumer, state, DeviceModels.get(kind, Part.BASE, powered), packedLight, packedOverlay);
        pose.popPose();

        pose.pushPose();
        pose.rotateAround(Axis.YP.rotationDegrees((float) art.panLocalYawDeg()), .5f, 0, .5f);
        if (DevicePose.hasPan(kind)) {
            renderPart(pose, consumer, state, DeviceModels.get(kind, Part.PAN, powered), packedLight, packedOverlay);
        }
        var pivot = DevicePose.pivot(kind);
        pose.rotateAround(Axis.XP.rotationDegrees((float) art.headLocalTiltDeg()),
                (float) pivot.x, (float) pivot.y, (float) pivot.z);
        renderPart(pose, consumer, state, DeviceModels.get(kind, Part.HEAD, powered), packedLight, packedOverlay);
        pose.popPose();
        pose.popPose();
    }

    private void renderPart(PoseStack pose, VertexConsumer consumer, BlockState state, BakedModel model,
                            int packedLight, int packedOverlay) {
        renderer.renderModel(pose.last(), consumer, state, model, 1f, 1f, 1f, packedLight, packedOverlay,
                ModelData.EMPTY, RenderType.cutout());
    }

    @Override
    public int getViewDistance() {
        return 192;
    }

    @Override
    public AABB getRenderBoundingBox(DeviceEntity entity) {
        return new AABB(entity.getBlockPos()).inflate(1.75);
    }
}

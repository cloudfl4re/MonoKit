package dev.cloudfl4re.monokit.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.cloudfl4re.monokit.client.FixtureAnimation;
import dev.cloudfl4re.monokit.model.FixtureKind;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

public final class FixtureItemRenderer extends BlockEntityWithoutLevelRenderer {
    public FixtureItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var kind = FixtureItemData.kind(stack);
        if (kind == null) return;
        dev.cloudfl4re.monokit.model.EffectEvaluator.Output state = null;
        if (kind.emitsLight()) {
            var id = FixtureItemData.fixtureId(stack);
            if (id != null) state = FixtureAnimation.evaluate(id);
        }
        pose.pushPose();
        boolean inWorld = context == ItemDisplayContext.NONE;
        if (!kind.emitsLight() && !inWorld) {
            pose.translate(.5, .5, .5);
            float scale = switch (kind) {
                case TRUSS_1 -> .72f;
                case TRUSS_2 -> .45f;
                case TRUSS_3 -> .32f;
                case TRUSS_CORNER -> .75f;
                default -> .24f;
            };
            float shiftX = kind.isStraightTruss() && kind != FixtureKind.TRUSS_VERTICAL
                    ? -(kind.trussLength() - 1) * 0.5f : 0f;
            float shiftY = kind == FixtureKind.TRUSS_VERTICAL ? -2f : -0.5f;
            pose.scale(scale, scale, scale);
            pose.translate(shiftX, shiftY, 0);
        } else {
            pose.translate(.5, 0, .5);
            if (inWorld && kind.supportsVertical() && FixtureItemData.vertical(stack)) {
                float centerY = kind == FixtureKind.LINE ? 0.1319f : 0.285f;
                pose.translate(0, .5, 0);
                pose.mulPose(Axis.ZP.rotationDegrees(90));
                pose.translate(0, -centerY, 0);
            }
        }
        if (inWorld && !dev.cloudfl4re.monokit.client.IrisFixturePass.active()
                && !dev.cloudfl4re.monokit.client.IrisFixturePass.shadowPass()
                && dev.cloudfl4re.monokit.client.StaticFixturePass.defer(kind, state, pose, light, overlay)) {
            pose.popPose();
            return;
        }
        boolean deferred = inWorld && kind.emitsLight()
                && dev.cloudfl4re.monokit.client.IrisFixturePass.defer(kind, state, pose, overlay);
        PixelModelRenderer.render(kind, state, pose, buffers, light, overlay, deferred, inWorld);
        pose.popPose();
    }
}

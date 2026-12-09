package dev.cloudfl4re.monokit.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.cloudfl4re.monokit.client.ClientFixtures;
import dev.cloudfl4re.monokit.client.FixtureAnimation;
import dev.cloudfl4re.monokit.client.IrisFixturePass;
import dev.cloudfl4re.monokit.client.StaticFixturePass;
import dev.cloudfl4re.monokit.items.FixtureBlock;
import dev.cloudfl4re.monokit.items.FixtureBlockEntity;
import dev.cloudfl4re.monokit.items.FixturePlacement;
import dev.cloudfl4re.monokit.model.EffectEvaluator;
import dev.cloudfl4re.monokit.model.FixtureKind;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;

public final class FixtureBlockEntityRenderer implements BlockEntityRenderer<FixtureBlockEntity> {
    public FixtureBlockEntityRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(FixtureBlockEntity entity, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int light, int overlay) {
        var blockState = entity.getBlockState();
        if (!(blockState.getBlock() instanceof FixtureBlock block)) return;
        if (blockState.hasProperty(FixturePlacement.PART) && blockState.getValue(FixturePlacement.PART) != 0) return;

        var kind = block.kind();
        EffectEvaluator.Output anim = null;
        if (kind.emitsLight()) {
            var fixture = ClientFixtures.byPos(entity.getBlockPos());
            if (fixture != null) anim = FixtureAnimation.evaluate(fixture.id());
        }

        var facing = block.facing(blockState);
        boolean vertical = blockState.hasProperty(FixturePlacement.VERTICAL) && blockState.getValue(FixturePlacement.VERTICAL);
        var mount = blockState.hasProperty(FixturePlacement.MOUNT)
                ? blockState.getValue(FixturePlacement.MOUNT)
                : FixturePlacement.Mount.FLOOR;
        var slot = blockState.hasProperty(FixturePlacement.SLOT)
                ? blockState.getValue(FixturePlacement.SLOT)
                : FixturePlacement.LineSlot.BOTTOM;

        FixtureKind renderKind = kind;
        pose.pushPose();
        if (kind == FixtureKind.TRUSS || kind == FixtureKind.TRUSS_VERTICAL) {
            if (facing == Direction.UP || facing == Direction.DOWN || kind == FixtureKind.TRUSS_VERTICAL) {
                renderKind = FixtureKind.TRUSS_VERTICAL;
                pose.translate(0.5, facing == Direction.DOWN ? -3.0 : 0.0, 0.5);
            } else {
                renderKind = FixtureKind.TRUSS;
                pose.translate(0.5, 0.0, 0.5);
                pose.mulPose(Axis.YP.rotationDegrees(FixturePlacement.facingYawDegrees(facing)));
            }
        } else if (kind.isStraightTruss()) {
            int len = kind.trussLength();
            if (facing == Direction.UP || facing == Direction.DOWN) {
                pose.translate(0.5, facing == Direction.DOWN ? (0.5 - (len - 1)) : 0.5, 0.5);
                pose.mulPose(Axis.ZP.rotationDegrees(90f));
                pose.translate(0.0, -0.5, 0.0);
            } else {
                pose.translate(0.5, 0.0, 0.5);
                pose.mulPose(Axis.YP.rotationDegrees(FixturePlacement.facingYawDegrees(facing)));
            }
        } else if (kind == FixtureKind.TRUSS_CORNER) {
            pose.translate(0.5, 0.0, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(FixturePlacement.facingYawDegrees(facing)));
            if (mount == FixturePlacement.Mount.CEILING) {
                pose.translate(0.0, 1.0, 0.0);
                pose.mulPose(Axis.ZP.rotationDegrees(180f));
            } else if (mount == FixturePlacement.Mount.WALL) {
                pose.translate(0.0, 0.5, 0.0);
                pose.mulPose(Axis.ZP.rotationDegrees(-90f));
                pose.translate(0.0, -0.5, 0.0);
            }
        } else if (kind.isSpeaker()) {
            pose.translate(0.5, 0.0, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(FixturePlacement.facingYawDegrees(facing)));
            if (kind.isHangingSpeaker() && mount == FixturePlacement.Mount.CEILING) {
                float height = kind == FixtureKind.LONG_SPEAKER
                        ? FixturePlacement.LONG_SPEAKER_HEIGHT
                        : FixturePlacement.SHORT_SPEAKER_HEIGHT;
                pose.translate(0.0, 1.0 - height, 0.0);
            }
        } else if (kind.isMicStand()) {
            pose.translate(0.5, 0.0, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(FixturePlacement.facingYawDegrees(facing)));
        } else {
            pose.translate(0.5, 0.0, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(FixturePlacement.facingYawDegrees(facing)));
            applySnapTransform(pose, kind, vertical, mount, slot);
        }

        if (!IrisFixturePass.active() && !IrisFixturePass.shadowPass()
                && StaticFixturePass.defer(renderKind, mount, anim, pose, light, overlay)) {
            pose.popPose();
            return;
        }
        boolean deferred = renderKind.emitsLight() && IrisFixturePass.defer(renderKind, mount, anim, pose, overlay);
        PixelModelRenderer.render(renderKind, mount, anim, pose, buffers, light, overlay, deferred, true);
        pose.popPose();
    }

    private static void applySnapTransform(PoseStack pose, FixtureKind kind, boolean vertical,
                                           FixturePlacement.Mount mount, FixturePlacement.LineSlot slot) {
        if (kind == FixtureKind.PROFILE || kind == FixtureKind.FOLLOW) {
            if (mount == FixturePlacement.Mount.WALL) {
                pose.translate(0.0, 0.5, 0.5);
                pose.mulPose(Axis.XP.rotationDegrees(-90f));
            } else if (mount == FixturePlacement.Mount.CEILING) {
                pose.translate(0.0, 1.0, 0.0);
                pose.mulPose(Axis.ZP.rotationDegrees(180f));
            }
        } else if (kind == FixtureKind.LASER) {
            if (mount == FixturePlacement.Mount.WALL) {
                pose.translate(0.0, FixturePlacement.LASER_WALL_DY, FixturePlacement.LASER_WALL_DZ);
            } else if (mount == FixturePlacement.Mount.CEILING) {
                pose.translate(0.0, FixturePlacement.LASER_CEILING_DY, 0.0);
            }
        } else if (kind == FixtureKind.Q7) {
            float dz = mount == FixturePlacement.Mount.WALL ? FixturePlacement.Q7_WALL_DZ : 0f;
            if (vertical) {
                float pivotY = mount == FixturePlacement.Mount.FLOOR
                        ? FixturePlacement.Q7_CENTER_Y
                        : FixturePlacement.Q7_PIVOT_Y;
                pose.translate(0.0, 0.5, dz);
                pose.mulPose(Axis.ZP.rotationDegrees(90f));
                pose.translate(0.0, -pivotY, 0.0);
            } else {
                float dy = switch (mount) {
                    case WALL -> FixturePlacement.Q7_WALL_DY;
                    case CEILING -> FixturePlacement.Q7_CEILING_DY;
                    case FLOOR -> 0f;
                };
                if (dy != 0f || dz != 0f) pose.translate(0.0, dy, dz);
            }
        } else if (kind == FixtureKind.LINE) {
            float dz = mount == FixturePlacement.Mount.WALL ? FixturePlacement.LINE_WALL_DZ : 0f;
            if (vertical) {
                float dx = switch (slot) {
                    case BOTTOM -> -FixturePlacement.LINE_VERT_SHIFT;
                    case TOP -> FixturePlacement.LINE_VERT_SHIFT;
                    case MIDDLE -> 0f;
                };
                float pivotY = mount == FixturePlacement.Mount.FLOOR
                        ? FixturePlacement.LINE_CENTER_Y
                        : FixturePlacement.LINE_PIVOT_Y;
                pose.translate(dx, 0.5, dz);
                pose.mulPose(Axis.ZP.rotationDegrees(90f));
                pose.translate(0.0, -pivotY, 0.0);
            } else if (mount == FixturePlacement.Mount.CEILING) {
                pose.translate(0.0, FixturePlacement.LINE_CEILING_DY, 0.0);
            } else {
                float dy = switch (slot) {
                    case BOTTOM -> 0f;
                    case MIDDLE -> FixturePlacement.LINE_MIDDLE_DY;
                    case TOP -> FixturePlacement.LINE_TOP_DY;
                };
                if (dy != 0f || dz != 0f) pose.translate(0.0, dy, dz);
            }
        }
    }

    @Override
    public int getViewDistance() {
        return 192;
    }

    @Override
    public boolean shouldRenderOffScreen(FixtureBlockEntity entity) {
        var block = entity.getBlockState().getBlock();
        return block instanceof FixtureBlock fb
                && ((fb.kind().isStraightTruss() && fb.kind().trussLength() > 1) || fb.kind().isSpeaker() || fb.kind().isMicStand());
    }

    @Override
    public AABB getRenderBoundingBox(FixtureBlockEntity entity) {
        var block = entity.getBlockState().getBlock();
        if (block instanceof FixtureBlock fb) {
            if (fb.kind().isStraightTruss() && fb.kind().trussLength() > 1) {
                return new AABB(entity.getBlockPos()).inflate(fb.kind().trussLength() - 0.5);
            }
            if (fb.kind().isSpeaker()) {
                return new AABB(entity.getBlockPos()).inflate(1.5, fb.kind().speakerHeight(), 1.5);
            }
            if (fb.kind().isMicStand()) {
                return new AABB(entity.getBlockPos()).inflate(1.0, fb.kind().micStandHeight(), 1.0);
            }
        }
        return new AABB(entity.getBlockPos()).inflate(0.5);
    }
}

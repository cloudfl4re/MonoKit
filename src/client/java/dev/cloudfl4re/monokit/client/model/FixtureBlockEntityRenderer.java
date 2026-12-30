package dev.cloudfl4re.monokit.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.cloudfl4re.monokit.client.ClientFixtures;
import dev.cloudfl4re.monokit.client.FixtureAnimation;
import dev.cloudfl4re.monokit.client.IrisFixturePass;
import dev.cloudfl4re.monokit.client.StaticFixturePass;
import dev.cloudfl4re.monokit.client.audio.SubwooferExcursionState;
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
import org.joml.Quaternionf;

public final class FixtureBlockEntityRenderer implements BlockEntityRenderer<FixtureBlockEntity> {
    private static final Quaternionf[] YAW = new Quaternionf[Direction.values().length];
    private static final Quaternionf WALL = Axis.XP.rotationDegrees(-90f);
    private static final Quaternionf VERTICAL = Axis.ZP.rotationDegrees(90f);
    private static final Quaternionf CORNER_WALL = Axis.ZP.rotationDegrees(-90f);
    private static final Quaternionf CEILING = Axis.ZP.rotationDegrees(180f);
    private final PoseStack modelPose = new PoseStack();

    static {
        for (var direction : Direction.values()) {
            float degrees = FixturePlacement.facingYawDegrees(direction);
            if (degrees != 0f) YAW[direction.ordinal()] = Axis.YP.rotationDegrees(degrees);
        }
    }

    public FixtureBlockEntityRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(FixtureBlockEntity entity, float partialTick, PoseStack parentPose,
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
        var mount = blockState.hasProperty(FixturePlacement.MOUNT)
                ? blockState.getValue(FixturePlacement.MOUNT)
                : FixturePlacement.Mount.FLOOR;

        FixtureKind renderKind = kind;
        var pose = modelPose;
        pose.last().pose().set(parentPose.last().pose());
        pose.last().normal().set(parentPose.last().normal());
        boolean upright = facing == Direction.UP || facing == Direction.DOWN;
        if (kind == FixtureKind.TRUSS_VERTICAL || (kind == FixtureKind.TRUSS && upright)) {
            renderKind = FixtureKind.TRUSS_VERTICAL;
            pose.translate(0.5, facing == Direction.DOWN ? -3.0 : 0.0, 0.5);
        } else if (kind.isStraightTruss() && upright) {
            pose.translate(0.5, facing == Direction.DOWN ? (0.5 - (kind.trussLength() - 1)) : 0.5, 0.5);
            pose.mulPose(VERTICAL);
            pose.translate(0.0, -0.5, 0.0);
        } else {
            pose.translate(0.5, 0.0, 0.5);
            var yaw = YAW[facing.ordinal()];
            if (yaw != null) pose.mulPose(yaw);
            if (kind == FixtureKind.TRUSS_CORNER && mount == FixturePlacement.Mount.CEILING) {
                pose.translate(0.0, 1.0, 0.0);
                pose.mulPose(CEILING);
            } else if (kind == FixtureKind.TRUSS_CORNER && mount == FixturePlacement.Mount.WALL) {
                pose.translate(0.0, 0.5, 0.0);
                pose.mulPose(CORNER_WALL);
                pose.translate(0.0, -0.5, 0.0);
            } else if (kind.isHangingSpeaker() && mount == FixturePlacement.Mount.CEILING) {
                float height = kind == FixtureKind.LONG_SPEAKER
                        ? FixturePlacement.LONG_SPEAKER_HEIGHT
                        : FixturePlacement.SHORT_SPEAKER_HEIGHT;
                pose.translate(0.0, 1.0 - height, 0.0);
            } else if (kind.emitsLight()) {
                boolean vertical = blockState.hasProperty(FixturePlacement.VERTICAL) && blockState.getValue(FixturePlacement.VERTICAL);
                var slot = blockState.hasProperty(FixturePlacement.SLOT)
                        ? blockState.getValue(FixturePlacement.SLOT)
                        : FixturePlacement.LineSlot.BOTTOM;
                applySnapTransform(pose, kind, vertical, mount, slot);
            }
        }

        float excursionZ = 0f;
        if (renderKind.isSubwoofer()) {
            var mat = pose.last().pose();
            float distSq = mat.m30() * mat.m30() + mat.m31() * mat.m31() + mat.m32() * mat.m32();
            excursionZ = SubwooferExcursionState.sampleLocalZOffset(entity.getBlockPos(), distSq);
        }

        if (!IrisFixturePass.active() && !IrisFixturePass.shadowPass()
                && StaticFixturePass.defer(renderKind, mount, anim, excursionZ, pose, light, overlay)) return;
        boolean deferred = renderKind.emitsLight() && IrisFixturePass.defer(renderKind, mount, anim, pose, overlay);
        PixelModelRenderer.render(renderKind, mount, anim, excursionZ, pose, buffers, light, overlay, deferred, true);
    }

    private static void applySnapTransform(PoseStack pose, FixtureKind kind, boolean vertical,
                                           FixturePlacement.Mount mount, FixturePlacement.LineSlot slot) {
        if (kind == FixtureKind.PROFILE || kind == FixtureKind.FOLLOW) {
            if (mount == FixturePlacement.Mount.WALL) {
                pose.translate(0.0, 0.5, 0.5);
                pose.mulPose(WALL);
            } else if (mount == FixturePlacement.Mount.CEILING) {
                pose.translate(0.0, 1.0, 0.0);
                pose.mulPose(CEILING);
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
                pose.mulPose(VERTICAL);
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
                pose.mulPose(VERTICAL);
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
                double horiz = fb.kind().speakerWidth() > 1 ? 2.0 : 1.5;
                return new AABB(entity.getBlockPos()).inflate(horiz, fb.kind().speakerHeight(), horiz);
            }
            if (fb.kind().isMicStand()) {
                return new AABB(entity.getBlockPos()).inflate(1.0, fb.kind().micStandHeight(), 1.0);
            }
        }
        return new AABB(entity.getBlockPos()).inflate(0.5);
    }
}

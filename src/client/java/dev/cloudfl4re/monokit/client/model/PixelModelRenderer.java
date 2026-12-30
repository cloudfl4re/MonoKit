package dev.cloudfl4re.monokit.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.cloudfl4re.monokit.client.FixtureGeometry;
import dev.cloudfl4re.monokit.client.FixtureLightShaders;
import dev.cloudfl4re.monokit.client.IrisFixturePass;
import dev.cloudfl4re.monokit.items.FixturePlacement;
import dev.cloudfl4re.monokit.model.EffectEvaluator;
import dev.cloudfl4re.monokit.model.FixtureKind;
import java.util.EnumMap;
import java.util.Locale;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

public final class PixelModelRenderer {
    private static final float MID_LOD_SQ = 32f * 32f;
    private static final float FAR_LOD_SQ = 64f * 64f;
    private static final EnumMap<FixtureKind, ResourceLocation> TEXTURES = new EnumMap<>(FixtureKind.class);
    private static final EnumMap<FixtureKind, RenderType> TYPES = new EnumMap<>(FixtureKind.class);
    private static final EnumMap<FixtureKind, RenderType> EMISSIVE = new EnumMap<>(FixtureKind.class);
    private static final float[] ARTIC_SCRATCH = new float[2];

    static {
        for (var kind : FixtureKind.values()) {
            String texName = kind.isTruss() ? "truss" : kind.name().toLowerCase(Locale.ROOT);
            var texture = ResourceLocation.fromNamespaceAndPath("monokit", "textures/fixture/" + texName + ".png");
            TEXTURES.put(kind, texture);
            TYPES.put(kind, RenderType.entitySolid(texture));
            EMISSIVE.put(kind, isLedPanel(kind) ? FixtureLightShaders.panelType(texture) : FixtureLightShaders.lensType(texture));
        }
    }

    private PixelModelRenderer() {}

    private static boolean isLedPanel(FixtureKind kind) {
        return kind == FixtureKind.Q7 || kind == FixtureKind.LINE;
    }

    public static ResourceLocation texture(FixtureKind kind) { return TEXTURES.get(kind); }
    public static RenderType glowType(FixtureKind kind) { return EMISSIVE.get(kind); }

    public static void render(FixtureKind kind, EffectEvaluator.Output state, PoseStack pose, MultiBufferSource buffers,
                              int light, int overlay, boolean deferred, boolean inWorld) {
        render(kind, FixturePlacement.Mount.FLOOR, state, pose, buffers, light, overlay, deferred, inWorld);
    }

    public static void render(FixtureKind kind, FixturePlacement.Mount mount, EffectEvaluator.Output state, PoseStack pose,
                              MultiBufferSource buffers, int light, int overlay, boolean deferred, boolean inWorld) {
        render(kind, mount, state, 0f, pose, buffers, light, overlay, deferred, inWorld);
    }

    public static void render(FixtureKind kind, FixturePlacement.Mount mount, EffectEvaluator.Output state, float excursionZ, PoseStack pose,
                              MultiBufferSource buffers, int light, int overlay, boolean deferred, boolean inWorld) {
        var compiled = PixelModels.compiled(kind);
        if (compiled == null) return;
        boolean shadow = IrisFixturePass.shadowPass();
        int lod = shadow ? 2 : (inWorld ? lodFor(pose) : 0);
        var baseLighting = shadow ? null : state;
        var consumer = buffers.getBuffer(TYPES.get(kind));
        if (compiled.fixed()) {
            var part = compiled.fixedPart(mount);
            drawBody(part, baseLighting, pose, consumer, light, overlay, lod, shadow);
            if (!deferred && !shadow && state != null && state.brightness() > 0) {
                drawGlow(part.part, state, pose, buffers.getBuffer(EMISSIVE.get(kind)), overlay, isLedPanel(kind));
            }
            return;
        }
        if (kind.isSubwoofer()) {
            drawBody(compiled.base(), null, pose, consumer, light, overlay, lod, shadow);
            pose.pushPose();
            if (!shadow && excursionZ != 0f) pose.translate(0.0, 0.0, excursionZ);
            drawBody(compiled.head(), null, pose, consumer, light, overlay, lod, shadow);
            pose.popPose();
            return;
        }
        FixtureGeometry.computeArticulation(mount, state, compiled.neutralTilt(), ARTIC_SCRATCH);
        float pan = ARTIC_SCRATCH[0];
        float tilt = ARTIC_SCRATCH[1];
        renderArticulated(compiled, baseLighting, pan, tilt, pose, consumer, light, overlay, false, lod, shadow);
        if (!deferred && !shadow && state != null && state.brightness() > 0) {
            renderArticulated(compiled, state, pan, tilt, pose, buffers.getBuffer(EMISSIVE.get(kind)), LightTexture.FULL_BRIGHT, overlay, true, 0, false);
        }
    }

    public static void glow(FixtureKind kind, EffectEvaluator.Output state, PoseStack pose, VertexConsumer vertices, int overlay) {
        glow(kind, FixturePlacement.Mount.FLOOR, state, pose, vertices, overlay);
    }

    public static void glow(FixtureKind kind, FixturePlacement.Mount mount, EffectEvaluator.Output state, PoseStack pose,
                            VertexConsumer vertices, int overlay) {
        var compiled = PixelModels.compiled(kind);
        if (compiled == null) return;
        if (compiled.fixed()) {
            drawGlow(compiled.fixedPart(mount).part, state, pose, vertices, overlay, isLedPanel(kind));
            return;
        }
        FixtureGeometry.computeArticulation(mount, state, compiled.neutralTilt(), ARTIC_SCRATCH);
        renderArticulated(compiled, state, ARTIC_SCRATCH[0], ARTIC_SCRATCH[1], pose, vertices, LightTexture.FULL_BRIGHT, overlay, true, 0, false);
    }

    private static int lodFor(PoseStack pose) {
        var mat = pose.last().pose();
        float x = mat.m30(), y = mat.m31(), z = mat.m32();
        float distSq = x * x + y * y + z * z;
        if (distSq >= FAR_LOD_SQ) return 2;
        if (distSq >= MID_LOD_SQ) return 1;
        return 0;
    }

    private static void renderArticulated(PixelModels.Compiled compiled, EffectEvaluator.Output state, float pan, float tilt,
                                          PoseStack pose, VertexConsumer consumer, int light, int overlay, boolean glow, int lod, boolean shadow) {
        if (!glow) drawBody(compiled.base(), state, pose, consumer, light, overlay, lod, shadow);
        else drawGlow(compiled.base().part, state, pose, consumer, overlay, false);

        pose.pushPose();
        if (pan != 0) pose.mulPose(Axis.YP.rotationDegrees(-pan));
        if (!glow) drawBody(compiled.pan(), state, pose, consumer, light, overlay, lod, shadow);
        else drawGlow(compiled.pan().part, state, pose, consumer, overlay, false);

        var pivot = compiled.pivot();
        if (tilt != 0) {
            pose.translate(pivot[0], pivot[1], pivot[2]);
            pose.mulPose(Axis.XP.rotationDegrees(tilt));
            pose.translate(-pivot[0], -pivot[1], -pivot[2]);
        }
        if (!glow) drawBody(compiled.head(), state, pose, consumer, light, overlay, lod, shadow);
        else drawGlow(compiled.head().part, state, pose, consumer, overlay, false);
        pose.popPose();
    }

    private static void drawBody(PixelModels.CompiledPart part, EffectEvaluator.Output state,
                                 PoseStack pose, VertexConsumer consumer, int light, int overlay, int lod, boolean shadow) {
        var current = pose.last();
        vertices(part.bodyData(lod), current, consumer, light, overlay, 0xffffff, 255);
        if (!shadow && (state == null || state.brightness() <= 0)) {
            vertices(part.part.lens(), current, consumer, light, overlay, 0x55595d, 255);
        }
    }

    private static void drawGlow(PixelModel.Part part, EffectEvaluator.Output state,
                                 PoseStack pose, VertexConsumer consumer, int overlay, boolean panel) {
        if (part.emission().length == 0 || state == null || state.brightness() <= 0) return;
        int color = state.color();
        double power = state.brightness();
        if (panel) {
            int alpha = Math.clamp((int) Math.round(power * 255.0), 0, 255);
            if (alpha <= 0) return;
            vertices(part.emission(), pose.last(), consumer, LightTexture.FULL_BRIGHT, overlay, color, alpha);
            return;
        }
        int scaled = ((int) (((color >> 16) & 255) * power) << 16)
                | ((int) (((color >> 8) & 255) * power) << 8)
                | (int) ((color & 255) * power);
        vertices(part.emission(), pose.last(), consumer, LightTexture.FULL_BRIGHT, overlay, scaled, 255);
    }

    private static void vertices(float[] data, PoseStack.Pose pose, VertexConsumer consumer, int light, int overlay, int color, int alpha) {
        if (data.length == 0) return;
        var mat = pose.pose();
        var norm = pose.normal();
        float m00 = mat.m00(), m01 = mat.m01(), m02 = mat.m02();
        float m10 = mat.m10(), m11 = mat.m11(), m12 = mat.m12();
        float m20 = mat.m20(), m21 = mat.m21(), m22 = mat.m22();
        float m30 = mat.m30(), m31 = mat.m31(), m32 = mat.m32();
        float n00 = norm.m00(), n01 = norm.m01(), n02 = norm.m02();
        float n10 = norm.m10(), n11 = norm.m11(), n12 = norm.m12();
        float n20 = norm.m20(), n21 = norm.m21(), n22 = norm.m22();
        int argb = (alpha << 24) | (color & 0xffffff);
        final int quadStride = PixelModel.VERTEX_STRIDE * 4;
        for (int i = 0; i < data.length; i += quadStride) {
            float nx = data[i + 5], ny = data[i + 6], nz = data[i + 7];
            float tx = n00 * nx + n10 * ny + n20 * nz;
            float ty = n01 * nx + n11 * ny + n21 * nz;
            float tz = n02 * nx + n12 * ny + n22 * nz;
            for (int v = i, end = i + quadStride; v < end; v += PixelModel.VERTEX_STRIDE) {
                float x = data[v], y = data[v + 1], z = data[v + 2];
                consumer.addVertex(
                        m00 * x + m10 * y + m20 * z + m30,
                        m01 * x + m11 * y + m21 * z + m31,
                        m02 * x + m12 * y + m22 * z + m32,
                        argb, data[v + 3], data[v + 4], overlay, light, tx, ty, tz);
            }
        }
    }
}

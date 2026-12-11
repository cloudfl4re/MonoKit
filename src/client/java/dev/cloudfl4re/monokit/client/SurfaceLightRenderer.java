package dev.cloudfl4re.monokit.client;

import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

public final class SurfaceLightRenderer {
    private static final Matrix4f DRAW_MODEL_VIEW = new Matrix4f();
    private static final SurfaceLightMeshes.BuildBudget BUILD_BUDGET = new SurfaceLightMeshes.BuildBudget();
    private static final SurfaceLightMeshes.Patch[] CACHED_OUT = new SurfaceLightMeshes.Patch[1];
    private static int[] visIdx = new int[64];
    private static double[] visTanHalf = new double[64];
    private static BeamFootprint.Envelope[] visEnv = new BeamFootprint.Envelope[64];
    private static SurfaceLightMeshes.Patch[] visPatch = new SurfaceLightMeshes.Patch[64];
    private static byte[] visNeed = new byte[64];
    private static int buildCursor;

    private SurfaceLightRenderer() {}

    private static void ensureCap(int size) {
        if (visIdx.length >= size) return;
        int next = Math.max(size, visIdx.length * 2);
        visIdx = new int[next];
        visTanHalf = new double[next];
        visEnv = new BeamFootprint.Envelope[next];
        visPatch = new SurfaceLightMeshes.Patch[next];
        visNeed = new byte[next];
    }

    public static void render(RenderLevelStageEvent event) {
        var shader = FixtureLightShaders.surface();
        var minecraft = Minecraft.getInstance();
        if (minecraft.level == null || shader == null) return;
        var traces = BeamOcclusion.active();
        if (traces.isEmpty()) return;

        long frame = SurfaceLightMeshes.nextFrame();
        var frustum = event.getFrustum();
        double maxCapRadius = BeamFootprint.MAX_CAP_RADIUS;
        ensureCap(traces.size());
        int visCount = 0;
        boolean anyNeedsWork = false;
        for (int i = 0; i < traces.size(); i++) {
            var trace = traces.get(i);
            var footprint = trace.footprint();
            if (footprint == null) continue;
            var state = trace.state();
            var center = footprint.center();
            double tanHalf = Math.tan(Math.toRadians(Math.clamp(state.angle(), 0.1, 89.0) * 0.5));
            var envelope = BeamFootprint.computeEnvelope(trace, tanHalf);
            if (!frustum.isVisible(new AABB(center, center).inflate(envelope.outer() + 1.0))) continue;
            byte need = SurfaceLightMeshes.classify(trace, tanHalf, maxCapRadius, envelope.outer(), CACHED_OUT);
            visIdx[visCount] = i;
            visTanHalf[visCount] = tanHalf;
            visEnv[visCount] = envelope;
            visPatch[visCount] = CACHED_OUT[0];
            visNeed[visCount] = need;
            if (need != 0) anyNeedsWork = true;
            visCount++;
        }
        if (visCount == 0) return;

        if (anyNeedsWork) {
            BUILD_BUDGET.reset();
            int start = Math.floorMod(buildCursor, visCount);
            int lastProcessed = -1;
            for (int prio = 3; prio >= 1; prio--) {
                if (prio == 1 && !BUILD_BUDGET.canVerify()) break;
                for (int offset = 0; offset < visCount; offset++) {
                    int slot = (start + offset) % visCount;
                    if (visNeed[slot] != prio) continue;
                    int before = BUILD_BUDGET.totalConsumed();
                    var trace = traces.get(visIdx[slot]);
                    var updated = SurfaceLightMeshes.get(trace, visTanHalf[slot], maxCapRadius, visEnv[slot], BUILD_BUDGET);
                    visPatch[slot] = updated;
                    if (BUILD_BUDGET.totalConsumed() != before) {
                        lastProcessed = slot;
                    }
                    if (prio == 1 && !BUILD_BUDGET.canVerify()) break;
                }
            }
            if (lastProcessed >= 0) {
                buildCursor = (lastProcessed + 1) % visCount;
            }
        }

        boolean anyReady = false;
        for (int s = 0; s < visCount; s++) {
            var patch = visPatch[s];
            if (patch != null && patch.hasGeometry && patch.activeVbo() != null) {
                anyReady = true;
                break;
            }
        }
        if (!anyReady) {
            Arrays.fill(visPatch, 0, visCount, null);
            Arrays.fill(visEnv, 0, visCount, null);
            return;
        }

        var camera = event.getCamera().getPosition();
        var pose = event.getPoseStack().last().pose();
        var viewMatrix = event.getModelViewMatrix();
        var projMatrix = event.getProjectionMatrix();

        Uniform mvU = shader.MODEL_VIEW_MATRIX;
        Uniform originU = shader.getUniform("LightOrigin");
        Uniform rightU = shader.getUniform("LightRight");
        Uniform upU = shader.getUniform("LightUp");
        Uniform dirU = shader.getUniform("LightDirection");
        Uniform coneU = shader.getUniform("LightCone");
        Uniform hitCenterU = shader.getUniform("LightHitCenter");
        Uniform lenU = shader.getUniform("LightLength");
        Uniform colorU = shader.getUniform("LightColor");

        FixtureLightShaders.enableAdditiveBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        FixtureLightShaders.beginSurfaceDepth();
        RenderSystem.setShader(FixtureLightShaders::surface);
        RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_BLOCKS);
        setFrameUniforms(shader, viewMatrix, projMatrix);
        shader.apply();
        try {
            for (int s = 0; s < visCount; s++) {
                var patch = visPatch[s];
                if (patch == null || !patch.hasGeometry) continue;
                var vbo = patch.activeVbo();
                if (vbo == null) continue;
                var trace = traces.get(visIdx[s]);
                var footprint = trace.footprint();
                var state = trace.state();
                var origin = trace.origin();
                var center = footprint.center();
                var envelope = visEnv[s];

                if (originU != null) {
                    originU.set((float) (origin.x - patch.anchorX),
                            (float) (origin.y - patch.anchorY), (float) (origin.z - patch.anchorZ));
                    originU.upload();
                }
                uploadVec(rightU, footprint.right());
                uploadVec(upU, footprint.up());
                uploadVec(dirU, footprint.direction());
                if (coneU != null) {
                    coneU.set((float) trace.aperture(), (float) visTanHalf[s],
                            (float) maxCapRadius, (float) envelope.inner());
                    coneU.upload();
                }
                if (hitCenterU != null) {
                    hitCenterU.set((float) (center.x - patch.anchorX),
                            (float) (center.y - patch.anchorY), (float) (center.z - patch.anchorZ),
                            (float) envelope.outer());
                    hitCenterU.upload();
                }
                if (lenU != null) {
                    lenU.set((float) state.length());
                    lenU.upload();
                }
                if (colorU != null) {
                    int c = state.color();
                    colorU.set(((c >> 16) & 255) / 255f,
                            ((c >> 8) & 255) / 255f, (c & 255) / 255f, (float) state.brightness());
                    colorU.upload();
                }
                DRAW_MODEL_VIEW.set(viewMatrix).mul(pose).translate(
                        (float) (patch.anchorX - camera.x),
                        (float) (patch.anchorY - camera.y),
                        (float) (patch.anchorZ - camera.z));
                if (mvU != null) {
                    mvU.set(DRAW_MODEL_VIEW);
                    mvU.upload();
                }
                vbo.bind();
                vbo.draw();
                patch.markDrawn(frame);
            }
        } finally {
            shader.clear();
            VertexBuffer.unbind();
            FixtureLightShaders.endSurfaceDepth();
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            Arrays.fill(visPatch, 0, visCount, null);
            Arrays.fill(visEnv, 0, visCount, null);
        }
    }

    private static void setFrameUniforms(ShaderInstance shader, Matrix4f view, Matrix4f projection) {
        shader.setSampler("Sampler0", RenderSystem.getShaderTexture(0));
        if (shader.MODEL_VIEW_MATRIX != null) shader.MODEL_VIEW_MATRIX.set(view);
        if (shader.PROJECTION_MATRIX != null) shader.PROJECTION_MATRIX.set(projection);
        if (shader.COLOR_MODULATOR != null) shader.COLOR_MODULATOR.set(RenderSystem.getShaderColor());
        if (shader.FOG_START != null) shader.FOG_START.set(RenderSystem.getShaderFogStart());
        if (shader.FOG_END != null) shader.FOG_END.set(RenderSystem.getShaderFogEnd());
    }

    private static void uploadVec(Uniform uniform, Vec3 vector) {
        if (uniform != null) {
            uniform.set((float) vector.x, (float) vector.y, (float) vector.z);
            uniform.upload();
        }
    }
}

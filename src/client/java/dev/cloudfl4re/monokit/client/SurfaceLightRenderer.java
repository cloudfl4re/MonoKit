package dev.cloudfl4re.monokit.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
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

    private SurfaceLightRenderer() {}

    public static void render(RenderLevelStageEvent event) {
        var shader = FixtureLightShaders.surface();
        if (Minecraft.getInstance().level == null || shader == null) return;
        var traces = BeamOcclusion.active();
        if (traces.isEmpty()) return;
        var camera = event.getCamera().getPosition();
        var pose = event.getPoseStack().last().pose();
        var viewMatrix = event.getModelViewMatrix();
        var projMatrix = event.getProjectionMatrix();
        FixtureLightShaders.enableAdditiveBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        FixtureLightShaders.beginSurfaceDepth();
        RenderSystem.setShader(FixtureLightShaders::surface);
        RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_BLOCKS);
        BUILD_BUDGET.reset();
        try {
            for (var trace : traces) {
                var footprint = trace.footprint();
                if (footprint == null) continue;
                var state = trace.state();
                var origin = trace.origin();
                var center = footprint.center();
                double tanHalf = Math.tan(Math.toRadians(Math.clamp(state.angle(), 0.1, 89.0) * 0.5));
                double maxCapRadius = BeamFootprint.MAX_CAP_RADIUS;
                var envelope = BeamFootprint.computeEnvelope(trace, tanHalf);
                var visBox = new AABB(center, center).inflate(envelope.outer() + 1.0);
                if (!event.getFrustum().isVisible(visBox)) continue;

                var patch = SurfaceLightMeshes.get(trace, tanHalf, maxCapRadius, envelope, BUILD_BUDGET);
                if (patch == null || !patch.hasGeometry || patch.vbo == null) continue;
                shader.getUniform("LightOrigin").set((float) (origin.x - patch.anchorX),
                        (float) (origin.y - patch.anchorY), (float) (origin.z - patch.anchorZ));
                vector(shader, "LightRight", footprint.right());
                vector(shader, "LightUp", footprint.up());
                vector(shader, "LightDirection", footprint.direction());
                shader.getUniform("LightCone").set((float) trace.aperture(), (float) tanHalf,
                        (float) maxCapRadius, (float) envelope.inner());
                shader.getUniform("LightHitCenter").set((float) (center.x - patch.anchorX),
                        (float) (center.y - patch.anchorY), (float) (center.z - patch.anchorZ),
                        (float) envelope.outer());
                shader.getUniform("LightLength").set((float) state.length());
                shader.getUniform("LightColor").set((state.color() >> 16 & 255) / 255f,
                        (state.color() >> 8 & 255) / 255f, (state.color() & 255) / 255f, (float) state.brightness());
                DRAW_MODEL_VIEW.set(viewMatrix).mul(pose).translate(
                        (float) (patch.anchorX - camera.x),
                        (float) (patch.anchorY - camera.y),
                        (float) (patch.anchorZ - camera.z));
                patch.vbo.bind();
                patch.vbo.drawWithShader(DRAW_MODEL_VIEW, projMatrix, shader);
            }
        } finally {
            VertexBuffer.unbind();
            FixtureLightShaders.endSurfaceDepth();
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
    }

    private static void vector(ShaderInstance shader, String name, Vec3 vector) {
        shader.getUniform(name).set((float) vector.x, (float) vector.y, (float) vector.z);
    }
}

package dev.cloudfl4re.monokit.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import dev.cloudfl4re.monokit.model.FixtureKind;
import java.util.HashSet;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

public final class PanelWashRenderer {
    private static final double MAX_RENDER_DIST_SQ = 48.0 * 48.0;
    private static final int MAX_BUILDS_PER_FRAME = 6;
    private static final Matrix4f DRAW_MODEL_VIEW = new Matrix4f();
    private static final HashSet<UUID> LIVE_IDS = new HashSet<>();

    private PanelWashRenderer() {}

    public static void render(RenderLevelStageEvent event) {
        var shader = FixtureLightShaders.panelWash();
        if (Minecraft.getInstance().level == null || shader == null) return;
        var all = ClientFixtures.all();
        if (all.isEmpty()) {
            PanelWashMeshes.clear();
            return;
        }

        var camera = event.getCamera().getPosition();
        var frustum = event.getFrustum();
        var pose = event.getPoseStack().last().pose();
        var viewMatrix = event.getModelViewMatrix();
        var projMatrix = event.getProjectionMatrix();
        int[] buildBudget = { MAX_BUILDS_PER_FRAME };

        LIVE_IDS.clear();
        boolean stateBound = false;
        var lightPosUniform = shader.getUniform("LightPos");
        var lightFwdUniform = shader.getUniform("LightForward");
        var lightColUniform = shader.getUniform("LightColor");

        try {
            for (var fixture : all) {
                var kind = fixture.kind();
                if (kind != FixtureKind.Q7 && kind != FixtureKind.LINE) continue;
                LIVE_IDS.add(fixture.id());

                var state = FixtureAnimation.evaluate(fixture.id());
                if (state == null || state.brightness() <= 0.002) continue;

                var pos = fixture.pos();
                double dx = (pos.getX() + 0.5) - camera.x;
                double dy = (pos.getY() + 0.5) - camera.y;
                double dz = (pos.getZ() + 0.5) - camera.z;
                if (dx * dx + dy * dy + dz * dz > MAX_RENDER_DIST_SQ) continue;

                var forward = PanelWashMeshes.facingDirection(fixture.facing());
                int fx = forward.getStepX(), fz = forward.getStepZ();
                double minX = pos.getX() + Math.min(0, fx * 4) - (fx == 0 ? 2 : 0.5);
                double maxX = pos.getX() + 1 + Math.max(0, fx * 4) + (fx == 0 ? 2 : 0.5);
                double minZ = pos.getZ() + Math.min(0, fz * 4) - (fz == 0 ? 2 : 0.5);
                double maxZ = pos.getZ() + 1 + Math.max(0, fz * 4) + (fz == 0 ? 2 : 0.5);
                if (!frustum.isVisible(new AABB(minX, pos.getY() - 2, minZ, maxX, pos.getY() + 3, maxZ))) continue;

                var patch = PanelWashMeshes.get(fixture, buildBudget);
                if (patch == null || patch.vbo == null) continue;

                if (!stateBound) {
                    FixtureLightShaders.enableAdditiveBlend();
                    RenderSystem.enableDepthTest();
                    RenderSystem.depthMask(false);
                    RenderSystem.disableCull();
                    FixtureLightShaders.beginSurfaceDepth();
                    RenderSystem.setShader(FixtureLightShaders::panelWash);
                    RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_BLOCKS);
                    stateBound = true;
                }

                if (lightPosUniform != null) lightPosUniform.set(patch.lightRelX, patch.lightRelY, patch.lightRelZ);
                if (lightFwdUniform != null) lightFwdUniform.set((float) fx, 0f, (float) fz);
                if (lightColUniform != null) {
                    int c = state.color();
                    lightColUniform.set(((c >> 16) & 255) / 255f, ((c >> 8) & 255) / 255f, (c & 255) / 255f, (float) state.brightness());
                }
                DRAW_MODEL_VIEW.set(viewMatrix).mul(pose).translate(
                        (float) (patch.anchorX - camera.x),
                        (float) (patch.anchorY - camera.y),
                        (float) (patch.anchorZ - camera.z));
                patch.vbo.bind();
                patch.vbo.drawWithShader(DRAW_MODEL_VIEW, projMatrix, shader);
            }
        } finally {
            if (stateBound) {
                VertexBuffer.unbind();
                FixtureLightShaders.endSurfaceDepth();
                RenderSystem.enableCull();
                RenderSystem.depthMask(true);
                RenderSystem.defaultBlendFunc();
                RenderSystem.disableBlend();
            }
            PanelWashMeshes.retain(LIVE_IDS);
        }
    }
}

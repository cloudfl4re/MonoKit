package dev.cloudfl4re.monokit.client;

import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.cloudfl4re.monokit.model.FixtureKind;
import java.util.Arrays;
import java.util.HashSet;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

public final class PanelWashRenderer {
    private static final double MAX_RENDER_DIST_SQ = 48.0 * 48.0;
    private static final Matrix4f DRAW_MODEL_VIEW = new Matrix4f();
    private static final HashSet<UUID> LIVE_IDS = new HashSet<>();
    private static final PanelWashMeshes.BuildBudget BUILD_BUDGET = new PanelWashMeshes.BuildBudget();
    private static final PanelWashMeshes.Patch[] CACHED_OUT = new PanelWashMeshes.Patch[1];
    private static ClientFixture[] visFixtures = new ClientFixture[64];
    private static PanelWashMeshes.Patch[] visPatches = new PanelWashMeshes.Patch[64];
    private static int[] visColors = new int[64];
    private static float[] visBright = new float[64];
    private static int[] visFx = new int[64];
    private static int[] visFz = new int[64];
    private static byte[] visNeed = new byte[64];
    private static int buildCursor;

    private PanelWashRenderer() {}

    private static void ensureCap(int size) {
        if (visFixtures.length >= size) return;
        int next = Math.max(size, visFixtures.length * 2);
        visFixtures = new ClientFixture[next];
        visPatches = new PanelWashMeshes.Patch[next];
        visColors = new int[next];
        visBright = new float[next];
        visFx = new int[next];
        visFz = new int[next];
        visNeed = new byte[next];
    }

    public static void render(RenderLevelStageEvent event) {
        var shader = FixtureLightShaders.panelWash();
        var minecraft = Minecraft.getInstance();
        if (minecraft.level == null || shader == null) return;
        var all = ClientFixtures.all();
        if (all.isEmpty()) {
            PanelWashMeshes.clear();
            return;
        }

        long frame = PanelWashMeshes.nextFrame();
        var camera = event.getCamera().getPosition();
        var frustum = event.getFrustum();
        LIVE_IDS.clear();
        ensureCap(all.size());
        int visCount = 0;
        boolean anyNeedsWork = false;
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

            byte need = PanelWashMeshes.classify(fixture, CACHED_OUT);
            visFixtures[visCount] = fixture;
            visPatches[visCount] = CACHED_OUT[0];
            visColors[visCount] = state.color();
            visBright[visCount] = (float) state.brightness();
            visFx[visCount] = fx;
            visFz[visCount] = fz;
            visNeed[visCount] = need;
            if (need != 0) anyNeedsWork = true;
            visCount++;
        }

        if (visCount == 0) {
            PanelWashMeshes.retain(LIVE_IDS);
            return;
        }

        if (anyNeedsWork) {
            BUILD_BUDGET.reset();
            int start = Math.floorMod(buildCursor, visCount);
            int lastProcessed = -1;
            for (int prio = 2; prio >= 1; prio--) {
                if (prio == 1 && !BUILD_BUDGET.canVerify()) break;
                for (int offset = 0; offset < visCount; offset++) {
                    int slot = (start + offset) % visCount;
                    if (visNeed[slot] != prio) continue;
                    int before = BUILD_BUDGET.totalConsumed();
                    visPatches[slot] = PanelWashMeshes.get(visFixtures[slot], BUILD_BUDGET);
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
            var patch = visPatches[s];
            if (patch != null && patch.hasGeometry && patch.activeVbo() != null) {
                anyReady = true;
                break;
            }
        }
        if (!anyReady) {
            Arrays.fill(visFixtures, 0, visCount, null);
            Arrays.fill(visPatches, 0, visCount, null);
            PanelWashMeshes.retain(LIVE_IDS);
            return;
        }

        var pose = event.getPoseStack().last().pose();
        var viewMatrix = event.getModelViewMatrix();
        var projMatrix = event.getProjectionMatrix();
        Uniform mvU = shader.MODEL_VIEW_MATRIX;
        Uniform lightPosUniform = shader.getUniform("LightPos");
        Uniform lightFwdUniform = shader.getUniform("LightForward");
        Uniform lightColUniform = shader.getUniform("LightColor");

        FixtureLightShaders.enableAdditiveBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        FixtureLightShaders.beginSurfaceDepth();
        RenderSystem.setShader(FixtureLightShaders::panelWash);
        RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_BLOCKS);
        shader.setDefaultUniforms(VertexFormat.Mode.TRIANGLES, viewMatrix, projMatrix, minecraft.getWindow());
        shader.apply();
        try {
            for (int s = 0; s < visCount; s++) {
                var patch = visPatches[s];
                if (patch == null || !patch.hasGeometry) continue;
                var vbo = patch.activeVbo();
                if (vbo == null) continue;

                if (lightPosUniform != null) {
                    lightPosUniform.set(patch.lightRelX, patch.lightRelY, patch.lightRelZ);
                    lightPosUniform.upload();
                }
                if (lightFwdUniform != null) {
                    lightFwdUniform.set((float) visFx[s], 0f, (float) visFz[s]);
                    lightFwdUniform.upload();
                }
                if (lightColUniform != null) {
                    int c = visColors[s];
                    lightColUniform.set(((c >> 16) & 255) / 255f, ((c >> 8) & 255) / 255f, (c & 255) / 255f, visBright[s]);
                    lightColUniform.upload();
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
            Arrays.fill(visFixtures, 0, visCount, null);
            Arrays.fill(visPatches, 0, visCount, null);
            PanelWashMeshes.retain(LIVE_IDS);
        }
    }
}

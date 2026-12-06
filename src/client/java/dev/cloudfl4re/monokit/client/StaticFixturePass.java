package dev.cloudfl4re.monokit.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import dev.cloudfl4re.monokit.client.model.PixelModelRenderer;
import dev.cloudfl4re.monokit.client.model.PixelModels;
import dev.cloudfl4re.monokit.items.FixturePlacement;
import dev.cloudfl4re.monokit.model.EffectEvaluator;
import dev.cloudfl4re.monokit.model.FixtureKind;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.ShaderInstance;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

public final class StaticFixturePass {
    private static final float MID_LOD_SQ = 32f * 32f;
    private static final float FAR_LOD_SQ = 64f * 64f;
    private static final EnumMap<FixtureKind, List<Instance>> queue = new EnumMap<>(FixtureKind.class);
    private static final Matrix4f PAN_MAT = new Matrix4f();
    private static final Matrix4f HEAD_MAT = new Matrix4f();
    private static final float[] ARTIC_SCRATCH = new float[2];

    private StaticFixturePass() {}

    public static boolean defer(FixtureKind kind, EffectEvaluator.Output state, PoseStack pose, int light, int overlay) {
        return defer(kind, FixturePlacement.Mount.FLOOR, state, pose, light, overlay);
    }

    public static boolean defer(FixtureKind kind, FixturePlacement.Mount mount, EffectEvaluator.Output state,
                                PoseStack pose, int light, int overlay) {
        if (FixtureLightShaders.body() == null || PixelModels.compiled(kind) == null) return false;
        var mat = new Matrix4f(pose.last().pose());
        queue.computeIfAbsent(kind, ignored -> new ArrayList<>())
                .add(new Instance(mount, state, mat, light, overlay));
        if (kind == FixtureKind.Q7 || kind == FixtureKind.LINE) {
            PanelHaloRenderer.enqueue(kind, state, mat);
        }
        return true;
    }

    public static void clear() {
        queue.values().forEach(List::clear);
    }

    public static void render(RenderLevelStageEvent event) {
        var shader = FixtureLightShaders.body();
        if (shader == null || isEmpty()) return;
        var minecraft = Minecraft.getInstance();
        var viewMatrix = event.getModelViewMatrix();
        var projMatrix = event.getProjectionMatrix();
        var lightTexture = minecraft.gameRenderer.lightTexture();
        var prevShader = RenderSystem.getShader();
        int prevTexture = RenderSystem.getShaderTexture(0);

        lightTexture.turnOnLightLayer();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        RenderSystem.setShader(FixtureLightShaders::body);
        try {
            var worldUniform = shader.getUniform("WorldMat");
            var lightUniform = shader.getUniform("LightUV");
            for (var entry : queue.entrySet()) {
                var list = entry.getValue();
                if (list.isEmpty()) continue;
                var kind = entry.getKey();
                var compiled = PixelModels.compiled(kind);
                if (compiled == null) continue;
                compiled.ensureUploaded();
                RenderSystem.setShaderTexture(0, PixelModelRenderer.texture(kind));
                RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                if (compiled.fixed()) {
                    drawFixedBodies(compiled, list, shader, worldUniform, lightUniform, viewMatrix, projMatrix);
                    drawClosedLenses(compiled.base().lensVbo(), list, null, shader, worldUniform, lightUniform, viewMatrix, projMatrix, false, null, 0);
                } else {
                    drawArticulatedBodies(compiled, list, shader, worldUniform, lightUniform, viewMatrix, projMatrix);
                }
            }
            VertexBuffer.unbind();
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            lightTexture.turnOffLightLayer();
            drawLenses();
        } finally {
            VertexBuffer.unbind();
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            lightTexture.turnOffLightLayer();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            RenderSystem.setShader(() -> prevShader);
            RenderSystem.setShaderTexture(0, prevTexture);
            clear();
        }
    }

    private static void drawFixedBodies(PixelModels.Compiled compiled, List<Instance> list, ShaderInstance shader,
                                        com.mojang.blaze3d.shaders.AbstractUniform worldUniform,
                                        com.mojang.blaze3d.shaders.AbstractUniform lightUniform,
                                        Matrix4f viewMatrix, Matrix4f projMatrix) {
        VertexBuffer bound = null;
        for (int i = 0; i < list.size(); i++) {
            var inst = list.get(i);
            var vbo = compiled.fixedPart(inst.mount).bodyVbo(lodFor(inst.transform));
            if (vbo == null) continue;
            if (vbo != bound) {
                vbo.bind();
                bound = vbo;
            }
            worldUniform.set(inst.transform);
            lightUniform.set(LightTexture.block(inst.light) + 0.5f, LightTexture.sky(inst.light) + 0.5f);
            vbo.drawWithShader(viewMatrix, projMatrix, shader);
        }
    }

    private static void drawArticulatedBodies(PixelModels.Compiled compiled, List<Instance> list, ShaderInstance shader,
                                              com.mojang.blaze3d.shaders.AbstractUniform worldUniform,
                                              com.mojang.blaze3d.shaders.AbstractUniform lightUniform,
                                              Matrix4f viewMatrix, Matrix4f projMatrix) {
        var pivot = compiled.pivot();
        float px = pivot[0], py = pivot[1], pz = pivot[2];
        float neutralTilt = compiled.neutralTilt();

        VertexBuffer bound = null;
        for (int i = 0; i < list.size(); i++) {
            var inst = list.get(i);
            int lod = lodFor(inst.transform);
            float blockL = LightTexture.block(inst.light) + 0.5f;
            float skyL = LightTexture.sky(inst.light) + 0.5f;
            lightUniform.set(blockL, skyL);

            var baseVbo = compiled.base().bodyVbo(lod);
            if (baseVbo != null) {
                if (baseVbo != bound) { baseVbo.bind(); bound = baseVbo; }
                worldUniform.set(inst.transform);
                baseVbo.drawWithShader(viewMatrix, projMatrix, shader);
            }

            FixtureGeometry.computeArticulation(inst.mount, inst.state, neutralTilt, ARTIC_SCRATCH);
            float pan = ARTIC_SCRATCH[0];
            float tilt = ARTIC_SCRATCH[1];
            PAN_MAT.set(inst.transform);
            if (pan != 0) PAN_MAT.rotateY((float) Math.toRadians(-pan));

            var panVbo = compiled.pan().bodyVbo(lod);
            if (panVbo != null) {
                if (panVbo != bound) { panVbo.bind(); bound = panVbo; }
                worldUniform.set(PAN_MAT);
                panVbo.drawWithShader(viewMatrix, projMatrix, shader);
            }

            HEAD_MAT.set(PAN_MAT);
            if (tilt != 0) {
                HEAD_MAT.translate(px, py, pz)
                        .rotateX((float) Math.toRadians(tilt))
                        .translate(-px, -py, -pz);
            }
            var headVbo = compiled.head().bodyVbo(lod);
            if (headVbo != null) {
                if (headVbo != bound) { headVbo.bind(); bound = headVbo; }
                worldUniform.set(HEAD_MAT);
                headVbo.drawWithShader(viewMatrix, projMatrix, shader);
            }
        }
        drawClosedLenses(compiled.head().lensVbo(), list, compiled, shader, worldUniform, lightUniform, viewMatrix, projMatrix, true, pivot, neutralTilt);
    }

    private static void drawClosedLenses(VertexBuffer lensVbo, List<Instance> list, PixelModels.Compiled compiled,
                                         ShaderInstance shader,
                                         com.mojang.blaze3d.shaders.AbstractUniform worldUniform,
                                         com.mojang.blaze3d.shaders.AbstractUniform lightUniform,
                                         Matrix4f viewMatrix, Matrix4f projMatrix,
                                         boolean articulated, float[] pivot, float neutralTilt) {
        if (lensVbo == null) return;
        boolean bound = false;
        for (int i = 0; i < list.size(); i++) {
            var inst = list.get(i);
            if (inst.state != null && inst.state.brightness() > 0) continue;
            if (!bound) {
                RenderSystem.setShaderColor(0x55 / 255f, 0x59 / 255f, 0x5d / 255f, 1f);
                lensVbo.bind();
                bound = true;
            }
            if (articulated) {
                FixtureGeometry.computeArticulation(inst.mount, inst.state, neutralTilt, ARTIC_SCRATCH);
                float pan = ARTIC_SCRATCH[0];
                float tilt = ARTIC_SCRATCH[1];
                HEAD_MAT.set(inst.transform);
                if (pan != 0) HEAD_MAT.rotateY((float) Math.toRadians(-pan));
                if (tilt != 0) {
                    HEAD_MAT.translate(pivot[0], pivot[1], pivot[2])
                            .rotateX((float) Math.toRadians(tilt))
                            .translate(-pivot[0], -pivot[1], -pivot[2]);
                }
                worldUniform.set(HEAD_MAT);
            } else {
                worldUniform.set(inst.transform);
            }
            lightUniform.set(LightTexture.block(inst.light) + 0.5f, LightTexture.sky(inst.light) + 0.5f);
            lensVbo.drawWithShader(viewMatrix, projMatrix, shader);
        }
        if (bound) RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
    }

    private static void drawLenses() {
        var pose = new PoseStack();
        for (var entry : queue.entrySet()) {
            var list = entry.getValue();
            if (list.isEmpty() || !entry.getKey().emitsLight()) continue;
            var type = PixelModelRenderer.glowType(entry.getKey());
            com.mojang.blaze3d.vertex.BufferBuilder vertices = null;
            for (int i = 0; i < list.size(); i++) {
                var inst = list.get(i);
                if (inst.state == null || inst.state.brightness() <= 0) continue;
                if (vertices == null) vertices = Tesselator.getInstance().begin(type.mode(), type.format());
                pose.pushPose();
                pose.mulPose(inst.transform);
                PixelModelRenderer.glow(entry.getKey(), inst.mount, inst.state, pose, vertices, inst.overlay);
                pose.popPose();
            }
            if (vertices != null) {
                var mesh = vertices.build();
                if (mesh != null) type.draw(mesh);
            }
        }
    }

    private static int lodFor(Matrix4f mat) {
        float x = mat.m30(), y = mat.m31(), z = mat.m32();
        float distSq = x * x + y * y + z * z;
        if (distSq >= FAR_LOD_SQ) return 2;
        if (distSq >= MID_LOD_SQ) return 1;
        return 0;
    }

    private static boolean isEmpty() {
        for (var list : queue.values()) {
            if (!list.isEmpty()) return false;
        }
        return true;
    }

    private record Instance(FixturePlacement.Mount mount, EffectEvaluator.Output state,
                            Matrix4f transform, int light, int overlay) {}
}

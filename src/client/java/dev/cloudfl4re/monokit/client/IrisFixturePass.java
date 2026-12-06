package dev.cloudfl4re.monokit.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import dev.cloudfl4re.monokit.client.model.PixelModelRenderer;
import dev.cloudfl4re.monokit.client.model.PixelModels;
import dev.cloudfl4re.monokit.items.FixturePlacement;
import dev.cloudfl4re.monokit.model.EffectEvaluator;
import dev.cloudfl4re.monokit.model.FixtureKind;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import net.irisshaders.iris.api.v0.IrisApi;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

public final class IrisFixturePass {
    private static final boolean INSTALLED = ModList.get() != null && ModList.get().isLoaded("iris");
    private static final EnumMap<FixtureKind, List<Lens>> lenses = new EnumMap<>(FixtureKind.class);

    private IrisFixturePass() {}

    public static boolean active() { return INSTALLED && IrisApi.getInstance().isShaderPackInUse(); }
    public static boolean shadowPass() { return INSTALLED && IrisApi.getInstance().isRenderingShadowPass(); }

    public static boolean defer(FixtureKind kind, EffectEvaluator.Output state, PoseStack pose, int overlay) {
        return defer(kind, FixturePlacement.Mount.FLOOR, state, pose, overlay);
    }

    public static boolean defer(FixtureKind kind, FixturePlacement.Mount mount, EffectEvaluator.Output state,
                                PoseStack pose, int overlay) {
        if (!active()) return false;
        if (state != null && state.brightness() > 0 && !IrisApi.getInstance().isRenderingShadowPass()) {
            var mat = new Matrix4f(pose.last().pose());
            lenses.computeIfAbsent(kind, ignored -> new ArrayList<>()).add(new Lens(mount, state, mat, overlay));
            if (kind == FixtureKind.Q7 || kind == FixtureKind.LINE) {
                PanelHaloRenderer.enqueue(kind, state, mat);
            }
        }
        return true;
    }

    public static void clear() { lenses.values().forEach(List::clear); }

    public static void render(RenderLevelStageEvent event) {
        if (IrisApi.getInstance().isRenderingShadowPass()) return;
        BeamOcclusion.update(event);
        var projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        var sorting = RenderSystem.getVertexSorting();
        var shader = RenderSystem.getShader();
        int texture = RenderSystem.getShaderTexture(0);
        var view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        try {
            Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
            view.set(event.getModelViewMatrix());
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), sorting);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            drawLenses();
            PlayerLightRenderer.render(event);
            BeamRenderer.render(event);
            LaserRenderer.render(event);
            SurfaceLightRenderer.render(event);
            PanelWashRenderer.render(event);
            PanelHaloRenderer.render(event);
            GlareRenderer.render(event);
        } finally {
            view.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, sorting);
            RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderTexture(0, texture);
            clear();
        }
    }

    static float panelIrisNormalBias(FixtureKind kind) {
        if (kind == FixtureKind.Q7) return 0.007f;
        if (kind == FixtureKind.LINE) return 0.004f;
        return 0.0f;
    }

    private static void drawLenses() {
        var pose = new PoseStack();
        for (var entry : lenses.entrySet()) {
            if (entry.getValue().isEmpty()) continue;
            var kind = entry.getKey();
            float normalBias = panelIrisNormalBias(kind);
            var compiled = normalBias > 0f ? PixelModels.compiled(kind) : null;
            var panelBounds = compiled != null ? compiled.panelBounds() : null;
            var type = PixelModelRenderer.glowType(kind);
            var vertices = Tesselator.getInstance().begin(type.mode(), type.format());
            for (var lens : entry.getValue()) {
                pose.pushPose();
                pose.mulPose(lens.transform);
                if (panelBounds != null) {
                    pose.translate(panelBounds.nx() * normalBias, panelBounds.ny() * normalBias, panelBounds.nz() * normalBias);
                }
                PixelModelRenderer.glow(kind, lens.mount, lens.state, pose, vertices, lens.overlay);
                pose.popPose();
            }
            var mesh = vertices.build();
            if (mesh != null) type.draw(mesh);
        }
    }

    private record Lens(FixturePlacement.Mount mount, EffectEvaluator.Output state, Matrix4f transform, int overlay) {}
}

package dev.cloudfl4re.monokit.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import dev.cloudfl4re.monokit.client.audio.SpeakerOverlayRenderer;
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
    private static final EnumMap<FixtureKind, LensPool> lenses = new EnumMap<>(FixtureKind.class);
    private static final PoseStack LENS_POSE = new PoseStack();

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
            var pool = lenses.computeIfAbsent(kind, ignored -> new LensPool());
            var lens = pool.obtain();
            lens.set(mount, state, pose.last().pose(), overlay);
            if (kind == FixtureKind.Q7 || kind == FixtureKind.LINE) {
                PanelHaloRenderer.enqueue(kind, state, lens.transform);
            }
        }
        return true;
    }

    public static void clear() {
        for (var pool : lenses.values()) {
            pool.clear();
        }
    }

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
            SpeakerOverlayRenderer.render(event);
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
        for (var entry : lenses.entrySet()) {
            var pool = entry.getValue();
            if (pool.count == 0) continue;
            var kind = entry.getKey();
            float normalBias = panelIrisNormalBias(kind);
            var compiled = normalBias > 0f ? PixelModels.compiled(kind) : null;
            var panelBounds = compiled != null ? compiled.panelBounds() : null;
            var type = PixelModelRenderer.glowType(kind);
            var vertices = Tesselator.getInstance().begin(type.mode(), type.format());
            int count = pool.count;
            var items = pool.items;
            for (int i = 0; i < count; i++) {
                var lens = items.get(i);
                LENS_POSE.pushPose();
                LENS_POSE.mulPose(lens.transform);
                if (panelBounds != null) {
                    LENS_POSE.translate(panelBounds.nx() * normalBias, panelBounds.ny() * normalBias, panelBounds.nz() * normalBias);
                }
                PixelModelRenderer.glow(kind, lens.mount, lens.state, LENS_POSE, vertices, lens.overlay);
                LENS_POSE.popPose();
            }
            var mesh = vertices.build();
            if (mesh != null) type.draw(mesh);
        }
    }

    private static final class LensPool {
        final ArrayList<Lens> items = new ArrayList<>();
        int count;

        Lens obtain() {
            if (count < items.size()) {
                return items.get(count++);
            }
            Lens lens = new Lens();
            items.add(lens);
            count++;
            return lens;
        }

        void clear() {
            for (int i = 0; i < count; i++) {
                items.get(i).state = null;
            }
            count = 0;
        }
    }

    private static final class Lens {
        FixturePlacement.Mount mount;
        EffectEvaluator.Output state;
        final Matrix4f transform = new Matrix4f();
        int overlay;

        void set(FixturePlacement.Mount mount, EffectEvaluator.Output state, Matrix4f mat, int overlay) {
            this.mount = mount;
            this.state = state;
            this.transform.set(mat);
            this.overlay = overlay;
        }
    }
}

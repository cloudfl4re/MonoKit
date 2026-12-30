package dev.cloudfl4re.monokit.client;

import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.cloudfl4re.monokit.client.model.PixelModelRenderer;
import dev.cloudfl4re.monokit.client.model.PixelModels;
import dev.cloudfl4re.monokit.items.FixturePlacement;
import dev.cloudfl4re.monokit.model.EffectEvaluator;
import dev.cloudfl4re.monokit.model.FixtureKind;
import java.util.ArrayList;
import java.util.EnumMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.ShaderInstance;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

public final class StaticFixturePass {
    private static final float MID_LOD_SQ = 32f * 32f;
    private static final float FAR_LOD_SQ = 64f * 64f;
    private static final EnumMap<FixtureKind, Pool> queue = new EnumMap<>(FixtureKind.class);
    private static final Matrix4f PAN_MAT = new Matrix4f();
    private static final Matrix4f HEAD_MAT = new Matrix4f();
    private static final float[] ARTIC_SCRATCH = new float[2];
    private static final PoseStack LENS_POSE = new PoseStack();

    private StaticFixturePass() {}

    public static boolean defer(FixtureKind kind, EffectEvaluator.Output state, PoseStack pose, int light, int overlay) {
        return defer(kind, FixturePlacement.Mount.FLOOR, state, pose, light, overlay);
    }

    public static boolean defer(FixtureKind kind, FixturePlacement.Mount mount, EffectEvaluator.Output state,
                                PoseStack pose, int light, int overlay) {
        return defer(kind, mount, state, 0f, pose, light, overlay);
    }

    public static boolean defer(FixtureKind kind, FixturePlacement.Mount mount, EffectEvaluator.Output state,
                                float excursionZ, PoseStack pose, int light, int overlay) {
        if (FixtureLightShaders.body() == null || PixelModels.compiled(kind) == null) return false;
        var pool = queue.computeIfAbsent(kind, ignored -> new Pool());
        var inst = pool.obtain();
        inst.set(mount, state, excursionZ, pose.last().pose(), light, overlay);
        if (kind == FixtureKind.Q7 || kind == FixtureKind.LINE) {
            PanelHaloRenderer.enqueue(kind, state, inst.transform);
        }
        return true;
    }

    public static void clear() {
        for (var pool : queue.values()) {
            pool.clear();
        }
    }

    public static void render(RenderLevelStageEvent event) {
        var shader = FixtureLightShaders.body();
        if (shader == null || isEmpty()) return;
        var minecraft = Minecraft.getInstance();
        var window = minecraft.getWindow();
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
            Uniform worldUniform = shader.getUniform("WorldMat");
            Uniform lightUniform = shader.getUniform("LightUV");
            Uniform colorModUniform = shader.COLOR_MODULATOR;
            for (var entry : queue.entrySet()) {
                var pool = entry.getValue();
                if (pool.count == 0) continue;
                var kind = entry.getKey();
                var compiled = PixelModels.compiled(kind);
                if (compiled == null) continue;
                compiled.ensureUploaded();
                RenderSystem.setShaderTexture(0, PixelModelRenderer.texture(kind));
                RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                shader.setDefaultUniforms(VertexFormat.Mode.QUADS, viewMatrix, projMatrix, window);
                shader.apply();
                try {
                    if (compiled.fixed()) {
                        drawFixedBodies(compiled, pool, worldUniform, lightUniform);
                        drawClosedLenses(compiled.base().lensVbo(), pool, worldUniform, lightUniform, colorModUniform, false, null);
                    } else if (kind.isSubwoofer()) {
                        drawSubwooferBodies(compiled, pool, worldUniform, lightUniform);
                    } else {
                        drawArticulatedBodies(compiled, pool, worldUniform, lightUniform, colorModUniform);
                    }
                } finally {
                    shader.clear();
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

    private static void drawFixedBodies(PixelModels.Compiled compiled, Pool pool,
                                        Uniform worldUniform, Uniform lightUniform) {
        VertexBuffer bound = null;
        int count = pool.count;
        var items = pool.items;
        for (int i = 0; i < count; i++) {
            var inst = items.get(i);
            var vbo = compiled.fixedPart(inst.mount).bodyVbo(lodFor(inst.transform));
            if (vbo == null) continue;
            if (vbo != bound) {
                vbo.bind();
                bound = vbo;
            }
            if (worldUniform != null) {
                worldUniform.set(inst.transform);
                worldUniform.upload();
            }
            if (lightUniform != null) {
                lightUniform.set(LightTexture.block(inst.light) + 0.5f, LightTexture.sky(inst.light) + 0.5f);
                lightUniform.upload();
            }
            vbo.draw();
        }
    }

    private static void drawSubwooferBodies(PixelModels.Compiled compiled, Pool pool,
                                            Uniform worldUniform, Uniform lightUniform) {
        int count = pool.count;
        var items = pool.items;
        for (int i = 0; i < count; i++) {
            var inst = items.get(i);
            inst.lod = lodFor(inst.transform);
        }
        VertexBuffer bound = null;
        var basePart = compiled.base();
        for (int i = 0; i < count; i++) {
            var inst = items.get(i);
            var baseVbo = basePart.bodyVbo(inst.lod);
            if (baseVbo == null) continue;
            if (baseVbo != bound) { baseVbo.bind(); bound = baseVbo; }
            if (worldUniform != null) {
                worldUniform.set(inst.transform);
                worldUniform.upload();
            }
            if (lightUniform != null) {
                lightUniform.set(LightTexture.block(inst.light) + 0.5f, LightTexture.sky(inst.light) + 0.5f);
                lightUniform.upload();
            }
            baseVbo.draw();
        }
        var headPart = compiled.head();
        for (int i = 0; i < count; i++) {
            var inst = items.get(i);
            var headVbo = headPart.bodyVbo(inst.lod);
            if (headVbo == null) continue;
            if (headVbo != bound) { headVbo.bind(); bound = headVbo; }
            if (inst.excursionZ != 0f) {
                HEAD_MAT.set(inst.transform).translate(0f, 0f, inst.excursionZ);
                if (worldUniform != null) {
                    worldUniform.set(HEAD_MAT);
                    worldUniform.upload();
                }
            } else if (worldUniform != null) {
                worldUniform.set(inst.transform);
                worldUniform.upload();
            }
            if (lightUniform != null) {
                lightUniform.set(LightTexture.block(inst.light) + 0.5f, LightTexture.sky(inst.light) + 0.5f);
                lightUniform.upload();
            }
            headVbo.draw();
        }
    }

    private static void drawArticulatedBodies(PixelModels.Compiled compiled, Pool pool,
                                              Uniform worldUniform, Uniform lightUniform, Uniform colorModUniform) {
        var pivot = compiled.pivot();
        float px = pivot[0], py = pivot[1], pz = pivot[2];
        float neutralTilt = compiled.neutralTilt();
        int count = pool.count;
        var items = pool.items;

        for (int i = 0; i < count; i++) {
            var inst = items.get(i);
            inst.lod = lodFor(inst.transform);
            FixtureGeometry.computeArticulation(inst.mount, inst.state, neutralTilt, ARTIC_SCRATCH);
            inst.pan = ARTIC_SCRATCH[0];
            inst.tilt = ARTIC_SCRATCH[1];
        }

        VertexBuffer bound = null;
        var basePart = compiled.base();
        for (int i = 0; i < count; i++) {
            var inst = items.get(i);
            var baseVbo = basePart.bodyVbo(inst.lod);
            if (baseVbo == null) continue;
            if (baseVbo != bound) { baseVbo.bind(); bound = baseVbo; }
            if (worldUniform != null) {
                worldUniform.set(inst.transform);
                worldUniform.upload();
            }
            if (lightUniform != null) {
                lightUniform.set(LightTexture.block(inst.light) + 0.5f, LightTexture.sky(inst.light) + 0.5f);
                lightUniform.upload();
            }
            baseVbo.draw();
        }

        var panPart = compiled.pan();
        for (int i = 0; i < count; i++) {
            var inst = items.get(i);
            var panVbo = panPart.bodyVbo(inst.lod);
            if (panVbo == null) continue;
            if (panVbo != bound) { panVbo.bind(); bound = panVbo; }
            PAN_MAT.set(inst.transform);
            if (inst.pan != 0f) PAN_MAT.rotateY((float) Math.toRadians(-inst.pan));
            if (worldUniform != null) {
                worldUniform.set(PAN_MAT);
                worldUniform.upload();
            }
            if (lightUniform != null) {
                lightUniform.set(LightTexture.block(inst.light) + 0.5f, LightTexture.sky(inst.light) + 0.5f);
                lightUniform.upload();
            }
            panVbo.draw();
        }

        var headPart = compiled.head();
        for (int i = 0; i < count; i++) {
            var inst = items.get(i);
            var headVbo = headPart.bodyVbo(inst.lod);
            if (headVbo == null) continue;
            if (headVbo != bound) { headVbo.bind(); bound = headVbo; }
            HEAD_MAT.set(inst.transform);
            if (inst.pan != 0f) HEAD_MAT.rotateY((float) Math.toRadians(-inst.pan));
            if (inst.tilt != 0f) {
                HEAD_MAT.translate(px, py, pz)
                        .rotateX((float) Math.toRadians(inst.tilt))
                        .translate(-px, -py, -pz);
            }
            if (worldUniform != null) {
                worldUniform.set(HEAD_MAT);
                worldUniform.upload();
            }
            if (lightUniform != null) {
                lightUniform.set(LightTexture.block(inst.light) + 0.5f, LightTexture.sky(inst.light) + 0.5f);
                lightUniform.upload();
            }
            headVbo.draw();
        }

        drawClosedLenses(headPart.lensVbo(), pool, worldUniform, lightUniform, colorModUniform, true, pivot);
    }

    private static void drawClosedLenses(VertexBuffer lensVbo, Pool pool,
                                         Uniform worldUniform, Uniform lightUniform, Uniform colorModUniform,
                                         boolean articulated, float[] pivot) {
        if (lensVbo == null) return;
        boolean bound = false;
        int count = pool.count;
        var items = pool.items;
        for (int i = 0; i < count; i++) {
            var inst = items.get(i);
            if (inst.state != null && inst.state.brightness() > 0) continue;
            if (!bound) {
                if (colorModUniform != null) {
                    colorModUniform.set(0x55 / 255f, 0x59 / 255f, 0x5d / 255f, 1f);
                    colorModUniform.upload();
                }
                lensVbo.bind();
                bound = true;
            }
            if (articulated) {
                HEAD_MAT.set(inst.transform);
                if (inst.pan != 0f) HEAD_MAT.rotateY((float) Math.toRadians(-inst.pan));
                if (inst.tilt != 0f) {
                    HEAD_MAT.translate(pivot[0], pivot[1], pivot[2])
                            .rotateX((float) Math.toRadians(inst.tilt))
                            .translate(-pivot[0], -pivot[1], -pivot[2]);
                }
                if (worldUniform != null) {
                    worldUniform.set(HEAD_MAT);
                    worldUniform.upload();
                }
            } else if (worldUniform != null) {
                worldUniform.set(inst.transform);
                worldUniform.upload();
            }
            if (lightUniform != null) {
                lightUniform.set(LightTexture.block(inst.light) + 0.5f, LightTexture.sky(inst.light) + 0.5f);
                lightUniform.upload();
            }
            lensVbo.draw();
        }
        if (bound && colorModUniform != null) {
            colorModUniform.set(1f, 1f, 1f, 1f);
            colorModUniform.upload();
        }
    }

    private static void drawLenses() {
        for (var entry : queue.entrySet()) {
            var pool = entry.getValue();
            if (pool.count == 0 || !entry.getKey().emitsLight()) continue;
            var type = PixelModelRenderer.glowType(entry.getKey());
            com.mojang.blaze3d.vertex.BufferBuilder vertices = null;
            int count = pool.count;
            var items = pool.items;
            for (int i = 0; i < count; i++) {
                var inst = items.get(i);
                if (inst.state == null || inst.state.brightness() <= 0) continue;
                if (vertices == null) vertices = Tesselator.getInstance().begin(type.mode(), type.format());
                LENS_POSE.pushPose();
                LENS_POSE.mulPose(inst.transform);
                PixelModelRenderer.glow(entry.getKey(), inst.mount, inst.state, LENS_POSE, vertices, inst.overlay);
                LENS_POSE.popPose();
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
        for (var pool : queue.values()) {
            if (pool.count > 0) return false;
        }
        return true;
    }

    private static final class Pool {
        final ArrayList<Instance> items = new ArrayList<>();
        int count;

        Instance obtain() {
            if (count < items.size()) {
                return items.get(count++);
            }
            Instance inst = new Instance();
            items.add(inst);
            count++;
            return inst;
        }

        void clear() {
            for (int i = 0; i < count; i++) {
                items.get(i).state = null;
            }
            count = 0;
        }
    }

    private static final class Instance {
        FixturePlacement.Mount mount;
        EffectEvaluator.Output state;
        final Matrix4f transform = new Matrix4f();
        int light;
        int overlay;
        float excursionZ;
        float pan;
        float tilt;
        int lod;

        void set(FixturePlacement.Mount mount, EffectEvaluator.Output state, float excursionZ, Matrix4f mat, int light, int overlay) {
            this.mount = mount;
            this.state = state;
            this.excursionZ = excursionZ;
            this.transform.set(mat);
            this.light = light;
            this.overlay = overlay;
        }
    }
}

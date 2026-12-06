package dev.cloudfl4re.monokit.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.cloudfl4re.monokit.client.model.PixelModels;
import dev.cloudfl4re.monokit.model.EffectEvaluator;
import dev.cloudfl4re.monokit.model.FixtureKind;
import java.util.ArrayList;
import net.minecraft.client.renderer.ShaderInstance;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class PanelHaloRenderer {
    private static final float Q7_HALO_PAD = 0.56f;
    private static final float LINE_HALO_PAD = 0.46f;
    private static final float MAX_DIST_SQ = 96f * 96f;
    static final float HALO_FORWARD_OFFSET = 0.016f;

    private static final ArrayList<Slot> q7Pool = new ArrayList<>();
    private static final ArrayList<Slot> linePool = new ArrayList<>();
    private static int q7Count;
    private static int lineCount;

    private static final Vector3f TMP_CENTER = new Vector3f();
    private static final Vector3f TMP_R = new Vector3f();
    private static final Vector3f TMP_U = new Vector3f();
    private static final Vector3f TMP_F = new Vector3f();
    private static final Vector3f TMP_V = new Vector3f();

    private PanelHaloRenderer() {}

    public static void enqueue(FixtureKind kind, EffectEvaluator.Output state, Matrix4f transform) {
        if (state == null || state.brightness() <= 0.001) return;
        if (kind == FixtureKind.Q7) {
            Slot slot = obtain(q7Pool, q7Count++);
            slot.set(transform, state.color(), (float) state.brightness());
        } else if (kind == FixtureKind.LINE) {
            Slot slot = obtain(linePool, lineCount++);
            slot.set(transform, state.color(), (float) state.brightness());
        }
    }

    public static void clear() {
        q7Count = 0;
        lineCount = 0;
    }

    public static void render(RenderLevelStageEvent event) {
        if (q7Count == 0 && lineCount == 0) return;
        var shader = FixtureLightShaders.panelHalo();
        if (shader == null) {
            clear();
            return;
        }
        var poseMat = event.getPoseStack().last().pose();
        FixtureLightShaders.enableAdditiveBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        FixtureLightShaders.beginHaloDepth();
        RenderSystem.setShader(FixtureLightShaders::panelHalo);
        try {
            if (q7Count > 0) renderBatch(FixtureKind.Q7, q7Pool, q7Count, Q7_HALO_PAD, shader, poseMat);
            if (lineCount > 0) renderBatch(FixtureKind.LINE, linePool, lineCount, LINE_HALO_PAD, shader, poseMat);
        } finally {
            FixtureLightShaders.endSurfaceDepth();
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            clear();
        }
    }

    private static void renderBatch(FixtureKind kind, ArrayList<Slot> pool, int count, float haloPad,
                                    ShaderInstance shader, Matrix4f poseMat) {
        var compiled = PixelModels.compiled(kind);
        if (compiled == null) return;
        var bounds = compiled.panelBounds();
        if (bounds == null) return;

        var halfSizeUniform = shader.getUniform("HalfSize");
        var haloPadUniform = shader.getUniform("HaloPad");
        if (halfSizeUniform != null) halfSizeUniform.set(bounds.halfW(), bounds.halfH());
        if (haloPadUniform != null) haloPadUniform.set(haloPad);

        float spanX = bounds.halfW() + haloPad;
        float spanY = bounds.halfH() + haloPad;
        BufferBuilder buffer = null;

        for (int i = 0; i < count; i++) {
            Slot slot = pool.get(i);
            Matrix4f mat = slot.transform;
            mat.transformPosition(bounds.cx(), bounds.cy(), bounds.cz(), TMP_CENTER);
            float distSq = TMP_CENTER.lengthSquared();
            if (distSq > MAX_DIST_SQ || distSq < 1e-4f) continue;

            mat.transformDirection(1f, 0f, 0f, TMP_R).normalize();
            mat.transformDirection(0f, 1f, 0f, TMP_U).normalize();
            mat.transformDirection(bounds.nx(), bounds.ny(), bounds.nz(), TMP_F).normalize();
            TMP_V.set(-TMP_CENTER.x, -TMP_CENTER.y, -TMP_CENTER.z).normalize();

            float facingDot = TMP_F.dot(TMP_V);
            float frontVis = smoothstep(0.02f, 0.28f, facingDot);
            if (frontVis <= 0.005f) continue;

            int r = (slot.color >> 16) & 255;
            int g = (slot.color >> 8) & 255;
            int b = slot.color & 255;
            int alpha = Math.clamp(Math.round(Math.clamp(slot.brightness, 0f, 1f) * frontVis * 255f), 0, 255);
            if (alpha <= 0) continue;

            if (buffer == null) {
                buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
            }

            float cx = TMP_CENTER.x + TMP_F.x * HALO_FORWARD_OFFSET;
            float cy = TMP_CENTER.y + TMP_F.y * HALO_FORWARD_OFFSET;
            float cz = TMP_CENTER.z + TMP_F.z * HALO_FORWARD_OFFSET;
            emitQuad(buffer, poseMat, cx, cy, cz, TMP_R, TMP_U, spanX, spanY, r, g, b, alpha);
        }

        if (buffer != null) {
            var mesh = buffer.build();
            if (mesh != null) BufferUploader.drawWithShader(mesh);
        }
    }

    private static void emitQuad(BufferBuilder buffer, Matrix4f poseMat, float cx, float cy, float cz,
                                 Vector3f axisR, Vector3f axisU, float spanX, float spanY,
                                 int r, int g, int b, int a) {
        float rx = axisR.x * spanX, ry = axisR.y * spanX, rz = axisR.z * spanX;
        float ux = axisU.x * spanY, uy = axisU.y * spanY, uz = axisU.z * spanY;

        float x0 = cx - rx - ux, y0 = cy - ry - uy, z0 = cz - rz - uz;
        float x1 = cx + rx - ux, y1 = cy + ry - uy, z1 = cz + rz - uz;
        float x2 = cx + rx + ux, y2 = cy + ry + uy, z2 = cz + rz + uz;
        float x3 = cx - rx + ux, y3 = cy - ry + uy, z3 = cz - rz + uz;

        vertex(buffer, poseMat, x0, y0, z0, -spanX, -spanY, r, g, b, a);
        vertex(buffer, poseMat, x1, y1, z1, spanX, -spanY, r, g, b, a);
        vertex(buffer, poseMat, x2, y2, z2, spanX, spanY, r, g, b, a);
        vertex(buffer, poseMat, x0, y0, z0, -spanX, -spanY, r, g, b, a);
        vertex(buffer, poseMat, x2, y2, z2, spanX, spanY, r, g, b, a);
        vertex(buffer, poseMat, x3, y3, z3, -spanX, spanY, r, g, b, a);
    }

    private static void vertex(BufferBuilder buffer, Matrix4f poseMat, float x, float y, float z,
                               float u, float v, int r, int g, int b, int a) {
        buffer.addVertex(poseMat, x, y, z).setUv(u, v).setColor(r, g, b, a);
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        float t = Math.clamp((x - edge0) / (edge1 - edge0), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    private static Slot obtain(ArrayList<Slot> pool, int index) {
        if (index < pool.size()) return pool.get(index);
        Slot slot = new Slot();
        pool.add(slot);
        return slot;
    }

    private static final class Slot {
        final Matrix4f transform = new Matrix4f();
        int color;
        float brightness;

        void set(Matrix4f mat, int color, float brightness) {
            this.transform.set(mat);
            this.color = color;
            this.brightness = brightness;
        }
    }
}

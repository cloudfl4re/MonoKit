package dev.cloudfl4re.monopyro.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.nio.FloatBuffer;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL31;

final class PyroRenderer {
    private static final Matrix4f VIEW_MATRIX = new Matrix4f();
    private static final Matrix4f PROJ_MATRIX = new Matrix4f();
    private static final Matrix4f CLIP_MATRIX = new Matrix4f();
    private static final Matrix4f SAVED_PROJ = new Matrix4f();
    private static final FrustumIntersection FRUSTUM = new FrustumIntersection();
    private static final JetPass JETS = new JetPass();
    private static final float[] DEPTH_VIEWPORT = new float[4];
    private static final float[] COLOR_SCRATCH = new float[4];
    private static final float[] LIFE_COLOR_SCRATCH = new float[4];
    private static final float[] TRAIL_PX = new float[PyroPool.MAX_TRAIL_POINTS + 1];
    private static final float[] TRAIL_PY = new float[PyroPool.MAX_TRAIL_POINTS + 1];
    private static final float[] TRAIL_PZ = new float[PyroPool.MAX_TRAIL_POINTS + 1];
    private static final float[] TRAIL_AGE = new float[PyroPool.MAX_TRAIL_POINTS + 1];

    private static final int[] SMOKE_IDX = new int[PyroPool.MAX_PARTICLES];
    private static final float[] SMOKE_DIST = new float[PyroPool.MAX_PARTICLES];
    private static final int[] CONFETTI_IDX = new int[PyroPool.MAX_PARTICLES];
    private static final float[] CONFETTI_DIST = new float[PyroPool.MAX_PARTICLES];
    private static final int[] FLAME_IDX = new int[PyroPool.MAX_PARTICLES];
    private static final int[] GLOW_IDX = new int[PyroPool.MAX_PARTICLES];
    private static final int[] SORT_STACK = new int[64];

    private static final long START_NANOS = System.nanoTime();
    private static boolean pipelineWarmed;

    private PyroRenderer() {}

    static void invalidatePipeline() {
        pipelineWarmed = false;
        JETS.clear();
    }

    static void render(RenderLevelStageEvent event, PyroPool pool, List<Sequence> active) {
        if (IrisCompat.shadowPass()) return;
        boolean afterLevel = IrisCompat.shaderPackActive() || Minecraft.useShaderTransparency();
        var stage = event.getStage();
        if (afterLevel) {
            if (stage != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        } else {
            if (stage != RenderLevelStageEvent.Stage.AFTER_WEATHER) return;
        }

        if (PyroShaders.smoke() == null || PyroShaders.confetti() == null || PyroShaders.flame() == null
                || PyroShaders.glow() == null || PyroShaders.trail() == null) {
            return;
        }

        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        boolean empty = pool.isEmpty() && active.isEmpty();
        if (pipelineWarmed && empty) return;

        setWorldMatrices(event);
        if (!pipelineWarmed) {
            if (afterLevel) {
                warmPipelineAfterLevel(event, mc);
            } else {
                warmPipeline(mc);
            }
            pipelineWarmed = true;
        }
        if (empty) return;

        if (afterLevel) {
            renderAfterLevel(event, pool, mc, active);
        } else {
            renderDirect(event, pool, mc, active);
        }
    }

    private static void setWorldMatrices(RenderLevelStageEvent event) {
        var p = event.getProjectionMatrix();
        float scaleX = Vector3f.length(p.m00(), p.m10(), p.m20());
        float scaleY = Vector3f.length(p.m01(), p.m11(), p.m21());
        float depthScale = -p.m22() / p.m23();
        float depthOffset = Math.fma(depthScale, p.m33(), p.m32());
        PROJ_MATRIX.zero().m00(scaleX).m11(scaleY).m22(depthScale).m23(-1f).m32(depthOffset);
        VIEW_MATRIX.set(
                p.m00() / scaleX, p.m01() / scaleY, -p.m03(), 0f,
                p.m10() / scaleX, p.m11() / scaleY, -p.m13(), 0f,
                p.m20() / scaleX, p.m21() / scaleY, -p.m23(), 0f,
                p.m30() / scaleX, p.m31() / scaleY, -p.m33(), 1f
        ).mul(event.getModelViewMatrix());
    }

    private static void warmPipelineAfterLevel(RenderLevelStageEvent event, Minecraft mc) {
        SAVED_PROJ.set(RenderSystem.getProjectionMatrix());
        var sorting = RenderSystem.getVertexSorting();
        var prevShader = RenderSystem.getShader();
        int prevTex0 = RenderSystem.getShaderTexture(0);
        int prevTex1 = RenderSystem.getShaderTexture(1);
        int prevTex2 = RenderSystem.getShaderTexture(2);
        var viewStack = RenderSystem.getModelViewStack();
        viewStack.pushMatrix();
        try {
            mc.getMainRenderTarget().bindWrite(true);
            viewStack.set(event.getModelViewMatrix());
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), sorting);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            warmPipeline(mc);
        } finally {
            viewStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(SAVED_PROJ, sorting);
            RenderSystem.setShader(() -> prevShader);
            RenderSystem.setShaderTexture(0, prevTex0);
            RenderSystem.setShaderTexture(1, prevTex1);
            RenderSystem.setShaderTexture(2, prevTex2);
        }
    }

    private static void warmPipeline(Minecraft mc) {
        PyroGpuCache.prewarm();
        FloatBuffer inst = PyroGpuCache.acquireInstanceStaging(1);
        for (int i = 0; i < PyroGpuCache.INSTANCE_FLOATS; i++) inst.put(0f);
        PyroGpuCache.uploadInstances(inst, 1);

        FloatBuffer tr = PyroGpuCache.acquireTrailStaging(3);
        for (int i = 0; i < PyroGpuCache.TRAIL_FLOATS * 3; i++) tr.put(0f);
        PyroGpuCache.uploadTrailVertices(tr, 3);

        int prevTex0 = RenderSystem.getShaderTexture(0);
        int prevTex1 = RenderSystem.getShaderTexture(1);
        int prevTex2 = RenderSystem.getShaderTexture(2);
        var prevShader = RenderSystem.getShader();
        boolean depthReady = PyroGpuCache.prepareSceneDepth(DEPTH_VIEWPORT);

        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        VertexBuffer.unbind();
        try {
            drawBillboardPass(mc, PyroShaders.smoke(), PyroGpuCache.TEX_VAPOR, true, depthReady, false,
                    1.0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0, 1);
            drawConfetti(mc, PyroShaders.confetti(), 0f, 0, 1);
            drawBillboardPass(mc, PyroShaders.flame(), PyroGpuCache.TEX_FLAME, true, depthReady, true,
                    1.0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0, 1);
            drawTrailsPass(mc, PyroShaders.trail(), 3);
            drawBillboardPass(mc, PyroShaders.glow(), PyroGpuCache.TEX_GLOW, false, false, true,
                    0.76f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0, 1);
        } finally {
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
            GlStateManager._glBindVertexArray(0);
            VertexBuffer.unbind();
            restoreTextureUnit(GL13.GL_TEXTURE2, 2, prevTex2);
            restoreTextureUnit(GL13.GL_TEXTURE1, 1, prevTex1);
            restoreTextureUnit(GL13.GL_TEXTURE0, 0, prevTex0);
            GlStateManager._activeTexture(GL13.GL_TEXTURE0);
            RenderSystem.setShader(() -> prevShader);
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
    }

    private static void renderAfterLevel(RenderLevelStageEvent event, PyroPool pool, Minecraft mc, List<Sequence> active) {
        SAVED_PROJ.set(RenderSystem.getProjectionMatrix());
        var sorting = RenderSystem.getVertexSorting();
        var prevShader = RenderSystem.getShader();
        int prevTex0 = RenderSystem.getShaderTexture(0);
        int prevTex1 = RenderSystem.getShaderTexture(1);
        int prevTex2 = RenderSystem.getShaderTexture(2);
        var viewStack = RenderSystem.getModelViewStack();
        viewStack.pushMatrix();
        try {
            mc.getMainRenderTarget().bindWrite(true);
            viewStack.set(event.getModelViewMatrix());
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), sorting);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            renderDirect(event, pool, mc, active);
        } finally {
            viewStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(SAVED_PROJ, sorting);
            RenderSystem.setShader(() -> prevShader);
            RenderSystem.setShaderTexture(0, prevTex0);
            RenderSystem.setShaderTexture(1, prevTex1);
            RenderSystem.setShaderTexture(2, prevTex2);
        }
    }

    private static void renderDirect(RenderLevelStageEvent event, PyroPool pool, Minecraft mc,
                                     List<Sequence> active) {
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var camPos = event.getCamera().getPosition();
        float anchorOffX = (float) (pool.anchorX - camPos.x);
        float anchorOffY = (float) (pool.anchorY - camPos.y);
        float anchorOffZ = (float) (pool.anchorZ - camPos.z);

        CLIP_MATRIX.set(PROJ_MATRIX).mul(VIEW_MATRIX);
        FRUSTUM.set(CLIP_MATRIX);

        float rightX = VIEW_MATRIX.m00(), rightY = VIEW_MATRIX.m10(), rightZ = VIEW_MATRIX.m20();
        float rightLen = (float) Math.sqrt(rightX * rightX + rightY * rightY + rightZ * rightZ);
        if (rightLen > 1e-6f) {
            rightX /= rightLen;
            rightY /= rightLen;
            rightZ /= rightLen;
        }
        float upX = VIEW_MATRIX.m01(), upY = VIEW_MATRIX.m11(), upZ = VIEW_MATRIX.m21();
        float upLen = (float) Math.sqrt(upX * upX + upY * upY + upZ * upZ);
        if (upLen > 1e-6f) {
            upX /= upLen;
            upY /= upLen;
            upZ /= upLen;
        }

        int smokeCount = 0;
        int confettiCount = 0;
        int flameCount = 0;
        int glowCount = 0;

        int total = pool.count;
        for (int i = 0; i < total; i++) {
            float rx = pool.prevX[i] + (pool.px[i] - pool.prevX[i]) * pt + anchorOffX;
            float ry = pool.prevY[i] + (pool.py[i] - pool.prevY[i]) * pt + anchorOffY;
            float rz = pool.prevZ[i] + (pool.pz[i] - pool.prevZ[i]) * pt + anchorOffZ;
            ParticleLayer kind = ParticleLayer.VALUES[pool.layer[i]];
            float t = Math.clamp((pool.age[i] + pt) / pool.maxAge[i], 0f, 1f);
            float sz = pool.settled[i] != 0 ? pool.size[i] : pool.size[i] * kind.sampleSize(t);
            if (sz <= 1e-4f) continue;
            float bound = kind.pass == ParticleLayer.Pass.CONFETTI ? sz * (pool.aspect[i] * 1.1f + 1f)
                    : kind.stretched ? sz * kind.lengthScale + 0.5f : sz * 1.15f;
            if (!FRUSTUM.testSphere(rx, ry, rz, bound)) continue;
            switch (kind.pass) {
                case SMOKE -> {
                    SMOKE_IDX[smokeCount] = i;
                    SMOKE_DIST[smokeCount] = rx * rx + ry * ry + rz * rz;
                    smokeCount++;
                }
                case CONFETTI -> {
                    CONFETTI_IDX[confettiCount] = i;
                    CONFETTI_DIST[confettiCount] = rx * rx + ry * ry + rz * rz;
                    confettiCount++;
                }
                case FLAME -> FLAME_IDX[flameCount++] = i;
                case GLOW -> GLOW_IDX[glowCount++] = i;
            }
        }

        if (smokeCount > 1) sortBackToFront(SMOKE_IDX, SMOKE_DIST, smokeCount, pool.order);
        if (confettiCount > 1) sortBackToFront(CONFETTI_IDX, CONFETTI_DIST, confettiCount, pool.order);

        int visibleParticles = smokeCount + confettiCount + flameCount + glowCount;
        int trailVerts = buildTrailBuffer(pool, pt, anchorOffX, anchorOffY, anchorOffZ);
        int jets = JETS.prepare(active, FRUSTUM, camPos);
        if (visibleParticles == 0 && trailVerts == 0 && jets == 0) return;
        boolean depthReady = (smokeCount > 0 || flameCount > 0 || jets > 0)
                && PyroGpuCache.prepareSceneDepth(DEPTH_VIEWPORT);
        if (!depthReady) {
            jets = 0;
            JETS.clear();
        }
        if (visibleParticles + jets > 0) {
            FloatBuffer staging = PyroGpuCache.acquireInstanceStaging(visibleParticles + jets);
            JETS.pack(staging, camPos, pt);
            packBucket(staging, pool, SMOKE_IDX, smokeCount, pt, anchorOffX, anchorOffY, anchorOffZ);
            packBucket(staging, pool, CONFETTI_IDX, confettiCount, pt, anchorOffX, anchorOffY, anchorOffZ);
            packBucket(staging, pool, FLAME_IDX, flameCount, pt, anchorOffX, anchorOffY, anchorOffZ);
            packBucket(staging, pool, GLOW_IDX, glowCount, pt, anchorOffX, anchorOffY, anchorOffZ);
            PyroGpuCache.uploadInstances(staging, visibleParticles + jets);
        }

        float timeSec = (float) ((System.nanoTime() - START_NANOS) * 1e-9);
        int prevTex0 = RenderSystem.getShaderTexture(0);
        int prevTex1 = RenderSystem.getShaderTexture(1);
        int prevTex2 = RenderSystem.getShaderTexture(2);
        var prevShader = RenderSystem.getShader();

        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        VertexBuffer.unbind();
        try {
            if (jets > 0) {
                RenderSystem.disableDepthTest();
                try {
                    if (JETS.lights() > 0) drawJets(mc, PyroShaders.firelight(), false, 0, JETS.lights());
                    if (JETS.volumes() > 0) drawJets(mc, PyroShaders.volume(), true, JETS.lights(), JETS.volumes());
                } finally {
                    RenderSystem.enableDepthTest();
                    JETS.clear();
                }
            }
            int offset = jets;
            if (smokeCount > 0) {
                drawBillboardPass(mc, PyroShaders.smoke(), PyroGpuCache.TEX_VAPOR, true, depthReady, false,
                        1.0f, timeSec, rightX, rightY, rightZ, upX, upY, upZ, offset, smokeCount);
                offset += smokeCount;
            }
            if (confettiCount > 0) {
                drawConfetti(mc, PyroShaders.confetti(), timeSec, offset, confettiCount);
                offset += confettiCount;
            }
            if (flameCount > 0) {
                drawBillboardPass(mc, PyroShaders.flame(), PyroGpuCache.TEX_FLAME, true, depthReady, true,
                        1.0f, timeSec, rightX, rightY, rightZ, upX, upY, upZ, offset, flameCount);
                offset += flameCount;
            }
            if (trailVerts > 0) {
                drawTrailsPass(mc, PyroShaders.trail(), trailVerts);
            }
            if (glowCount > 0) {
                drawBillboardPass(mc, PyroShaders.glow(), PyroGpuCache.TEX_GLOW, false, false, true,
                        0.76f, timeSec, rightX, rightY, rightZ, upX, upY, upZ, offset, glowCount);
            }
        } finally {
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
            GlStateManager._glBindVertexArray(0);
            VertexBuffer.unbind();
            restoreTextureUnit(GL13.GL_TEXTURE2, 2, prevTex2);
            restoreTextureUnit(GL13.GL_TEXTURE1, 1, prevTex1);
            restoreTextureUnit(GL13.GL_TEXTURE0, 0, prevTex0);
            GlStateManager._activeTexture(GL13.GL_TEXTURE0);
            RenderSystem.setShader(() -> prevShader);
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
    }

    private static void packBucket(FloatBuffer dst, PyroPool pool, int[] indices, int count, float pt,
                                   float offX, float offY, float offZ) {
        float[] col = COLOR_SCRATCH;
        for (int k = 0; k < count; k++) {
            int i = indices[k];
            ParticleLayer kind = ParticleLayer.VALUES[pool.layer[i]];
            float t = Math.clamp((pool.age[i] + pt) / pool.maxAge[i], 0f, 1f);
            float rx = pool.prevX[i] + (pool.px[i] - pool.prevX[i]) * pt + offX;
            float ry = pool.prevY[i] + (pool.py[i] - pool.prevY[i]) * pt + offY;
            float rz = pool.prevZ[i] + (pool.pz[i] - pool.prevZ[i]) * pt + offZ;
            boolean settled = pool.settled[i] != 0;
            float sz = settled ? pool.size[i] : pool.size[i] * kind.sampleSize(t);
            if (!settled) ParticleLayer.sampleColor(kind.colorLut, t, col);

            dst.put(rx).put(ry).put(rz).put(sz);
            if (kind.pass == ParticleLayer.Pass.CONFETTI) {
                float pitch = pool.prevRotX[i] + (pool.rotX[i] - pool.prevRotX[i]) * pt;
                float yaw = pool.prevRotY[i] + (pool.rotY[i] - pool.prevRotY[i]) * pt;
                float roll = pool.prevRotZ[i] + (pool.rotZ[i] - pool.prevRotZ[i]) * pt;
                float wave = pool.waveAmp[i];
                float alpha = pool.a[i];
                if (settled) {
                    float fadeTicks = Math.min(30f, pool.maxAge[i] * .25f);
                    float u = Math.clamp((pool.maxAge[i] - pool.age[i] - pt) / fadeTicks, 0f, 1f);
                    alpha *= u * u * (3f - 2f * u);
                } else {
                    float u = Math.min(1f, (pool.age[i] + pt) * .125f);
                    wave *= u * u * (3f - 2f * u);
                    alpha *= col[3];
                }
                dst.put(pitch).put(yaw).put(roll).put(pool.aspect[i]);
                dst.put(pool.r[i]).put(pool.g[i]).put(pool.b[i]).put(alpha);
                dst.put(t).put(pool.seed[i]).put(wave).put(pool.twist[i]);
                continue;
            }
            if (kind.stretched) {
                dst.put(pool.vx[i]).put(pool.vy[i]).put(pool.vz[i]).put(kind.lengthScale);
            } else {
                dst.put(pool.cosRot[i]).put(pool.sinRot[i]).put(kind.softDepthFactor).put(0f);
            }
            float alpha = pool.a[i] * col[3];
            if (kind == ParticleLayer.SPARK_FLECK) {
                double phase = (pool.age[i] + pt) * (1.1 + pool.seed[i]) + pool.seed[i] * 31;
                alpha *= (float) (.82 + .18 * Math.sin(phase));
            }
            var owner = pool.smokeOwner[i];
            if (owner != null) {
                float trim = kind == ParticleLayer.JET_LIGHT ? .64f : .83f;
                alpha *= (1 - trim * owner.volumeMix) * Math.min(1, owner.strength);
            }
            dst.put(pool.r[i] * col[0]).put(pool.g[i] * col[1]).put(pool.b[i] * col[2]).put(alpha);
            dst.put(t).put(pool.seed[i]).put(kind.shaderParam0).put(kind.shaderParam1);
        }
    }

    private static void drawJets(Minecraft mc, PyroShaders.Program program, boolean smoke, int offset, int count) {
        if (smoke) {
            PyroShaders.enableAlphaBlend();
            RenderSystem.setShaderTexture(1, PyroGpuCache.volumeNoiseTexture());
        } else {
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE_MINUS_DST_COLOR,
                    GlStateManager.DestFactor.ONE, GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
        }
        RenderSystem.setShaderTexture(0, PyroGpuCache.depthTexture());
        program.depthViewport.set(DEPTH_VIEWPORT[0], DEPTH_VIEWPORT[1], DEPTH_VIEWPORT[2], DEPTH_VIEWPORT[3]);
        drawInstances(mc, program, offset, count, PyroGpuCache.billboardVao(), 4);
    }

    private static void drawConfetti(Minecraft mc, PyroShaders.Program program, float timeSec, int offset, int count) {
        PyroShaders.enableAlphaBlend();
        program.timeSec.set(timeSec);
        program.ambientLight.set(1f - .32f * Math.clamp(mc.level.getSkyDarken() / 11f, 0f, 1f));
        drawInstances(mc, program, offset, count, PyroGpuCache.ribbonVao(), PyroGpuCache.RIBBON_VERTS);
    }

    private static void drawBillboardPass(Minecraft mc, PyroShaders.Program prog,
                                          net.minecraft.resources.ResourceLocation mainTex,
                                          boolean useNoise, boolean useDepth, boolean additive,
                                          float quadBound, float timeSec,
                                          float rightX, float rightY, float rightZ,
                                          float upX, float upY, float upZ,
                                          int baseInstance, int count) {
        if (additive) {
            PyroShaders.enableAdditiveBlend();
        } else {
            PyroShaders.enableAlphaBlend();
        }
        RenderSystem.setShaderTexture(0, PyroGpuCache.textureId(mainTex));
        if (useNoise) {
            RenderSystem.setShaderTexture(1, PyroGpuCache.noiseTexture());
        }
        if (useDepth) {
            RenderSystem.setShaderTexture(2, PyroGpuCache.depthTexture());
        } else if (useNoise) {
            RenderSystem.setShaderTexture(2, PyroGpuCache.noiseTexture());
        }
        if (prog.cameraRight != null) prog.cameraRight.set(rightX, rightY, rightZ);
        if (prog.cameraUp != null) prog.cameraUp.set(upX, upY, upZ);
        if (prog.quadBounds != null) prog.quadBounds.set(quadBound, quadBound);
        if (prog.timeSec != null) prog.timeSec.set(timeSec);
        if (prog.depthViewport != null) {
            if (useDepth) {
                prog.depthViewport.set(DEPTH_VIEWPORT[0], DEPTH_VIEWPORT[1], DEPTH_VIEWPORT[2], DEPTH_VIEWPORT[3]);
            } else {
                prog.depthViewport.set(0f, 0f, 0f, 0f);
            }
        }
        drawInstances(mc, prog, baseInstance, count, PyroGpuCache.billboardVao(), 4);
    }

    private static void drawInstances(Minecraft mc, PyroShaders.Program program, int baseInstance, int count,
                                      int vao, int vertices) {
        var shader = program.shader;
        RenderSystem.setShader(program);
        shader.setDefaultUniforms(VertexFormat.Mode.TRIANGLE_STRIP, VIEW_MATRIX, PROJ_MATRIX, mc.getWindow());
        shader.apply();
        try {
            GlStateManager._glBindVertexArray(vao);
            long baseBytes = (long) baseInstance * PyroGpuCache.INSTANCE_STRIDE;
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, PyroGpuCache.instanceVboId());
            GL20.glVertexAttribPointer(1, 4, GL11.GL_FLOAT, false, PyroGpuCache.INSTANCE_STRIDE, baseBytes);
            GL20.glVertexAttribPointer(2, 4, GL11.GL_FLOAT, false, PyroGpuCache.INSTANCE_STRIDE, baseBytes + 16L);
            GL20.glVertexAttribPointer(3, 4, GL11.GL_FLOAT, false, PyroGpuCache.INSTANCE_STRIDE, baseBytes + 32L);
            GL20.glVertexAttribPointer(4, 4, GL11.GL_FLOAT, false, PyroGpuCache.INSTANCE_STRIDE, baseBytes + 48L);
            GL31.glDrawArraysInstanced(GL11.GL_TRIANGLE_STRIP, 0, vertices, count);
        } finally {
            shader.clear();
        }
    }

    private static void drawTrailsPass(Minecraft mc, PyroShaders.Program prog, int vertexCount) {
        PyroShaders.enableAdditiveBlend();
        var shader = prog.shader;
        RenderSystem.setShaderTexture(0, PyroGpuCache.textureId(PyroGpuCache.TEX_AFTERGLOW));
        RenderSystem.setShader(prog);
        shader.setDefaultUniforms(VertexFormat.Mode.TRIANGLE_STRIP, VIEW_MATRIX, PROJ_MATRIX, mc.getWindow());
        shader.apply();
        try {
            GlStateManager._glBindVertexArray(PyroGpuCache.trailVao());
            GL11.glDrawArrays(GL11.GL_TRIANGLE_STRIP, 0, vertexCount);
        } finally {
            shader.clear();
        }
    }

    private static int buildTrailBuffer(PyroPool pool, float pt, float offX, float offY, float offZ) {
        int tc = pool.trailCount;
        if (tc == 0) return 0;

        int maxVerts = tc * (PyroPool.MAX_TRAIL_POINTS * 2 + 4);
        FloatBuffer dst = PyroGpuCache.acquireTrailStaging(maxVerts);
        float now = pool.simTick + pt;
        int totalVerts = 0;
        float lastX = 0f, lastY = 0f, lastZ = 0f, lastU = 0f, lastV = 0f, lastR = 0f, lastG = 0f, lastB = 0f, lastA = 0f;
        float[] segCol = COLOR_SCRATCH;
        float[] lifeCol = LIFE_COLOR_SCRATCH;

        for (int t = 0; t < tc; t++) {
            int len = pool.trailLen[t];
            int parent = pool.trailParent[t];
            if (len < 1 || (len == 1 && parent < 0)) continue;

            int base = t * PyroPool.MAX_TRAIL_POINTS;
            int head = pool.trailHead[t];
            float life = pool.trailLife[t];
            int pts = 0;

            for (int k = 0; k < len; k++) {
                int idx = (head - len + 1 + k + PyroPool.MAX_TRAIL_POINTS) % PyroPool.MAX_TRAIL_POINTS;
                float ageVal = now - pool.trailBorn[base + idx];
                if (ageVal > life) continue;
                TRAIL_PX[pts] = pool.trailX[base + idx] + offX;
                TRAIL_PY[pts] = pool.trailY[base + idx] + offY;
                TRAIL_PZ[pts] = pool.trailZ[base + idx] + offZ;
                TRAIL_AGE[pts] = Math.clamp(ageVal / life, 0f, 1f);
                pts++;
            }

            float parentLifeFrac = 1f;
            if (parent >= 0) {
                float hx = pool.prevX[parent] + (pool.px[parent] - pool.prevX[parent]) * pt + offX;
                float hy = pool.prevY[parent] + (pool.py[parent] - pool.prevY[parent]) * pt + offY;
                float hz = pool.prevZ[parent] + (pool.pz[parent] - pool.prevZ[parent]) * pt + offZ;
                if (pts == 0 || distSq(hx, hy, hz, TRAIL_PX[pts - 1], TRAIL_PY[pts - 1], TRAIL_PZ[pts - 1]) > 1e-5f) {
                    TRAIL_PX[pts] = hx;
                    TRAIL_PY[pts] = hy;
                    TRAIL_PZ[pts] = hz;
                    TRAIL_AGE[pts] = 0f;
                    pts++;
                }
                parentLifeFrac = Math.clamp((pool.age[parent] + pt) / pool.maxAge[parent], 0f, 1f);
            }

            if (pts < 2) continue;

            float mx = (TRAIL_PX[0] + TRAIL_PX[pts - 1]) * 0.5f;
            float my = (TRAIL_PY[0] + TRAIL_PY[pts - 1]) * 0.5f;
            float mz = (TRAIL_PZ[0] + TRAIL_PZ[pts - 1]) * 0.5f;
            float spanX = TRAIL_PX[pts - 1] - TRAIL_PX[0];
            float spanY = TRAIL_PY[pts - 1] - TRAIL_PY[0];
            float spanZ = TRAIL_PZ[pts - 1] - TRAIL_PZ[0];
            float bound = (float) Math.sqrt(spanX * spanX + spanY * spanY + spanZ * spanZ) * 0.65f + 0.5f;
            if (!FRUSTUM.testSphere(mx, my, mz, bound)) continue;

            ParticleLayer.sampleColor(ParticleLayer.TRAIL_LIFE_COLOR_LUT, parentLifeFrac, lifeCol);
            float baseR = pool.trailR[t] * lifeCol[0];
            float baseG = pool.trailG[t] * lifeCol[1];
            float baseB = pool.trailB[t] * lifeCol[2];
            float baseA = pool.trailA[t] * lifeCol[3];
            float baseW = pool.trailWidth[t] * 0.62f;
            float invSegs = 1f / (pts - 1);

            for (int p = 0; p < pts; p++) {
                float px0 = TRAIL_PX[p], py0 = TRAIL_PY[p], pz0 = TRAIL_PZ[p];
                float tx, ty, tz;
                if (p == 0) {
                    tx = TRAIL_PX[1] - px0;
                    ty = TRAIL_PY[1] - py0;
                    tz = TRAIL_PZ[1] - pz0;
                } else if (p == pts - 1) {
                    tx = px0 - TRAIL_PX[p - 1];
                    ty = py0 - TRAIL_PY[p - 1];
                    tz = pz0 - TRAIL_PZ[p - 1];
                } else {
                    tx = TRAIL_PX[p + 1] - TRAIL_PX[p - 1];
                    ty = TRAIL_PY[p + 1] - TRAIL_PY[p - 1];
                    tz = TRAIL_PZ[p + 1] - TRAIL_PZ[p - 1];
                }
                float sx = ty * (-pz0) - tz * (-py0);
                float sy = tz * (-px0) - tx * (-pz0);
                float sz = tx * (-py0) - ty * (-px0);
                float sl = (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
                if (sl > 1e-5f) {
                    sx /= sl;
                    sy /= sl;
                    sz /= sl;
                } else {
                    sx = 1f;
                    sy = 0f;
                    sz = 0f;
                }

                float u = p * invSegs;
                float ageFade = 1f - TRAIL_AGE[p];
                float halfW = baseW * ParticleLayer.sampleScalar(ParticleLayer.TRAIL_WIDTH_LUT, u);
                ParticleLayer.sampleColor(ParticleLayer.TRAIL_COLOR_LUT, u, segCol);
                float cr = baseR * segCol[0];
                float cg = baseG * segCol[1];
                float cb = baseB * segCol[2];
                float ca = baseA * segCol[3] * ageFade;

                float lx = px0 - sx * halfW;
                float ly = py0 - sy * halfW;
                float lz = pz0 - sz * halfW;
                float rx = px0 + sx * halfW;
                float ry = py0 + sy * halfW;
                float rz = pz0 + sz * halfW;

                if (p == 0 && totalVerts > 0) {
                    dst.put(lastX).put(lastY).put(lastZ).put(lastU).put(lastV).put(lastR).put(lastG).put(lastB).put(lastA);
                    dst.put(lx).put(ly).put(lz).put(u).put(0f).put(cr).put(cg).put(cb).put(ca);
                    totalVerts += 2;
                }
                dst.put(lx).put(ly).put(lz).put(u).put(0f).put(cr).put(cg).put(cb).put(ca);
                dst.put(rx).put(ry).put(rz).put(u).put(1f).put(cr).put(cg).put(cb).put(ca);
                totalVerts += 2;

                lastX = rx;
                lastY = ry;
                lastZ = rz;
                lastU = u;
                lastV = 1f;
                lastR = cr;
                lastG = cg;
                lastB = cb;
                lastA = ca;
            }
        }

        if (totalVerts > 0) {
            PyroGpuCache.uploadTrailVertices(dst, totalVerts);
        }
        return totalVerts;
    }

    private static void sortBackToFront(int[] indices, float[] distances, int count, int[] order) {
        int top = 0;
        int lo = 0;
        int hi = count - 1;
        while (true) {
            while (hi - lo > 16) {
                int mid = (lo + hi) >>> 1;
                if (comesBefore(distances[mid], order[indices[mid]], distances[lo], order[indices[lo]])) {
                    swap(indices, distances, lo, mid);
                }
                if (comesBefore(distances[hi], order[indices[hi]], distances[lo], order[indices[lo]])) {
                    swap(indices, distances, lo, hi);
                }
                if (comesBefore(distances[hi], order[indices[hi]], distances[mid], order[indices[mid]])) {
                    swap(indices, distances, mid, hi);
                }
                float pDist = distances[mid];
                int pOrd = order[indices[mid]];
                int i = lo;
                int j = hi;
                while (i <= j) {
                    while (comesBefore(distances[i], order[indices[i]], pDist, pOrd)) i++;
                    while (comesBefore(pDist, pOrd, distances[j], order[indices[j]])) j--;
                    if (i <= j) {
                        swap(indices, distances, i, j);
                        i++;
                        j--;
                    }
                }
                if (j - lo > hi - i) {
                    if (lo < j) {
                        SORT_STACK[top++] = lo;
                        SORT_STACK[top++] = j;
                    }
                    lo = i;
                } else {
                    if (i < hi) {
                        SORT_STACK[top++] = i;
                        SORT_STACK[top++] = hi;
                    }
                    hi = j;
                }
            }
            for (int i = lo + 1; i <= hi; i++) {
                int idx = indices[i];
                float dist = distances[i];
                int ord = order[idx];
                int j = i - 1;
                while (j >= lo && comesBefore(dist, ord, distances[j], order[indices[j]])) {
                    indices[j + 1] = indices[j];
                    distances[j + 1] = distances[j];
                    j--;
                }
                indices[j + 1] = idx;
                distances[j + 1] = dist;
            }
            if (top == 0) break;
            hi = SORT_STACK[--top];
            lo = SORT_STACK[--top];
        }
    }

    private static boolean comesBefore(float distA, int ordA, float distB, int ordB) {
        return distA != distB ? distA > distB : ordA < ordB;
    }

    private static void swap(int[] indices, float[] distances, int a, int b) {
        int ti = indices[a];
        indices[a] = indices[b];
        indices[b] = ti;
        float td = distances[a];
        distances[a] = distances[b];
        distances[b] = td;
    }

    private static float distSq(float x0, float y0, float z0, float x1, float y1, float z1) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float dz = z1 - z0;
        return dx * dx + dy * dy + dz * dz;
    }

    private static void restoreTextureUnit(int glUnit, int slot, int previousTex) {
        RenderSystem.setShaderTexture(slot, previousTex);
        GlStateManager._activeTexture(glUnit);
        GlStateManager._bindTexture(previousTex);
    }
}

package dev.cloudfl4re.monopyro.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import dev.cloudfl4re.monopyro.MonoPyro;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;
import org.lwjgl.system.MemoryUtil;

final class PyroGpuCache {
    static final int INSTANCE_FLOATS = 16;
    static final int INSTANCE_STRIDE = INSTANCE_FLOATS * Float.BYTES;
    static final int RIBBON_SEGMENTS = 8;
    static final int RIBBON_VERTS = (RIBBON_SEGMENTS + 1) * 2;
    static final int TRAIL_FLOATS = 9;
    static final int TRAIL_STRIDE = TRAIL_FLOATS * Float.BYTES;

    static final ResourceLocation TEX_VAPOR = MonoPyro.id("textures/fx/vapor.png");
    static final ResourceLocation TEX_FLAME = MonoPyro.id("textures/fx/flame.png");
    static final ResourceLocation TEX_GLOW = MonoPyro.id("textures/fx/glow.png");
    static final ResourceLocation TEX_AFTERGLOW = MonoPyro.id("textures/fx/afterglow.png");

    private static final int NOISE_SIZE = 128;
    private static final int INITIAL_INSTANCES = 4096;
    private static final int INITIAL_TRAIL_VERTS = 16384;
    private static final int[] VIEWPORT_BUF = new int[4];

    private static int billboardVao = -1;
    private static int quadVbo = -1;
    private static int ribbonVao = -1;
    private static int ribbonVbo = -1;
    private static int instanceVbo = -1;
    private static int instanceGpuBytes;
    private static FloatBuffer instanceStaging;
    private static int instanceCapacity;

    private static int trailVao = -1;
    private static int trailVbo = -1;
    private static int trailGpuBytes;
    private static FloatBuffer trailStaging;
    private static int trailVertCapacity;

    private static int noiseTex = -1;
    private static int volumeNoiseTex = -1;
    private static boolean texturesWarmed;

    private static int depthCopyTex = -1;
    private static int depthCopyW;
    private static int depthCopyH;
    private static int depthCopyFbo = -1;
    private static int depthCopyInternalFormat = GL14.GL_DEPTH_COMPONENT24;
    private static int depthCopyPixelType = GL11.GL_UNSIGNED_INT;
    private static int depthCopyAllocatedFormat;
    private static boolean depthCopyFailed;
    private static boolean depthCopyVerified;

    private PyroGpuCache() {}

    static void prewarm() {
        if (!RenderSystem.isOnRenderThread()) {
            RenderSystem.recordRenderCall(PyroGpuCache::prewarm);
            return;
        }
        ensureBillboardVao();
        ensureRibbonVao();
        ensureTrailVao();
        ensureNoiseTexture();
        acquireInstanceStaging(INITIAL_INSTANCES);
        acquireTrailStaging(INITIAL_TRAIL_VERTS);
        if (!texturesWarmed) {
            var manager = Minecraft.getInstance().getTextureManager();
            manager.getTexture(TEX_VAPOR);
            manager.getTexture(TEX_FLAME);
            manager.getTexture(TEX_GLOW);
            manager.getTexture(TEX_AFTERGLOW);
            texturesWarmed = true;
        }
    }

    static int textureId(ResourceLocation location) {
        return Minecraft.getInstance().getTextureManager().getTexture(location).getId();
    }

    static int noiseTexture() {
        ensureNoiseTexture();
        return noiseTex;
    }

    static int volumeNoiseTexture() {
        ensureNoiseTexture();
        return volumeNoiseTex;
    }

    static int depthTexture() {
        return depthCopyTex;
    }

    static int billboardVao() {
        ensureBillboardVao();
        return billboardVao;
    }

    static int ribbonVao() {
        ensureRibbonVao();
        return ribbonVao;
    }

    static int instanceVboId() {
        ensureBillboardVao();
        return instanceVbo;
    }

    static int trailVao() {
        ensureTrailVao();
        return trailVao;
    }

    static FloatBuffer acquireInstanceStaging(int count) {
        if (instanceStaging == null || count > instanceCapacity) {
            int next = Math.max(INITIAL_INSTANCES, instanceCapacity == 0 ? INITIAL_INSTANCES : instanceCapacity);
            while (next < count) next <<= 1;
            FloatBuffer grown = MemoryUtil.memAllocFloat(next * INSTANCE_FLOATS);
            if (instanceStaging != null) MemoryUtil.memFree(instanceStaging);
            instanceStaging = grown;
            instanceCapacity = next;
        }
        instanceStaging.clear();
        return instanceStaging;
    }

    static void uploadInstances(FloatBuffer data, int count) {
        if (count <= 0) return;
        ensureBillboardVao();
        int bytes = count * INSTANCE_STRIDE;
        data.position(0).limit(count * INSTANCE_FLOATS);
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, instanceVbo);
        if (bytes > instanceGpuBytes) {
            int alloc = Math.max(bytes, INITIAL_INSTANCES * INSTANCE_STRIDE);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, alloc, GL15.GL_STREAM_DRAW);
            instanceGpuBytes = alloc;
        } else {
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, instanceGpuBytes, GL15.GL_STREAM_DRAW);
        }
        GL15.glBufferSubData(GL15.GL_ARRAY_BUFFER, 0L, data);
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
    }

    static FloatBuffer acquireTrailStaging(int vertices) {
        if (trailStaging == null || vertices > trailVertCapacity) {
            int next = Math.max(INITIAL_TRAIL_VERTS, trailVertCapacity == 0 ? INITIAL_TRAIL_VERTS : trailVertCapacity);
            while (next < vertices) next <<= 1;
            FloatBuffer grown = MemoryUtil.memAllocFloat(next * TRAIL_FLOATS);
            if (trailStaging != null) MemoryUtil.memFree(trailStaging);
            trailStaging = grown;
            trailVertCapacity = next;
        }
        trailStaging.clear();
        return trailStaging;
    }

    static void uploadTrailVertices(FloatBuffer data, int vertices) {
        if (vertices <= 0) return;
        ensureTrailVao();
        int bytes = vertices * TRAIL_STRIDE;
        data.position(0).limit(vertices * TRAIL_FLOATS);
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, trailVbo);
        if (bytes > trailGpuBytes) {
            int alloc = Math.max(bytes, INITIAL_TRAIL_VERTS * TRAIL_STRIDE);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, alloc, GL15.GL_STREAM_DRAW);
            trailGpuBytes = alloc;
        } else {
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, trailGpuBytes, GL15.GL_STREAM_DRAW);
        }
        GL15.glBufferSubData(GL15.GL_ARRAY_BUFFER, 0L, data);
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
    }

    static boolean prepareSceneDepth(float[] outViewport) {
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, VIEWPORT_BUF);
        int vpX = VIEWPORT_BUF[0];
        int vpY = VIEWPORT_BUF[1];
        int vpW = VIEWPORT_BUF[2];
        int vpH = VIEWPORT_BUF[3];
        if (vpW <= 0 || vpH <= 0) return false;

        int drawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        if (drawFbo != depthCopyFbo) {
            depthCopyFbo = drawFbo;
            depthCopyFailed = false;
            depthCopyVerified = false;
        }
        if (depthCopyFailed) return false;

        int prevReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        if (prevReadFbo != drawFbo) {
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, drawFbo);
        }

        if (!depthCopyVerified) {
            if (GL11.glGetInteger(GL13.GL_SAMPLE_BUFFERS) != 0) {
                if (prevReadFbo != drawFbo) GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevReadFbo);
                depthCopyFailed = true;
                return false;
            }
            int internalFmt = GL14.GL_DEPTH_COMPONENT24;
            int pixelType = GL11.GL_UNSIGNED_INT;
            if (drawFbo != 0) {
                int attachType = GL30.glGetFramebufferAttachmentParameteri(
                        GL30.GL_READ_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT,
                        GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE);
                if (attachType == GL11.GL_NONE) {
                    if (prevReadFbo != drawFbo) GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevReadFbo);
                    depthCopyFailed = true;
                    return false;
                }
                int srcFmt = 0;
                int objName = GL30.glGetFramebufferAttachmentParameteri(
                        GL30.GL_READ_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT,
                        GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME);
                if (attachType == GL11.GL_TEXTURE && objName > 0) {
                    int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, objName);
                    srcFmt = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_INTERNAL_FORMAT);
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);
                } else if (attachType == GL30.GL_RENDERBUFFER && objName > 0) {
                    int prevRb = GL11.glGetInteger(GL30.GL_RENDERBUFFER_BINDING);
                    GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, objName);
                    srcFmt = GL30.glGetRenderbufferParameteri(GL30.GL_RENDERBUFFER, GL30.GL_RENDERBUFFER_INTERNAL_FORMAT);
                    GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, prevRb);
                }
                if (srcFmt == GL30.GL_DEPTH_COMPONENT32F || srcFmt == GL30.GL_DEPTH32F_STENCIL8) {
                    internalFmt = GL30.GL_DEPTH_COMPONENT32F;
                    pixelType = GL11.GL_FLOAT;
                } else if (srcFmt == GL14.GL_DEPTH_COMPONENT16) {
                    internalFmt = GL14.GL_DEPTH_COMPONENT16;
                    pixelType = GL11.GL_UNSIGNED_SHORT;
                }
            }
            depthCopyInternalFormat = internalFmt;
            depthCopyPixelType = pixelType;
        }

        if (depthCopyTex == -1) {
            depthCopyTex = TextureUtil.generateTextureId();
        }
        int prevActiveTex = GlStateManager._getActiveTexture();
        GlStateManager._activeTexture(GL13.GL_TEXTURE2);
        int prevBoundTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GlStateManager._bindTexture(depthCopyTex);
        if (depthCopyW != vpW || depthCopyH != vpH || depthCopyAllocatedFormat != depthCopyInternalFormat) {
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_BASE_LEVEL, 0);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_MODE, GL11.GL_NONE);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, depthCopyInternalFormat, vpW, vpH, 0,
                    GL11.GL_DEPTH_COMPONENT, depthCopyPixelType, (ByteBuffer) null);
            depthCopyW = vpW;
            depthCopyH = vpH;
            depthCopyAllocatedFormat = depthCopyInternalFormat;
            depthCopyVerified = false;
        }

        boolean failed = false;
        if (!depthCopyVerified) {
            while (GL11.glGetError() != GL11.GL_NO_ERROR) {}
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, vpX, vpY, vpW, vpH);
            if (GL11.glGetError() != GL11.GL_NO_ERROR) {
                failed = true;
            } else {
                depthCopyVerified = true;
            }
        } else {
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, vpX, vpY, vpW, vpH);
        }

        GlStateManager._bindTexture(prevBoundTex);
        GlStateManager._activeTexture(prevActiveTex);
        if (prevReadFbo != drawFbo) {
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevReadFbo);
        }
        if (failed) {
            releaseDepthCopy();
            depthCopyFailed = true;
            return false;
        }
        outViewport[0] = vpX;
        outViewport[1] = vpY;
        outViewport[2] = 1.0f / vpW;
        outViewport[3] = 1.0f / vpH;
        return true;
    }

    static void clear() {
        if (RenderSystem.isOnRenderThread()) {
            releaseResources();
        } else {
            RenderSystem.recordRenderCall(PyroGpuCache::releaseResources);
        }
    }

    static void invalidateTextures() {
        texturesWarmed = false;
    }

    private static void ensureBillboardVao() {
        if (billboardVao != -1) return;
        VertexBuffer.unbind();
        billboardVao = GL30.glGenVertexArrays();
        quadVbo = GL15.glGenBuffers();
        instanceVbo = GL15.glGenBuffers();
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, instanceVbo);
        instanceGpuBytes = INITIAL_INSTANCES * INSTANCE_STRIDE;
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, instanceGpuBytes, GL15.GL_STREAM_DRAW);
        initStrip(billboardVao, quadVbo, 1);
    }

    private static void ensureRibbonVao() {
        if (ribbonVao != -1) return;
        ensureBillboardVao();
        VertexBuffer.unbind();
        ribbonVao = GL30.glGenVertexArrays();
        ribbonVbo = GL15.glGenBuffers();
        initStrip(ribbonVao, ribbonVbo, RIBBON_SEGMENTS);
    }

    private static void initStrip(int vao, int vbo, int segments) {
        FloatBuffer strip = MemoryUtil.memAllocFloat((segments + 1) * 4);
        try {
            for (int row = 0; row <= segments; row++) {
                float y = 2f * row / segments - 1f;
                strip.put(-1f).put(y).put(1f).put(y);
            }
            strip.flip();

            GlStateManager._glBindVertexArray(vao);
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, strip, GL15.GL_STATIC_DRAW);
            GL20.glEnableVertexAttribArray(0);
            GL20.glVertexAttribPointer(0, 2, GL11.GL_FLOAT, false, 8, 0L);
            GL33.glVertexAttribDivisor(0, 0);

            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, instanceVbo);
            for (int attr = 1; attr <= 4; attr++) {
                GL20.glEnableVertexAttribArray(attr);
                GL20.glVertexAttribPointer(attr, 4, GL11.GL_FLOAT, false, INSTANCE_STRIDE, (long) (attr - 1) * 16L);
                GL33.glVertexAttribDivisor(attr, 1);
            }
        } finally {
            MemoryUtil.memFree(strip);
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
            GlStateManager._glBindVertexArray(0);
        }
    }

    private static void ensureTrailVao() {
        if (trailVao != -1) return;
        VertexBuffer.unbind();
        trailVao = GL30.glGenVertexArrays();
        trailVbo = GL15.glGenBuffers();

        GlStateManager._glBindVertexArray(trailVao);
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, trailVbo);
        trailGpuBytes = INITIAL_TRAIL_VERTS * TRAIL_STRIDE;
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, trailGpuBytes, GL15.GL_STREAM_DRAW);
        GL20.glEnableVertexAttribArray(0);
        GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, TRAIL_STRIDE, 0L);
        GL20.glEnableVertexAttribArray(1);
        GL20.glVertexAttribPointer(1, 2, GL11.GL_FLOAT, false, TRAIL_STRIDE, 12L);
        GL20.glEnableVertexAttribArray(2);
        GL20.glVertexAttribPointer(2, 4, GL11.GL_FLOAT, false, TRAIL_STRIDE, 20L);
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
        GlStateManager._glBindVertexArray(0);
    }

    private static void ensureNoiseTexture() {
        if (noiseTex != -1) return;
        ByteBuffer pixels = MemoryUtil.memAlloc(NOISE_SIZE * NOISE_SIZE * 4);
        try {
            for (int y = 0; y < NOISE_SIZE; y++) {
                float v = y / (float) NOISE_SIZE;
                for (int x = 0; x < NOISE_SIZE; x++) {
                    float u = x / (float) NOISE_SIZE;
                    float cloud = tileFbm(u, v, 4, 17);
                    float flowX = tileFbm(u, v, 4, 53);
                    float flowY = tileFbm(u, v, 4, 97);
                    float detail = tileFbm(u, v, 8, 131);
                    pixels.put((byte) Math.clamp(Math.round(cloud * 255f), 0, 255));
                    pixels.put((byte) Math.clamp(Math.round(flowX * 255f), 0, 255));
                    pixels.put((byte) Math.clamp(Math.round(flowY * 255f), 0, 255));
                    pixels.put((byte) Math.clamp(Math.round(detail * 255f), 0, 255));
                }
            }
            pixels.flip();

            noiseTex = uploadNoise(pixels);
            pixels.clear();
            for (int y = 0; y < NOISE_SIZE; y++) {
                for (int x = 0; x < NOISE_SIZE; x++) {
                    for (int slice = 0; slice < 2; slice++) {
                        int u = (x + 37 * slice) % NOISE_SIZE;
                        int v = (y + 17 * slice) % NOISE_SIZE;
                        pixels.put((byte) (hash01(u, v, 227) * 255));
                        pixels.put((byte) (hash01(u, v, 401) * 255));
                    }
                }
            }
            volumeNoiseTex = uploadNoise(pixels.flip());
        } finally {
            MemoryUtil.memFree(pixels);
        }
    }

    private static int uploadNoise(ByteBuffer pixels) {
        int texture = TextureUtil.generateTextureId();
        int prevActive = GlStateManager._getActiveTexture();
        GlStateManager._activeTexture(GL13.GL_TEXTURE1);
        int prevBound = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int rowLength = GL11.glGetInteger(GL11.GL_UNPACK_ROW_LENGTH);
        int skipRows = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_ROWS);
        int skipPixels = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_PIXELS);
        int alignment = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);
        try {
            GlStateManager._bindTexture(texture);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_BASE_LEVEL, 0);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, NOISE_SIZE, NOISE_SIZE, 0,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
            return texture;
        } finally {
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, rowLength);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, skipRows);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, skipPixels);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, alignment);
            GlStateManager._bindTexture(prevBound);
            GlStateManager._activeTexture(prevActive);
        }
    }

    private static float tileFbm(float u, float v, int baseFreq, int seed) {
        float sum = 0f;
        float amp = 0.55f;
        float norm = 0f;
        int freq = baseFreq;
        for (int oct = 0; oct < 3; oct++) {
            sum += tileValueNoise(u * freq, v * freq, freq, seed + oct * 37) * amp;
            norm += amp;
            amp *= 0.48f;
            freq <<= 1;
        }
        return sum / norm;
    }

    private static float tileValueNoise(float x, float y, int period, int seed) {
        int xi = (int) Math.floor(x);
        int yi = (int) Math.floor(y);
        float fx = x - xi;
        float fy = y - yi;
        float sx = fx * fx * (3f - 2f * fx);
        float sy = fy * fy * (3f - 2f * fy);
        int x0 = Math.floorMod(xi, period);
        int x1 = (x0 + 1) % period;
        int y0 = Math.floorMod(yi, period);
        int y1 = (y0 + 1) % period;
        float v00 = hash01(x0, y0, seed);
        float v10 = hash01(x1, y0, seed);
        float v01 = hash01(x0, y1, seed);
        float v11 = hash01(x1, y1, seed);
        float a = v00 + (v10 - v00) * sx;
        float b = v01 + (v11 - v01) * sx;
        return a + (b - a) * sy;
    }

    private static float hash01(int x, int y, int seed) {
        int h = x * 374761393 + y * 668265263 + seed * 1442695041;
        h = (h ^ (h >>> 13)) * 1274126177;
        h ^= h >>> 16;
        return (h & 0x00ffffff) / 16777215f;
    }

    private static void releaseResources() {
        VertexBuffer.unbind();
        if (billboardVao != -1) {
            GL30.glDeleteVertexArrays(billboardVao);
            billboardVao = -1;
        }
        if (quadVbo != -1) {
            GL15.glDeleteBuffers(quadVbo);
            quadVbo = -1;
        }
        if (ribbonVao != -1) {
            GL30.glDeleteVertexArrays(ribbonVao);
            ribbonVao = -1;
        }
        if (ribbonVbo != -1) {
            GL15.glDeleteBuffers(ribbonVbo);
            ribbonVbo = -1;
        }
        if (instanceVbo != -1) {
            GL15.glDeleteBuffers(instanceVbo);
            instanceVbo = -1;
            instanceGpuBytes = 0;
        }
        if (instanceStaging != null) {
            MemoryUtil.memFree(instanceStaging);
            instanceStaging = null;
            instanceCapacity = 0;
        }
        if (trailVao != -1) {
            GL30.glDeleteVertexArrays(trailVao);
            trailVao = -1;
        }
        if (trailVbo != -1) {
            GL15.glDeleteBuffers(trailVbo);
            trailVbo = -1;
            trailGpuBytes = 0;
        }
        if (trailStaging != null) {
            MemoryUtil.memFree(trailStaging);
            trailStaging = null;
            trailVertCapacity = 0;
        }
        if (noiseTex != -1) {
            TextureUtil.releaseTextureId(noiseTex);
            noiseTex = -1;
        }
        if (volumeNoiseTex != -1) {
            TextureUtil.releaseTextureId(volumeNoiseTex);
            volumeNoiseTex = -1;
        }
        releaseDepthCopy();
        depthCopyFailed = false;
        texturesWarmed = false;
    }

    private static void releaseDepthCopy() {
        if (depthCopyTex != -1) {
            TextureUtil.releaseTextureId(depthCopyTex);
            depthCopyTex = -1;
        }
        depthCopyW = 0;
        depthCopyH = 0;
        depthCopyFbo = -1;
        depthCopyAllocatedFormat = 0;
        depthCopyVerified = false;
    }
}

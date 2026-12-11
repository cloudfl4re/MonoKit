package dev.cloudfl4re.monokit.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import java.nio.ByteBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

public final class BeamRenderer {
    private static final Matrix4f VIEW_MATRIX = new Matrix4f();
    private static final Matrix4f BEAM_TRANSFORM = new Matrix4f();
    private static final Matrix4f DRAW_MODEL_VIEW = new Matrix4f();
    private static final int[] VIEWPORT_BUF = new int[4];
    private static final float[] DEPTH_VIEWPORT = new float[4];
    private static int depthCopyTex = -1;
    private static int depthCopyW;
    private static int depthCopyH;
    private static int depthCopyFbo = -1;
    private static int depthCopyInternalFormat = GL14.GL_DEPTH_COMPONENT24;
    private static int depthCopyPixelType = GL11.GL_UNSIGNED_INT;
    private static int depthCopyAllocatedFormat;
    private static boolean depthCopyFailed;
    private static boolean depthCopyVerified;

    private BeamRenderer() {}

    public static void render(RenderLevelStageEvent event) {
        var connection = ClientConnection.current();
        if (connection == null || connection.visibility() <= 0) return;
        var shader = FixtureLightShaders.beam();
        if (shader == null) return;
        var traces = BeamOcclusion.active();
        if (traces.isEmpty()) return;
        var uniforms = new BeamUniforms(shader);
        if (!uniforms.ready()) return;

        var camera = event.getCamera().getPosition();
        var frustum = event.getFrustum();
        VIEW_MATRIX.set(RenderSystem.getModelViewMatrix()).mul(event.getPoseStack().last().pose());
        int previousTexture = RenderSystem.getShaderTexture(0);
        boolean drawing = false;
        boolean depthReady = false;
        VertexBuffer bound = null;
        try {
            for (var trace : traces) {
                var state = trace.state();
                double maxLength = state.length();
                double length = Math.min(trace.length(), maxLength);
                if (length <= 0.01) continue;
                var origin = trace.origin();
                var direction = trace.direction();
                double radius = Math.max(0.015, FixtureGeometry.beamRadiusAt(trace.aperture(), state.angle(), length));
                double maxRadius = Math.max(radius, FixtureGeometry.beamRadiusAt(trace.aperture(), state.angle(), maxLength));
                var farBound = origin.add(direction.scale(trace.footprint() == null ? length : maxLength));
                if (!frustum.isVisible(new AABB(origin, farBound).inflate(maxRadius + 0.5))) continue;

                double brightness = state.brightness();
                if (state.flow() && brightness > 0.001) {
                    brightness = Math.min(1.0, Math.pow(Math.clamp(brightness, 0.0, 1.0), 0.76) * 1.14);
                }
                double alpha = brightness * (trace.emitterCount() > 1 ? 0.46 : 1.0);
                if (Math.round(alpha * 255.0) == 0) continue;

                if (!drawing) {
                    drawing = true;
                    depthReady = prepareSceneDepth(DEPTH_VIEWPORT);
                    beginDraw(shader, depthReady);
                }
                var buffer = BeamMeshCache.get(selectTier(camera, origin, direction, length));
                if (buffer != bound) {
                    buffer.bind();
                    bound = buffer;
                }
                setBeamUniforms(uniforms, trace, camera, length, radius, alpha);
                buffer.draw();
            }
        } finally {
            if (drawing) endDraw(shader, depthReady, previousTexture);
        }
    }

    private static void beginDraw(ShaderInstance shader, boolean depthReady) {
        var depthUniform = shader.getUniform("DepthViewport");
        if (depthUniform != null) {
            if (depthReady) {
                depthUniform.set(DEPTH_VIEWPORT[0], DEPTH_VIEWPORT[1], DEPTH_VIEWPORT[2], DEPTH_VIEWPORT[3]);
            } else {
                depthUniform.set(0.0f, 0.0f, 0.0f, 0.0f);
            }
        }
        if (depthReady) {
            RenderSystem.setShaderTexture(0, depthCopyTex);
        }
        FixtureLightShaders.enableAdditiveBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(() -> shader);
        shader.setDefaultUniforms(BeamMeshCache.MODE, VIEW_MATRIX, RenderSystem.getProjectionMatrix(), Minecraft.getInstance().getWindow());
        shader.apply();
    }

    private static void endDraw(ShaderInstance shader, boolean depthReady, int previousTexture) {
        shader.clear();
        VertexBuffer.unbind();
        if (depthReady) {
            RenderSystem.setShaderTexture(0, previousTexture);
            int previousActive = GlStateManager._getActiveTexture();
            GlStateManager._activeTexture(GL13.GL_TEXTURE0);
            GlStateManager._bindTexture(previousTexture);
            GlStateManager._activeTexture(previousActive);
        }
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }

    private static boolean prepareSceneDepth(float[] outViewport) {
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
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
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

    public static void clear() {
        if (RenderSystem.isOnRenderThread()) {
            releaseResources();
        } else {
            RenderSystem.recordRenderCall(BeamRenderer::releaseResources);
        }
    }

    private static void releaseResources() {
        BeamMeshCache.clear();
        releaseDepthCopy();
        depthCopyFailed = false;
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

    static double linearizeDepth(double sceneDepth, double p22, double p23, double p32, double p33) {
        double zNdc = sceneDepth * 2.0 - 1.0;
        double denom = p22 - zNdc * p23;
        if (Math.abs(denom) <= 1e-6) return Double.POSITIVE_INFINITY;
        return -(zNdc * p33 - p32) / denom;
    }

    static double depthSoftFade(double sceneLinearDepth, double fragLinearDepth, double softRange) {
        if (!(sceneLinearDepth > 0.0) || !(fragLinearDepth > 0.0)) return 1.0;
        double depthDiff = Math.max(0.0, sceneLinearDepth - fragLinearDepth);
        return BeamFootprint.smoothstep(0.0, Math.max(softRange, 0.05), depthDiff);
    }

    private static int selectTier(Vec3 camera, Vec3 origin, Vec3 direction, double length) {
        double dx = camera.x - origin.x, dy = camera.y - origin.y, dz = camera.z - origin.z;
        double proj = Math.clamp(dx * direction.x + dy * direction.y + dz * direction.z, 0, length);
        double cx = dx - direction.x * proj, cy = dy - direction.y * proj, cz = dz - direction.z * proj;
        double distSq = cx * cx + cy * cy + cz * cz;
        if (distSq < 18.0 * 18.0) return 2;
        if (distSq < 40.0 * 40.0) return 1;
        return 0;
    }

    private static void setBeamUniforms(BeamUniforms uniforms, BeamOcclusion.Trace trace, Vec3 camera,
                                        double length, double hitRadius, double alpha) {
        var state = trace.state();
        var origin = trace.origin();
        var direction = trace.direction();
        var right = (Math.abs(direction.y) > 0.98
                ? new Vec3(0, direction.z, -direction.y)
                : new Vec3(-direction.z, 0, direction.x)).normalize();
        var up = direction.cross(right).normalize();
        BEAM_TRANSFORM.set(
                (float) right.x, (float) right.y, (float) right.z, 0.0f,
                (float) up.x, (float) up.y, (float) up.z, 0.0f,
                (float) direction.x, (float) direction.y, (float) direction.z, 0.0f,
                (float) (origin.x - camera.x), (float) (origin.y - camera.y), (float) (origin.z - camera.z), 1.0f);
        uniforms.modelView().set(DRAW_MODEL_VIEW.set(VIEW_MATRIX).mul(BEAM_TRANSFORM));
        uniforms.modelView().upload();

        double maxLength = state.length();
        double aperture = trace.aperture();
        double tanHalf = Math.tan(Math.toRadians(Math.clamp(state.angle(), 0.1, 89.0) * 0.5));
        double coneLength = maxLength;
        double planeX = 0.0, planeY = 0.0, planeZ = 0.0, planeOffset = 1.0;
        double clipScale = 1.0, clipBias = 0.0, fallbackScale = 1.0;
        var footprint = trace.footprint();
        if (footprint != null) {
            double fadeHeight = Math.clamp(hitRadius * 0.72, 0.45, 1.35);
            if (trace.planar()) {
                double incidence = footprint.incidence();
                double cosIncidence = Math.sqrt(Math.max(0.0, 1.0 - incidence * incidence));
                double denominator = incidence - tanHalf * cosIncidence;
                if (denominator > 1e-4) {
                    double farLength = (length * incidence + aperture * cosIncidence) / denominator;
                    coneLength = Math.min(maxLength, Math.max(length + 0.25, farLength + 0.15));
                }
                planeX = right.dot(footprint.normal());
                planeY = up.dot(footprint.normal());
                planeZ = -incidence;
                planeOffset = length * incidence;
                clipScale = 1.0 / 0.08;
                clipBias = 0.5;
                fallbackScale = 1.0 / fadeHeight;
            } else if (trace.allRaysHit()) {
                double stepFadeSpan = 0.65;
                coneLength = Math.min(maxLength, Math.max(length, trace.maxHitLength()) + stepFadeSpan);
                planeZ = -1.0;
                planeOffset = coneLength;
                clipScale = 1.0 / stepFadeSpan;
                fallbackScale = 1.0 / Math.max(stepFadeSpan, fadeHeight);
            }
        }

        double farRadius = Math.max(0.015, aperture + coneLength * tanHalf);
        upload(uniforms.shape(), (float) aperture, (float) farRadius, (float) coneLength,
                (float) (coneLength / Math.max(maxLength, 0.01)));
        upload(uniforms.clipPlane(), (float) planeX, (float) planeY, (float) planeZ, (float) planeOffset);
        upload(uniforms.falloff(), (float) tanHalf, (float) clipScale, (float) clipBias, (float) fallbackScale);
        int color = state.color();
        upload(uniforms.color(), ((color >> 16) & 255) / 255f, ((color >> 8) & 255) / 255f,
                (color & 255) / 255f, (float) alpha);
    }

    private static void upload(Uniform uniform, float x, float y, float z, float w) {
        uniform.set(x, y, z, w);
        uniform.upload();
    }

    private record BeamUniforms(Uniform modelView, Uniform shape, Uniform clipPlane, Uniform falloff, Uniform color) {
        private BeamUniforms(ShaderInstance shader) {
            this(shader.MODEL_VIEW_MATRIX, shader.getUniform("BeamShape"), shader.getUniform("BeamClipPlane"),
                    shader.getUniform("BeamFalloff"), shader.getUniform("BeamColor"));
        }

        private boolean ready() {
            return modelView != null && shape != null && clipPlane != null && falloff != null && color != null;
        }
    }
}

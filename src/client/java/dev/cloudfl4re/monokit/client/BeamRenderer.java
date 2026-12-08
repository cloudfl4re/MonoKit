package dev.cloudfl4re.monokit.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.nio.ByteBuffer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

public final class BeamRenderer {
    private static final int SLICES = 8;
    private static final int STRIDE = SLICES + 1;
    private static final int[] SEGMENT_TIERS = {16, 24, 32};
    private static final double[][] COS_TABLE = new double[SEGMENT_TIERS.length][];
    private static final double[][] SIN_TABLE = new double[SEGMENT_TIERS.length][];
    private static final int MAX_SEGS = 32 + 1;
    private static final int MAX_VERTS = MAX_SEGS * STRIDE;
    private static final double[] PX = new double[MAX_VERTS];
    private static final double[] PY = new double[MAX_VERTS];
    private static final double[] PZ = new double[MAX_VERTS];
    private static final float[] PV = new float[MAX_VERTS];
    private static final int[] PV_FALLBACK_MM = new int[MAX_VERTS];
    private static final int[] SLICE_ALPHA = new int[STRIDE];
    private static final int[] SLICE_SOFT_MM = new int[STRIDE];
    private static final float[] NX = new float[MAX_SEGS];
    private static final float[] NY = new float[MAX_SEGS];
    private static final float[] NZ = new float[MAX_SEGS];
    private static final float[] T_NODES = {0.0f, 0.05f, 0.12f, 0.22f, 0.36f, 0.54f, 0.72f, 0.88f, 1.0f};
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

    static {
        for (int tier = 0; tier < SEGMENT_TIERS.length; tier++) {
            int segs = SEGMENT_TIERS[tier];
            COS_TABLE[tier] = new double[segs + 1];
            SIN_TABLE[tier] = new double[segs + 1];
            for (int i = 0; i < segs; i++) {
                double a = i * (2 * Math.PI / segs);
                COS_TABLE[tier][i] = Math.cos(a);
                SIN_TABLE[tier][i] = Math.sin(a);
            }
            COS_TABLE[tier][segs] = 1.0;
            SIN_TABLE[tier][segs] = 0.0;
        }
    }

    private BeamRenderer() {}

    public static void render(RenderLevelStageEvent event) {
        var connection = ClientConnection.current();
        if (connection == null || connection.visibility() <= 0) return;
        var shader = FixtureLightShaders.beam();
        if (shader == null) return;
        var traces = BeamOcclusion.active();
        if (traces.isEmpty()) return;
        var camera = event.getCamera().getPosition();
        var pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);
        var poseEntry = pose.last();
        var frustum = event.getFrustum();
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.BLOCK);
        for (int t = 0; t < traces.size(); t++) {
            var trace = traces.get(t);
            var state = trace.state();
            double length = Math.min(trace.length(), state.length());
            if (length <= 0.01) continue;
            var origin = trace.origin();
            var direction = trace.direction();
            double aperture = trace.aperture();
            double maxLength = state.length();
            double angle = state.angle();
            double radius = Math.max(0.015, FixtureGeometry.beamRadiusAt(aperture, angle, length));
            double maxRadius = Math.max(radius, FixtureGeometry.beamRadiusAt(aperture, angle, maxLength));
            var footprint = trace.footprint();
            var farBound = origin.add(direction.scale(footprint == null ? length : maxLength));
            var bounds = new AABB(origin, farBound).inflate(maxRadius + 0.5);
            if (!frustum.isVisible(bounds)) continue;
            double brightness = state.brightness();
            if (state.flow() && brightness > 0.001) {
                brightness = Math.min(1.0, Math.pow(Math.clamp(brightness, 0.0, 1.0), 0.76) * 1.14);
            }
            double alphaScale = brightness * (trace.emitterCount() > 1 ? 0.46 : 1.0);
            int tier = selectTier(camera, origin, direction, length);
            drawBeam(buffer, poseEntry, origin, direction, aperture, angle, length, maxLength,
                    trace.maxHitLength(), trace.planar(), trace.allRaysHit(),
                    radius, footprint, state.color(), alphaScale, tier);
        }
        var mesh = buffer.build();
        if (mesh == null) {
            pose.popPose();
            return;
        }
        int prevShaderTex0 = RenderSystem.getShaderTexture(0);
        boolean depthReady = prepareSceneDepth(DEPTH_VIEWPORT);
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
        try {
            BufferUploader.drawWithShader(mesh);
        } finally {
            if (depthReady) {
                RenderSystem.setShaderTexture(0, prevShaderTex0);
                int prevActive = GlStateManager._getActiveTexture();
                GlStateManager._activeTexture(GL13.GL_TEXTURE0);
                GlStateManager._bindTexture(prevShaderTex0);
                GlStateManager._activeTexture(prevActive);
            }
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            pose.popPose();
        }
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
        if (RenderSystem.isOnRenderThreadOrInit()) {
            releaseDepthCopy();
            depthCopyFailed = false;
        } else {
            RenderSystem.recordRenderCall(() -> {
                releaseDepthCopy();
                depthCopyFailed = false;
            });
        }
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

    static double softRangeForRadius(double radius) {
        return Math.clamp(radius * 0.72, 0.20, 1.35);
    }

    static double planarClipParam(double planeDist) {
        return (planeDist + 0.04) / 0.08;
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

    private static void drawBeam(BufferBuilder buffer, PoseStack.Pose poseEntry, Vec3 origin, Vec3 direction,
                                 double aperture, double angle, double length, double maxLength,
                                 double maxHitLength, boolean planar, boolean allRaysHit,
                                 double hitRadius, BeamFootprint footprint, int color, double alphaScale, int tier) {
        int segments = SEGMENT_TIERS[tier];
        double[] cosArr = COS_TABLE[tier];
        double[] sinArr = SIN_TABLE[tier];

        double ox = origin.x, oy = origin.y, oz = origin.z;
        double dx = direction.x, dy = direction.y, dz = direction.z;
        double rx, ry, rz;
        if (Math.abs(dy) > 0.98) {
            rx = 0.0;
            ry = dz;
            rz = -dy;
        } else {
            rx = -dz;
            ry = 0.0;
            rz = dx;
        }
        double rLen = Math.sqrt(rx * rx + ry * ry + rz * rz);
        if (rLen > 1e-9) { rx /= rLen; ry /= rLen; rz /= rLen; }
        double ux = dy * rz - dz * ry;
        double uy = dz * rx - dx * rz;
        double uz = dx * ry - dy * rx;
        double uLen = Math.sqrt(ux * ux + uy * uy + uz * uz);
        if (uLen > 1e-9) { ux /= uLen; uy /= uLen; uz /= uLen; }
        double halfRad = Math.toRadians(Math.clamp(angle, 0.1, 89.0) * 0.5);
        double cosHalf = Math.cos(halfRad);
        double sinHalf = Math.sin(halfRad);
        double tanHalf = Math.tan(halfRad);

        boolean planarHit = footprint != null && planar;
        boolean steppedHit = footprint != null && !planar && allRaysHit;
        double fnx = 0, fny = 0, fnz = 0, fInc = 1;
        double coneLength;
        double fadeHeight = Math.clamp(hitRadius * 0.72, 0.45, 1.35);
        double stepFadeSpan = 0.65;
        if (planarHit) {
            var fn = footprint.normal();
            fnx = fn.x; fny = fn.y; fnz = fn.z;
            fInc = footprint.incidence();
            double cosInc = Math.sqrt(Math.max(0.0, 1.0 - fInc * fInc));
            double farDenom = fInc - tanHalf * cosInc;
            if (farDenom > 1e-4) {
                double dTop = (length * fInc + aperture * cosInc) / farDenom;
                coneLength = Math.min(maxLength, Math.max(length + 0.25, dTop + 0.15));
            } else {
                coneLength = maxLength;
            }
        } else if (steppedHit) {
            coneLength = Math.min(maxLength, Math.max(length, maxHitLength) + stepFadeSpan);
        } else {
            coneLength = maxLength;
        }

        double farRadius = Math.max(0.015, aperture + coneLength * tanHalf);
        double radiusSpan = farRadius - aperture;
        double refRadius = Math.max(aperture, 0.15);
        boolean anyVisible = false;
        for (int s = 0; s <= SLICES; s++) {
            double rVert = aperture + radiusSpan * T_NODES[s];
            double spread = Math.max(1.0, rVert / refRadius);
            double spreadAtten = 1.0 / (1.0 + 0.44 * (spread - 1.0));
            int a = (int) Math.round(255.0 * Math.clamp(alphaScale * spreadAtten, 0.0, 1.0));
            SLICE_ALPHA[s] = a;
            SLICE_SOFT_MM[s] = (int) Math.round(softRangeForRadius(rVert) * 1000.0);
            if (a > 0) anyVisible = true;
        }
        if (!anyVisible) return;

        for (int i = 0; i <= segments; i++) {
            double cos = cosArr[i], sin = sinArr[i];
            double radX = rx * cos + ux * sin;
            double radY = ry * cos + uy * sin;
            double radZ = rz * cos + uz * sin;

            NX[i] = (float) (cosHalf * radX - sinHalf * dx);
            NY[i] = (float) (cosHalf * radY - sinHalf * dy);
            NZ[i] = (float) (cosHalf * radZ - sinHalf * dz);

            double nearX = ox + radX * aperture;
            double nearY = oy + radY * aperture;
            double nearZ = oz + radZ * aperture;
            double farX = ox + dx * coneLength + radX * farRadius;
            double farY = oy + dy * coneLength + radY * farRadius;
            double farZ = oz + dz * coneLength + radZ * farRadius;
            double spanX = farX - nearX, spanY = farY - nearY, spanZ = farZ - nearZ;
            double radDotN = planarHit ? (radX * fnx + radY * fny + radZ * fnz) : 0.0;

            int row = i * STRIDE;
            for (int s = 0; s <= SLICES; s++) {
                double t = T_NODES[s];
                int idx = row + s;
                PX[idx] = nearX + spanX * t;
                PY[idx] = nearY + spanY * t;
                PZ[idx] = nearZ + spanZ * t;
                double dVert = coneLength * t;
                if (planarHit) {
                    double rVert = aperture + radiusSpan * t;
                    double planeDist = (length - dVert) * fInc + rVert * radDotN;
                    PV[idx] = (float) planarClipParam(planeDist);
                    PV_FALLBACK_MM[idx] = (int) Math.round(Math.clamp(planeDist / fadeHeight, -30.0, 30.0) * 1000.0);
                } else if (steppedHit) {
                    double tail = coneLength - dVert;
                    PV[idx] = (float) (tail / stepFadeSpan);
                    PV_FALLBACK_MM[idx] = (int) Math.round(
                            Math.clamp(tail / Math.max(stepFadeSpan, fadeHeight), -30.0, 30.0) * 1000.0);
                } else {
                    PV[idx] = 1.0f;
                    PV_FALLBACK_MM[idx] = 1000;
                }
            }
        }

        int r = (color >> 16) & 255, g = (color >> 8) & 255, b = color & 255;
        float uScale = (float) (coneLength / Math.max(maxLength, 0.01));

        for (int i = 0; i < segments; i++) {
            int row = i * STRIDE;
            int nextRow = row + STRIDE;
            float nx0 = NX[i], ny0 = NY[i], nz0 = NZ[i];
            float nx1 = NX[i + 1], ny1 = NY[i + 1], nz1 = NZ[i + 1];
            for (int s = 0; s < SLICES; s++) {
                int a = row + s, c = a + 1, d = nextRow + s + 1, e = nextRow + s;
                float u0 = T_NODES[s] * uScale, u1 = T_NODES[s + 1] * uScale;
                int a0 = SLICE_ALPHA[s], a1 = SLICE_ALPHA[s + 1];
                if (a0 <= 0 && a1 <= 0) continue;
                int soft0 = SLICE_SOFT_MM[s], soft1 = SLICE_SOFT_MM[s + 1];
                vertex(buffer, poseEntry, PX[a], PY[a], PZ[a], u0, PV[a], r, g, b, a0, soft0, PV_FALLBACK_MM[a], nx0, ny0, nz0);
                vertex(buffer, poseEntry, PX[c], PY[c], PZ[c], u1, PV[c], r, g, b, a1, soft1, PV_FALLBACK_MM[c], nx0, ny0, nz0);
                vertex(buffer, poseEntry, PX[d], PY[d], PZ[d], u1, PV[d], r, g, b, a1, soft1, PV_FALLBACK_MM[d], nx1, ny1, nz1);
                vertex(buffer, poseEntry, PX[a], PY[a], PZ[a], u0, PV[a], r, g, b, a0, soft0, PV_FALLBACK_MM[a], nx0, ny0, nz0);
                vertex(buffer, poseEntry, PX[d], PY[d], PZ[d], u1, PV[d], r, g, b, a1, soft1, PV_FALLBACK_MM[d], nx1, ny1, nz1);
                vertex(buffer, poseEntry, PX[e], PY[e], PZ[e], u0, PV[e], r, g, b, a0, soft0, PV_FALLBACK_MM[e], nx1, ny1, nz1);
            }
        }
    }

    private static void vertex(BufferBuilder buffer, PoseStack.Pose poseEntry, double x, double y, double z,
                               float u, float v, int r, int g, int b, int a, int softMm, int fallbackMm,
                               float nx, float ny, float nz) {
        buffer.addVertex(poseEntry.pose(), (float) x, (float) y, (float) z)
                .setColor(r, g, b, a)
                .setUv(u, v)
                .setUv2(softMm, fallbackMm)
                .setNormal(poseEntry, nx, ny, nz);
    }
}

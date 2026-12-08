package dev.cloudfl4re.monokit.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;

public final class GlareRenderer {
    private static final int MAX_LOCAL_FLARES = 8;
    private static final long VIS_RECHECK_BASE_NS = 33_000_000L;
    private static final double CAM_MOVE_RECHECK_SQ = 0.20 * 0.20;
    private static final double ORIGIN_MOVE_RECHECK_SQ = 0.12 * 0.12;
    private static final HashMap<Key, OcclusionState> smoothedOcclusion = new HashMap<>();
    private static final ArrayList<Source> sources = new ArrayList<>();
    private static final HashSet<Key> activeKeys = new HashSet<>();
    private static final Vector4f clipScratch = new Vector4f();
    private static long lastFrameNanos;

    private GlareRenderer() {}

    public static void clear() {
        smoothedOcclusion.clear();
        lastFrameNanos = 0;
    }

    public static void render(RenderLevelStageEvent event) {
        var connection = ClientConnection.current();
        var flareShader = FixtureLightShaders.glare();
        var washShader = FixtureLightShaders.glareWash();
        var minecraft = Minecraft.getInstance();
        if (connection == null || connection.visibility() <= 0 || flareShader == null
                || minecraft.level == null || minecraft.player == null) return;

        long now = System.nanoTime();
        double smoothRate = lastFrameNanos == 0 ? 1.0
                : 1.0 - Math.exp(-Math.clamp((now - lastFrameNanos) / 1e9, 0.001, 0.25) / 0.045);
        lastFrameNanos = now;

        var cameraObj = event.getCamera();
        var camera = cameraObj.getPosition();
        var lookVec = cameraObj.getLookVector();
        double lookLen = Math.sqrt(lookVec.x() * lookVec.x() + lookVec.y() * lookVec.y() + lookVec.z() * lookVec.z());
        double lookX = lookVec.x() / lookLen, lookY = lookVec.y() / lookLen, lookZ = lookVec.z() / lookLen;
        var pose = event.getPoseStack().last().pose();
        var modelView = event.getModelViewMatrix();
        var projection = event.getProjectionMatrix();
        var window = minecraft.getWindow();
        float aspect = (float) window.getWidth() / Math.max(1, window.getHeight());
        float roll = (float) Math.toRadians(cameraObj.getYRot() * 0.25 + cameraObj.getXRot() * 0.15);

        sources.clear();
        activeKeys.clear();

        for (var trace : BeamOcclusion.active()) {
            var state = trace.state();
            double aperture = trace.aperture();
            evaluateEmitter(minecraft.level, minecraft.player, trace.fixtureId(), trace.fixturePos(), trace.emitter(),
                    trace.origin(), trace.direction(), aperture, state.color(), state.brightness(), state.angle(),
                    state.length(), false, camera, lookX, lookY, lookZ, pose, modelView, projection, smoothRate, now);
        }

        for (var laser : BeamOcclusion.activeLasers()) {
            var state = laser.state();
            var origin = laser.origin();
            var toCam = camera.subtract(origin);
            double dist = toCam.length();
            if (dist < 0.05 || dist >= state.length()) continue;
            Vec3 bestDir = null;
            double bestDot = -2;
            if (state.laserSheet() && state.fanAngle() > 0.5) {
                var forward = laser.direction();
                var right = laser.fanRight();
                double fwdComp = toCam.dot(forward);
                double rightComp = toCam.dot(right);
                double halfRad = Math.toRadians(state.fanAngle() * 0.5);
                double clampedAngle = Math.clamp(Math.atan2(rightComp, Math.max(1e-4, fwdComp)), -halfRad, halfRad);
                bestDir = forward.scale(Math.cos(clampedAngle)).add(right.scale(Math.sin(clampedAngle))).normalize();
            } else {
                var dirNorm = toCam.scale(1 / dist);
                for (var rayDir : laser.dirs()) {
                    double dot = rayDir.dot(dirNorm);
                    if (dot > bestDot) {
                        bestDot = dot;
                        bestDir = rayDir;
                    }
                }
            }
            if (bestDir != null) {
                evaluateEmitter(minecraft.level, minecraft.player, laser.fixtureId(), laser.fixturePos(), laser.emitter(),
                        origin, bestDir, 0, state.color(), state.brightness(), 0.5, state.length(), true,
                        camera, lookX, lookY, lookZ, pose, modelView, projection, smoothRate, now);
            }
        }

        smoothedOcclusion.keySet().retainAll(activeKeys);
        if (sources.isEmpty()) return;

        if (sources.size() > MAX_LOCAL_FLARES) {
            sources.sort((a, b) -> Double.compare(b.intensity, a.intensity));
        }
        double totalIntensity = 0, totalWash = 0;
        for (int i = 0; i < sources.size(); i++) {
            var source = sources.get(i);
            totalIntensity += source.intensity;
            totalWash += source.intensity * source.wash;
        }
        double intensityCompress = totalIntensity > 2.2 ? (2.2 + Math.log1p(totalIntensity - 2.2) * 0.5) / totalIntensity : 1.0;
        double washCompress = totalWash > 1.1 ? (1.1 + Math.log1p(totalWash - 1.1) * 0.35) / totalWash : 1.0;

        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        FixtureLightShaders.enableAdditiveBlend();
        try {
            double washR = 0, washG = 0, washB = 0, washX = 0, washY = 0, washWeight = 0;
            RenderSystem.setShader(FixtureLightShaders::glare);
            flareShader.getUniform("ScreenAspect").set(aspect);
            for (int i = 0; i < sources.size(); i++) {
                var source = sources.get(i);
                double effIntensity = source.intensity * intensityCompress;
                double w = effIntensity * source.wash * washCompress;
                if (w > 0.001) {
                    washR += (source.r * 0.75 + 0.25) * w;
                    washG += (source.g * 0.75 + 0.25) * w;
                    washB += (source.b * 0.75 + 0.25) * w;
                    float edgeDiv = Math.max(1f, Math.max(Math.abs(source.screenX), Math.abs(source.screenY)));
                    washX += (source.screenX / edgeDiv) * w;
                    washY += (source.screenY / edgeDiv) * w;
                    washWeight += w;
                }
                if (i >= MAX_LOCAL_FLARES || effIntensity < 0.008) continue;

                float maxR = (float) (Math.min(2.25, 0.75 + 1.50 * Math.sqrt(effIntensity)) * source.scale);
                float halfX = maxR / aspect;
                float x0 = Math.max(-1f, source.screenX - halfX);
                float x1 = Math.min(1f, source.screenX + halfX);
                float y0 = Math.max(-1f, source.screenY - maxR);
                float y1 = Math.min(1f, source.screenY + maxR);
                if (x1 <= x0 || y1 <= y0) continue;

                flareShader.getUniform("LightScreen").set(source.screenX, source.screenY);
                flareShader.getUniform("GlareColor").set(source.r, source.g, source.b, (float) effIntensity);
                flareShader.getUniform("GlareParams").set((float) source.scale, (float) source.streak, maxR, roll);
                drawQuad(x0, y0, x1, y1);
            }
            if (washShader != null && washWeight > 0.001) {
                RenderSystem.setShader(FixtureLightShaders::glareWash);
                washShader.getUniform("ScreenAspect").set(aspect);
                washShader.getUniform("LightScreen").set((float) (washX / washWeight), (float) (washY / washWeight));
                washShader.getUniform("WashColor").set((float) washR, (float) washG, (float) washB, 1f);
                drawQuad(-1f, -1f, 1f, 1f);
            }
        } finally {
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
    }

    private static void evaluateEmitter(Level level, Player player, UUID fixtureId, BlockPos fixturePos, int emitter,
                                        Vec3 origin, Vec3 direction, double aperture, int color, double brightness,
                                        double angle, double maxLength, boolean laser,
                                        Vec3 camera, double lookX, double lookY, double lookZ,
                                        Matrix4f pose, Matrix4f modelView, Matrix4f projection, double smoothRate, long nowNs) {
        float red = ((color >> 16) & 255) / 255f;
        float green = ((color >> 8) & 255) / 255f;
        float blue = (color & 255) / 255f;
        float peak = Math.max(red, Math.max(green, blue));
        if (peak <= 0.001f) return;

        double dx = camera.x - origin.x, dy = camera.y - origin.y, dz = camera.z - origin.z;
        double distSq = dx * dx + dy * dy + dz * dz;
        if (distSq < 0.0025) return;
        double axialDist = dx * direction.x + dy * direction.y + dz * direction.z;
        if (axialDist <= 0.05 || axialDist >= maxLength) return;

        double distance = Math.sqrt(distSq);
        double lookDot = -(lookX * dx + lookY * dy + lookZ * dz) / distance;
        if (lookDot <= 0.08) return;

        double beamRadius = Math.max(0.02, FixtureGeometry.beamRadiusAt(aperture, angle, axialDist));
        double glareRadius = laser
                ? Math.max(beamRadius * 1.25, 0.16 + axialDist * 0.038)
                : Math.max(beamRadius * 1.15, aperture + 0.18 + axialDist * 0.045);
        double rdx = dx - direction.x * axialDist;
        double rdy = dy - direction.y * axialDist;
        double rdz = dz - direction.z * axialDist;
        double u = Math.sqrt(rdx * rdx + rdy * rdy + rdz * rdz) / glareRadius;
        if (u >= 1.8) return;

        double inBeam = Math.exp(-1.6 * u * u) * (1 - smoothstep(1.3, 1.8, u));
        double lookFactor = Math.pow(smoothstep(0.08, 1.0, lookDot), 1.35);
        double distFade = smoothstep(0.05, 0.25, distance) / (1 + 0.025 * Math.max(0, distance - 4));
        double rangeFade = 1 - smoothstep(0.82, 1.0, axialDist / Math.max(maxLength, 0.01));
        double rawIntensity = brightness * peak * inBeam * lookFactor * distFade * rangeFade;
        if (rawIntensity <= 0.002) return;

        clipScratch.set((float) -dx, (float) -dy, (float) -dz, 1f);
        pose.transform(clipScratch);
        modelView.transform(clipScratch);
        projection.transform(clipScratch);
        if (clipScratch.w <= 0.01f) return;

        var key = new Key(fixtureId, emitter);
        var occState = smoothedOcclusion.get(key);
        double targetOcclusion;
        if (occState == null) {
            targetOcclusion = visibility(level, fixturePos, origin, direction, aperture, camera);
            occState = new OcclusionState(targetOcclusion, nowNs, camera.x, camera.y, camera.z, origin.x, origin.y, origin.z);
            smoothedOcclusion.put(key, occState);
        } else {
            long interval = VIS_RECHECK_BASE_NS + Math.floorMod(key.hashCode(), 17) * 1_000_000L;
            double camDx = camera.x - occState.lastCamX;
            double camDy = camera.y - occState.lastCamY;
            double camDz = camera.z - occState.lastCamZ;
            double orgDx = origin.x - occState.lastOrgX;
            double orgDy = origin.y - occState.lastOrgY;
            double orgDz = origin.z - occState.lastOrgZ;
            boolean needRecheck = (nowNs - occState.lastSampleNanos) >= interval
                    || (camDx * camDx + camDy * camDy + camDz * camDz) >= CAM_MOVE_RECHECK_SQ
                    || (orgDx * orgDx + orgDy * orgDy + orgDz * orgDz) >= ORIGIN_MOVE_RECHECK_SQ;
            if (needRecheck) {
                targetOcclusion = visibility(level, fixturePos, origin, direction, aperture, camera);
                occState.cachedVis = targetOcclusion;
                occState.lastSampleNanos = nowNs;
                occState.lastCamX = camera.x;
                occState.lastCamY = camera.y;
                occState.lastCamZ = camera.z;
                occState.lastOrgX = origin.x;
                occState.lastOrgY = origin.y;
                occState.lastOrgZ = origin.z;
            } else {
                targetOcclusion = occState.cachedVis;
            }
            occState.smoothed += (targetOcclusion - occState.smoothed) * smoothRate;
        }
        activeKeys.add(key);

        double intensity = rawIntensity * occState.smoothed;
        if (intensity <= 0.002) return;

        double distScale = Math.clamp(1.15 / Math.pow(Math.max(distance, 2.0) / 8.0, 0.3), 0.72, 1.45);
        double scale = laser ? distScale * 0.80 : distScale;
        double flareWeight = smoothstep(0.10, 0.35, lookDot);
        double streak = (laser ? 0.95 : 0.48) * flareWeight;
        double wash = (laser ? 0.45 : 0.85) * inBeam * Math.pow(lookFactor, 1.2);
        sources.add(new Source(clipScratch.x / clipScratch.w, clipScratch.y / clipScratch.w,
                red / peak, green / peak, blue / peak, intensity, scale, streak, wash));
    }

    private static void drawQuad(float x0, float y0, float x1, float y1) {
        var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION);
        buffer.addVertex(x0, y0, 0);
        buffer.addVertex(x1, y0, 0);
        buffer.addVertex(x1, y1, 0);
        buffer.addVertex(x0, y0, 0);
        buffer.addVertex(x1, y1, 0);
        buffer.addVertex(x0, y1, 0);
        BufferUploader.drawWithShader(buffer.buildOrThrow());
    }

    private static double visibility(Level level, BlockPos ignore, Vec3 origin, Vec3 direction, double aperture, Vec3 camera) {
        boolean hasIgn = ignore != null;
        int ix = hasIgn ? ignore.getX() : 0;
        int iy = hasIgn ? ignore.getY() : 0;
        int iz = hasIgn ? ignore.getZ() : 0;
        double ox = origin.x, oy = origin.y, oz = origin.z;
        double cx = camera.x, cy = camera.y, cz = camera.z;
        if (aperture <= 0.02) {
            return !BeamOcclusion.isOccluded(level, ox, oy, oz, cx, cy, cz, hasIgn, ix, iy, iz, false, 0, 0, 0) ? 1.0 : 0.0;
        }
        double dx = direction.x, dy = direction.y, dz = direction.z;
        double rx, ry, rz;
        if (Math.abs(dy) > 0.98) {
            rx = 0.0; ry = dz; rz = -dy;
        } else {
            rx = -dz; ry = 0.0; rz = dx;
        }
        double rLen = Math.sqrt(rx * rx + ry * ry + rz * rz);
        if (rLen > 1e-9) { rx /= rLen; ry /= rLen; rz /= rLen; }
        double ux = dy * rz - dz * ry;
        double uy = dz * rx - dx * rz;
        double uz = dx * ry - dy * rx;
        double uLen = Math.sqrt(ux * ux + uy * uy + uz * uz);
        if (uLen > 1e-9) { ux /= uLen; uy /= uLen; uz /= uLen; }
        double offset = aperture * 0.5;
        double rox = rx * offset, roy = ry * offset, roz = rz * offset;
        double uox = ux * offset, uoy = uy * offset, uoz = uz * offset;
        int clearCount = 0;
        if (!BeamOcclusion.isOccluded(level, ox, oy, oz, cx, cy, cz, hasIgn, ix, iy, iz, false, 0, 0, 0)) clearCount++;
        if (!BeamOcclusion.isOccluded(level, ox + rox, oy + roy, oz + roz, cx, cy, cz, hasIgn, ix, iy, iz, false, 0, 0, 0)) clearCount++;
        if (!BeamOcclusion.isOccluded(level, ox - rox, oy - roy, oz - roz, cx, cy, cz, hasIgn, ix, iy, iz, false, 0, 0, 0)) clearCount++;
        if (!BeamOcclusion.isOccluded(level, ox + uox, oy + uoy, oz + uoz, cx, cy, cz, hasIgn, ix, iy, iz, false, 0, 0, 0)) clearCount++;
        if (!BeamOcclusion.isOccluded(level, ox - uox, oy - uoy, oz - uoz, cx, cy, cz, hasIgn, ix, iy, iz, false, 0, 0, 0)) clearCount++;
        return clearCount / 5.0;
    }

    private static double smoothstep(double edge0, double edge1, double value) {
        double x = Math.clamp((value - edge0) / (edge1 - edge0), 0, 1);
        return x * x * (3 - 2 * x);
    }

    private static final class OcclusionState {
        double smoothed;
        double cachedVis;
        long lastSampleNanos;
        double lastCamX, lastCamY, lastCamZ;
        double lastOrgX, lastOrgY, lastOrgZ;

        OcclusionState(double initialVis, long sampleNanos,
                       double camX, double camY, double camZ,
                       double orgX, double orgY, double orgZ) {
            this.smoothed = initialVis;
            this.cachedVis = initialVis;
            this.lastSampleNanos = sampleNanos;
            this.lastCamX = camX;
            this.lastCamY = camY;
            this.lastCamZ = camZ;
            this.lastOrgX = orgX;
            this.lastOrgY = orgY;
            this.lastOrgZ = orgZ;
        }
    }

    private record Key(UUID id, int emitter) {}
    private record Source(float screenX, float screenY, float r, float g, float b,
                          double intensity, double scale, double streak, double wash) {}
}

package dev.cloudfl4re.monokit.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

public final class LaserRenderer {
    private static final int DOT_SIDES = 8;
    private static final double[] DOT_COS = new double[DOT_SIDES];
    private static final double[] DOT_SIN = new double[DOT_SIDES];
    static {
        for (int i = 0; i < DOT_SIDES; i++) {
            double a = i * (Math.PI * 2.0 / DOT_SIDES);
            DOT_COS[i] = Math.cos(a);
            DOT_SIN[i] = Math.sin(a);
        }
    }

    private LaserRenderer() {}

    public static void render(RenderLevelStageEvent event) {
        var connection = ClientConnection.current();
        if (connection == null || connection.visibility() <= 0) return;
        var lasers = BeamOcclusion.activeLasers();
        if (lasers.isEmpty()) return;
        var beamShader = FixtureLightShaders.laserBeam();
        var sheetShader = FixtureLightShaders.laserSheet();
        if (beamShader == null || sheetShader == null) return;

        var camera = event.getCamera().getPosition();
        var pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);
        FixtureLightShaders.enableAdditiveBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        try {
            var mat = pose.last().pose();

            RenderSystem.setShader(FixtureLightShaders::laserBeam);
            BufferBuilder beamBuffer = null;
            for (int i = 0; i < lasers.size(); i++) {
                var laser = lasers.get(i);
                var state = laser.state();
                int r = (state.color() >> 16) & 255, g = (state.color() >> 8) & 255, b = state.color() & 255;
                int a = (int) (255 * Math.clamp(state.brightness(), 0, 1));
                if (a <= 0) continue;
                double halfWidth = Math.clamp(state.thickness() * 0.75, 0.014, 0.55);
                var origin = laser.origin();
                var dirs = laser.dirs();
                var lengths = laser.lengths();
                var hits = laser.hitFlags();
                var normals = laser.hitNormals();

                if (!state.laserSheet() || dirs.length < 2 || state.fanAngle() < 0.5) {
                    if (beamBuffer == null) beamBuffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
                    for (int k = 0; k < dirs.length; k++) {
                        double len = lengths[k];
                        if (len <= 0.01) continue;
                        var end = origin.add(dirs[k].scale(len));
                        emitRibbon(beamBuffer, mat, camera, origin, end, dirs[k], halfWidth, hits[k], r, g, b, a);
                        if (hits[k] && normals[k] != null) {
                            emitHitDot(beamBuffer, mat, end, normals[k], Math.clamp(state.thickness() * 1.35, 0.032, 0.42), r, g, b, a);
                        }
                    }
                } else {
                    if (beamBuffer == null) beamBuffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
                    double edgeHalfW = Math.clamp(state.thickness() * 0.55, 0.012, 0.35);
                    int edgeAlpha = Math.max(1, (int) (a * 0.72));
                    int lastIdx = dirs.length - 1;
                    if (lengths[0] > 0.01) {
                        emitRibbon(beamBuffer, mat, camera, origin, origin.add(dirs[0].scale(lengths[0])),
                                dirs[0], edgeHalfW, hits[0], r, g, b, edgeAlpha);
                    }
                    if (lengths[lastIdx] > 0.01) {
                        emitRibbon(beamBuffer, mat, camera, origin, origin.add(dirs[lastIdx].scale(lengths[lastIdx])),
                                dirs[lastIdx], edgeHalfW, hits[lastIdx], r, g, b, edgeAlpha);
                    }

                    double cutHalfW = Math.clamp(state.thickness() * 0.75, 0.018, 0.28);
                    double dotRad = Math.clamp(state.thickness() * 1.10, 0.025, 0.35);
                    for (int k = 0; k < dirs.length; k++) {
                        if (!hits[k] || normals[k] == null) continue;
                        var p0 = origin.add(dirs[k].scale(lengths[k]));
                        emitHitDot(beamBuffer, mat, p0, normals[k], dotRad, r, g, b, a);
                        if (k + 1 < dirs.length && hits[k + 1] && normals[k + 1] != null && normals[k].dot(normals[k + 1]) > 0.9) {
                            var p1 = origin.add(dirs[k + 1].scale(lengths[k + 1]));
                            if (p0.distanceToSqr(p1) < 25.0 && Math.abs(p1.subtract(p0).dot(normals[k])) < 0.08) {
                                emitSurfaceLine(beamBuffer, mat, p0, p1, normals[k], cutHalfW, r, g, b, a);
                            }
                        }
                    }
                }
            }
            if (beamBuffer != null) {
                var mesh = beamBuffer.build();
                if (mesh != null) BufferUploader.drawWithShader(mesh);
            }

            RenderSystem.setShader(FixtureLightShaders::laserSheet);
            var sheetParamsUniform = sheetShader.getUniform("SheetParams");
            for (int i = 0; i < lasers.size(); i++) {
                var laser = lasers.get(i);
                var state = laser.state();
                if (!state.laserSheet() || laser.dirs().length < 2 || state.fanAngle() < 0.5) continue;
                int a = (int) (255 * Math.clamp(state.brightness(), 0, 1));
                if (a <= 0) continue;
                int r = (state.color() >> 16) & 255, g = (state.color() >> 8) & 255, b = state.color() & 255;
                if (sheetParamsUniform != null) {
                    sheetParamsUniform.set(
                            (float) Math.max(2, state.beamCount()),
                            (float) Math.toRadians(state.fanAngle()),
                            (float) Math.clamp(state.thickness(), 0.01, 0.5),
                            (float) Math.max(1.0, state.length()));
                }
                var origin = laser.origin();
                var dirs = laser.dirs();
                var lengths = laser.lengths();
                var hits = laser.hitFlags();
                var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
                int count = dirs.length;
                for (int k = 0; k < count - 1; k++) {
                    double len0 = lengths[k], len1 = lengths[k + 1];
                    if (len0 <= 0.01 && len1 <= 0.01) continue;
                    float fLen0 = (float) Math.max(0.01, len0);
                    float fLen1 = (float) Math.max(0.01, len1);
                    float u0 = (float) k / (count - 1);
                    float u1 = (float) (k + 1) / (count - 1);
                    float sign = (hits[k] && hits[k + 1]) ? -1.0f : 1.0f;
                    var p0 = origin.add(dirs[k].scale(len0));
                    var p1 = origin.add(dirs[k + 1].scale(len1));
                    float ox = (float) origin.x, oy = (float) origin.y, oz = (float) origin.z;
                    buffer.addVertex(mat, ox, oy, oz).setUv(0f, 0f).setColor(r, g, b, a);
                    buffer.addVertex(mat, (float) p0.x, (float) p0.y, (float) p0.z).setUv(u0 * fLen0, sign * fLen0).setColor(r, g, b, a);
                    buffer.addVertex(mat, (float) p1.x, (float) p1.y, (float) p1.z).setUv(u1 * fLen1, sign * fLen1).setColor(r, g, b, a);
                }
                var mesh = buffer.build();
                if (mesh != null) BufferUploader.drawWithShader(mesh);
            }
        } finally {
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            pose.popPose();
        }
    }

    private static void emitRibbon(BufferBuilder buffer, Matrix4f mat, Vec3 camera, Vec3 origin, Vec3 end, Vec3 dir,
                                   double halfWidth, boolean hit, int r, int g, int b, int a) {
        double midX = (origin.x + end.x) * 0.5, midY = (origin.y + end.y) * 0.5, midZ = (origin.z + end.z) * 0.5;
        double vx = camera.x - midX, vy = camera.y - midY, vz = camera.z - midZ;
        double sx = dir.y * vz - dir.z * vy;
        double sy = dir.z * vx - dir.x * vz;
        double sz = dir.x * vy - dir.y * vx;
        double len = Math.sqrt(sx * sx + sy * sy + sz * sz);
        if (len < 1e-5) {
            var fallback = BeamFootprint.rightOf(dir);
            sx = fallback.x; sy = fallback.y; sz = fallback.z;
        } else {
            sx /= len; sy /= len; sz /= len;
        }
        double wx = sx * halfWidth, wy = sy * halfWidth, wz = sz * halfWidth;
        float u0 = hit ? 2.0f : 0.0f;
        float u1 = u0 + 1.0f;
        float ax = (float) (origin.x - wx), ay = (float) (origin.y - wy), az = (float) (origin.z - wz);
        float bx = (float) (origin.x + wx), by = (float) (origin.y + wy), bz = (float) (origin.z + wz);
        float cx = (float) (end.x + wx), cy = (float) (end.y + wy), cz = (float) (end.z + wz);
        float dx = (float) (end.x - wx), dy = (float) (end.y - wy), dz = (float) (end.z - wz);
        buffer.addVertex(mat, ax, ay, az).setUv(u0, -1f).setColor(r, g, b, a);
        buffer.addVertex(mat, bx, by, bz).setUv(u0, 1f).setColor(r, g, b, a);
        buffer.addVertex(mat, cx, cy, cz).setUv(u1, 1f).setColor(r, g, b, a);
        buffer.addVertex(mat, ax, ay, az).setUv(u0, -1f).setColor(r, g, b, a);
        buffer.addVertex(mat, cx, cy, cz).setUv(u1, 1f).setColor(r, g, b, a);
        buffer.addVertex(mat, dx, dy, dz).setUv(u1, -1f).setColor(r, g, b, a);
    }

    private static void emitHitDot(BufferBuilder buffer, Matrix4f mat, Vec3 hit, Vec3 normal, double radius, int r, int g, int b, int a) {
        var right = BeamFootprint.rightOf(normal).scale(radius);
        var up = normal.cross(right).normalize().scale(radius);
        var c = hit.add(normal.scale(0.01));
        float cx = (float) c.x, cy = (float) c.y, cz = (float) c.z;
        for (int i = 0; i < DOT_SIDES; i++) {
            int next = (i + 1) % DOT_SIDES;
            double c0 = DOT_COS[i], s0 = DOT_SIN[i];
            double c1 = DOT_COS[next], s1 = DOT_SIN[next];
            buffer.addVertex(mat, cx, cy, cz).setUv(2.0f, 0f).setColor(r, g, b, a);
            buffer.addVertex(mat, (float) (c.x + right.x * c0 + up.x * s0),
                    (float) (c.y + right.y * c0 + up.y * s0),
                    (float) (c.z + right.z * c0 + up.z * s0)).setUv(2.0f, 1f).setColor(r, g, b, a);
            buffer.addVertex(mat, (float) (c.x + right.x * c1 + up.x * s1),
                    (float) (c.y + right.y * c1 + up.y * s1),
                    (float) (c.z + right.z * c1 + up.z * s1)).setUv(2.0f, 1f).setColor(r, g, b, a);
        }
    }

    private static void emitSurfaceLine(BufferBuilder buffer, Matrix4f mat, Vec3 p0, Vec3 p1, Vec3 normal, double halfWidth, int r, int g, int b, int a) {
        var seg = p1.subtract(p0);
        var side = seg.cross(normal);
        double len = side.length();
        if (len < 1e-5) return;
        side = side.scale(halfWidth / len);
        var lift = normal.scale(0.01);
        var a0 = p0.add(lift).subtract(side);
        var b0 = p0.add(lift).add(side);
        var b1 = p1.add(lift).add(side);
        var a1 = p1.add(lift).subtract(side);
        buffer.addVertex(mat, (float) a0.x, (float) a0.y, (float) a0.z).setUv(2.0f, -1f).setColor(r, g, b, a);
        buffer.addVertex(mat, (float) b0.x, (float) b0.y, (float) b0.z).setUv(2.0f, 1f).setColor(r, g, b, a);
        buffer.addVertex(mat, (float) b1.x, (float) b1.y, (float) b1.z).setUv(2.0f, 1f).setColor(r, g, b, a);
        buffer.addVertex(mat, (float) a0.x, (float) a0.y, (float) a0.z).setUv(2.0f, -1f).setColor(r, g, b, a);
        buffer.addVertex(mat, (float) b1.x, (float) b1.y, (float) b1.z).setUv(2.0f, 1f).setColor(r, g, b, a);
        buffer.addVertex(mat, (float) a1.x, (float) a1.y, (float) a1.z).setUv(2.0f, -1f).setColor(r, g, b, a);
    }
}

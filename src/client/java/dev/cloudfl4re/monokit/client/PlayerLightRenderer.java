package dev.cloudfl4re.monokit.client;

import com.mojang.blaze3d.shaders.AbstractUniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.cloudfl4re.monokit.model.FixtureKind;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class PlayerLightRenderer {
    private static final double PANEL_MAX_RANGE = 5.5;
    private static final double PANEL_MAX_RANGE_SQ = PANEL_MAX_RANGE * PANEL_MAX_RANGE;
    private static final double SPOT_MAX_CAP_RADIUS = BeamFootprint.MAX_CAP_RADIUS;

    private static final ArrayList<CapturedPlayer> pool = new ArrayList<>();
    private static int capturedCount;
    private static boolean worldEntityPass;
    private static int nonLaserActiveState = -1;
    private static double activeMinX, activeMinY, activeMinZ;
    private static double activeMaxX, activeMaxY, activeMaxZ;

    private static final Vector3f TMP_ORIGIN = new Vector3f();
    private static final Vector3f TMP_DIR = new Vector3f();
    private static final Vector3f TMP_RIGHT = new Vector3f();
    private static final Vector3f TMP_UP = new Vector3f();
    private static final Vector3f TMP_VERTEX = new Vector3f();

    private PlayerLightRenderer() {}

    public static void beginFrame() {
        capturedCount = 0;
        nonLaserActiveState = -1;
        worldEntityPass = true;
    }

    public static void beginWorldEntities() {
        worldEntityPass = true;
    }

    public static void endWorldEntities() {
        worldEntityPass = false;
    }

    public static void clear() {
        pool.clear();
        capturedCount = 0;
        nonLaserActiveState = -1;
        worldEntityPass = false;
    }

    static boolean canCapture() {
        if (!worldEntityPass || IrisFixturePass.shadowPass()) return false;
        var connection = ClientConnection.current();
        if (connection == null || connection.visibility() <= 0) return false;
        if (Minecraft.getInstance().level == null) return false;
        if (nonLaserActiveState == -1) {
            nonLaserActiveState = detectActiveNonLaserLight() ? 1 : 0;
        }
        return nonLaserActiveState == 1;
    }

    static boolean isInActiveLightBounds(double x, double y, double z, double pad) {
        return x >= activeMinX - pad && x <= activeMaxX + pad
                && y >= activeMinY - pad && y <= activeMaxY + pad
                && z >= activeMinZ - pad && z <= activeMaxZ + pad;
    }

    private static boolean detectActiveNonLaserLight() {
        boolean any = false;
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (var fixture : ClientFixtures.all()) {
            var kind = fixture.kind();
            if (!kind.emitsLight() || kind == FixtureKind.LASER) continue;
            var state = FixtureAnimation.evaluate(fixture.id());
            if (state == null || state.brightness() <= 0.002) continue;
            double reach = (kind == FixtureKind.Q7 || kind == FixtureKind.LINE)
                    ? (PANEL_MAX_RANGE + 1.5)
                    : (state.length() + SPOT_MAX_CAP_RADIUS * BeamFootprint.HALO + 2.0);
            var pos = fixture.pos();
            double cx = pos.getX() + 0.5, cy = pos.getY() + 0.5, cz = pos.getZ() + 0.5;
            if (cx - reach < minX) minX = cx - reach;
            if (cy - reach < minY) minY = cy - reach;
            if (cz - reach < minZ) minZ = cz - reach;
            if (cx + reach > maxX) maxX = cx + reach;
            if (cy + reach > maxY) maxY = cy + reach;
            if (cz + reach > maxZ) maxZ = cz + reach;
            any = true;
        }
        if (any) {
            activeMinX = minX; activeMinY = minY; activeMinZ = minZ;
            activeMaxX = maxX; activeMaxY = maxY; activeMaxZ = maxZ;
        }
        return any;
    }

    static CapturedPlayer beginCapture(double worldX, double worldY, double worldZ, double bbHeight, double bbWidth) {
        CapturedPlayer slot;
        if (capturedCount < pool.size()) {
            slot = pool.get(capturedCount);
        } else {
            slot = new CapturedPlayer();
            pool.add(slot);
        }
        capturedCount++;
        slot.reset(worldX, worldY, worldZ, bbHeight, bbWidth);
        return slot;
    }

    public static void render(RenderLevelStageEvent event) {
        if (capturedCount == 0) return;
        var minecraft = Minecraft.getInstance();
        var level = minecraft.level;
        var viewEntity = minecraft.player;
        var shader = FixtureLightShaders.playerLight();
        var connection = ClientConnection.current();
        if (level == null || viewEntity == null || shader == null
                || connection == null || connection.visibility() <= 0) {
            capturedCount = 0;
            return;
        }

        var traces = BeamOcclusion.active();
        var panels = ClientFixtures.panels().values();
        var camera = event.getCamera().getPosition();
        var poseEntry = event.getPoseStack().last();
        var poseMat = poseEntry.pose();
        var normalMat = poseEntry.normal();

        var lightOriginU = shader.getUniform("LightOrigin");
        var lightDirU = shader.getUniform("LightDirection");
        var lightRightU = shader.getUniform("LightRight");
        var lightUpU = shader.getUniform("LightUp");
        var lightConeU = shader.getUniform("LightCone");
        var lightLenU = shader.getUniform("LightLength");
        var lightColorU = shader.getUniform("LightColor");

        var prevShader = RenderSystem.getShader();
        int prevTexture = RenderSystem.getShaderTexture(0);
        boolean[] stateBound = { false };
        try {
            for (int i = 0; i < capturedCount; i++) {
                var player = pool.get(i);
                if (player.partCount == 0) continue;
                renderPlayerLights(level, player, traces, panels, camera, poseEntry, poseMat, normalMat,
                        lightOriginU, lightDirU, lightRightU, lightUpU, lightConeU, lightLenU, lightColorU, stateBound);
            }
        } finally {
            if (stateBound[0]) {
                RenderSystem.polygonOffset(0.0f, 0.0f);
                RenderSystem.disablePolygonOffset();
                RenderSystem.enableCull();
                RenderSystem.depthMask(true);
                RenderSystem.defaultBlendFunc();
                RenderSystem.disableBlend();
                RenderSystem.setShader(() -> prevShader);
                RenderSystem.setShaderTexture(0, prevTexture);
            }
            capturedCount = 0;
        }
    }

    private static void ensureStateBound(boolean[] stateBound) {
        if (stateBound[0]) return;
        FixtureLightShaders.enableAdditiveBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableCull();
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(0.0f, -2.0f);
        RenderSystem.setShader(FixtureLightShaders::playerLight);
        stateBound[0] = true;
    }

    private static void renderPlayerLights(Level level, CapturedPlayer player,
                                           List<BeamOcclusion.Trace> traces,
                                           Collection<ClientFixture> panels,
                                           Vec3 camera, PoseStack.Pose poseEntry, Matrix4f poseMat, Matrix3f normalMat,
                                           AbstractUniform lightOriginU, AbstractUniform lightDirU,
                                           AbstractUniform lightRightU, AbstractUniform lightUpU,
                                           AbstractUniform lightConeU, AbstractUniform lightLenU,
                                           AbstractUniform lightColorU, boolean[] stateBound) {
        double px = player.worldX;
        double py = player.worldY;
        double pz = player.worldZ;
        double h = Math.max(0.4, player.bbHeight);
        double halfW = Math.max(0.25, player.bbWidth * 0.5);
        double bodySphereR = Math.hypot(halfW, h * 0.5) + 0.25;
        double centerY = py + h * 0.5;
        double sy0 = py + h * 0.22;
        double sy1 = py + h * 0.56;
        double sy2 = py + h * 0.84;

        for (int t = 0; t < traces.size(); t++) {
            var trace = traces.get(t);
            var state = trace.state();
            double brightness = state.brightness();
            if (brightness <= 0.002) continue;

            var origin = trace.origin();
            var direction = trace.direction();
            double aperture = trace.aperture();
            double maxLen = state.length();
            double tanHalf = trace.tanHalf();

            if (!spotlightBoundsIntersects(origin.x, origin.y, origin.z,
                    direction.x, direction.y, direction.z,
                    aperture, tanHalf, SPOT_MAX_CAP_RADIUS, maxLen,
                    px, centerY, pz, bodySphereR)) {
                continue;
            }

            BlockPos ignore = trace.fixturePos();
            int ignX = ignore.getX(), ignY = ignore.getY(), ignZ = ignore.getZ();
            int inCone = 0;
            int visible = 0;
            for (int k = 0; k < 3; k++) {
                double sy = k == 0 ? sy0 : (k == 1 ? sy1 : sy2);
                if (spotlightBoundsIntersects(origin.x, origin.y, origin.z,
                        direction.x, direction.y, direction.z,
                        aperture, tanHalf, SPOT_MAX_CAP_RADIUS, maxLen,
                        px, sy, pz, halfW + 0.15)) {
                    inCone++;
                    if (!BeamOcclusion.isOccluded(level, origin.x, origin.y, origin.z,
                            px, sy, pz, true, ignX, ignY, ignZ, false, 0, 0, 0)) {
                        visible++;
                    }
                }
            }
            double visFactor;
            if (inCone > 0) {
                if (visible == 0) continue;
                visFactor = 0.25 + 0.75 * ((double) visible / inCone);
            } else {
                if (BeamOcclusion.isOccluded(level, origin.x, origin.y, origin.z,
                        px, sy1, pz, true, ignX, ignY, ignZ, false, 0, 0, 0)) {
                    continue;
                }
                visFactor = 1.0;
            }

            ensureStateBound(stateBound);
            double ddx = direction.x, ddy = direction.y, ddz = direction.z;
            double rrx, rry, rrz;
            if (Math.abs(ddy) > 0.98) {
                rrx = 0.0; rry = ddz; rrz = -ddy;
            } else {
                rrx = -ddz; rry = 0.0; rrz = ddx;
            }
            double rrLen = Math.sqrt(rrx * rrx + rry * rry + rrz * rrz);
            if (rrLen > 1e-9) { rrx /= rrLen; rry /= rrLen; rrz /= rrLen; }
            double uux = ddy * rrz - ddz * rry;
            double uuy = ddz * rrx - ddx * rrz;
            double uuz = ddx * rry - ddy * rrx;
            double uuLen = Math.sqrt(uux * uux + uuy * uuy + uuz * uuz);
            if (uuLen > 1e-9) { uux /= uuLen; uuy /= uuLen; uuz /= uuLen; }

            TMP_ORIGIN.set((float) (origin.x - camera.x), (float) (origin.y - camera.y), (float) (origin.z - camera.z));
            poseMat.transformPosition(TMP_ORIGIN);
            setNormalizedDir(normalMat, ddx, ddy, ddz, TMP_DIR);
            setNormalizedDir(normalMat, rrx, rry, rrz, TMP_RIGHT);
            setNormalizedDir(normalMat, uux, uuy, uuz, TMP_UP);

            if (lightOriginU != null) lightOriginU.set(TMP_ORIGIN.x, TMP_ORIGIN.y, TMP_ORIGIN.z);
            if (lightDirU != null) lightDirU.set(TMP_DIR.x, TMP_DIR.y, TMP_DIR.z);
            if (lightRightU != null) lightRightU.set(TMP_RIGHT.x, TMP_RIGHT.y, TMP_RIGHT.z);
            if (lightUpU != null) lightUpU.set(TMP_UP.x, TMP_UP.y, TMP_UP.z);
            if (lightConeU != null) lightConeU.set((float) aperture, (float) tanHalf, (float) SPOT_MAX_CAP_RADIUS, 0.0f);
            if (lightLenU != null) lightLenU.set((float) maxLen);
            if (lightColorU != null) {
                int c = state.color();
                lightColorU.set(((c >> 16) & 255) / 255f, ((c >> 8) & 255) / 255f, (c & 255) / 255f,
                        (float) (brightness * visFactor));
            }
            drawCapturedPlayer(player, poseEntry);
        }

        double quickRange = PANEL_MAX_RANGE + bodySphereR + 1.0;
        for (var fixture : panels) {
            var pos = fixture.pos();
            double qdx = (pos.getX() + 0.5) - px;
            double qdy = (pos.getY() + 0.5) - centerY;
            double qdz = (pos.getZ() + 0.5) - pz;
            if (qdx * qdx + qdy * qdy + qdz * qdz > quickRange * quickRange) continue;

            var state = FixtureAnimation.evaluate(fixture.id());
            if (state == null || state.brightness() <= 0.002) continue;
            var origin = PanelWashMeshes.lightWorldOrigin(fixture, level);
            var forwardDir = PanelWashMeshes.facingDirection(fixture.facing());
            double fx = forwardDir.getStepX(), fy = forwardDir.getStepY(), fz = forwardDir.getStepZ();
            if (!panelBoundsIntersects(origin.x, origin.y, origin.z, fx, fy, fz,
                    px, centerY, pz, bodySphereR)) {
                continue;
            }

            int pxIgn = pos.getX(), pyIgn = pos.getY(), pzIgn = pos.getZ();
            int visible = 0;
            if (!BeamOcclusion.isOccluded(level, origin.x, origin.y, origin.z, px, sy0, pz, true, pxIgn, pyIgn, pzIgn, false, 0, 0, 0)) visible++;
            if (!BeamOcclusion.isOccluded(level, origin.x, origin.y, origin.z, px, sy1, pz, true, pxIgn, pyIgn, pzIgn, false, 0, 0, 0)) visible++;
            if (!BeamOcclusion.isOccluded(level, origin.x, origin.y, origin.z, px, sy2, pz, true, pxIgn, pyIgn, pzIgn, false, 0, 0, 0)) visible++;
            if (visible == 0) continue;
            double visFactor = 0.25 + 0.75 * (visible / 3.0);

            ensureStateBound(stateBound);
            TMP_ORIGIN.set((float) (origin.x - camera.x), (float) (origin.y - camera.y), (float) (origin.z - camera.z));
            poseMat.transformPosition(TMP_ORIGIN);
            setNormalizedDir(normalMat, fx, fy, fz, TMP_DIR);

            if (lightOriginU != null) lightOriginU.set(TMP_ORIGIN.x, TMP_ORIGIN.y, TMP_ORIGIN.z);
            if (lightDirU != null) lightDirU.set(TMP_DIR.x, TMP_DIR.y, TMP_DIR.z);
            if (lightRightU != null) lightRightU.set(1f, 0f, 0f);
            if (lightUpU != null) lightUpU.set(0f, 1f, 0f);
            if (lightConeU != null) lightConeU.set(0f, 0f, 0f, 1.0f);
            if (lightLenU != null) lightLenU.set((float) PANEL_MAX_RANGE);
            if (lightColorU != null) {
                int c = state.color();
                lightColorU.set(((c >> 16) & 255) / 255f, ((c >> 8) & 255) / 255f, (c & 255) / 255f,
                        (float) (state.brightness() * visFactor));
            }
            drawCapturedPlayer(player, poseEntry);
        }
    }

    private static void setNormalizedDir(Matrix3f normalMat, double vx, double vy, double vz, Vector3f out) {
        out.set((float) vx, (float) vy, (float) vz);
        normalMat.transform(out);
        if (out.lengthSquared() > 1e-6f) out.normalize();
    }

    private static void drawCapturedPlayer(CapturedPlayer player, PoseStack.Pose poseEntry) {
        for (int p = 0; p < player.partCount; p++) {
            var part = player.parts.get(p);
            int verts = part.vertexCount & ~3;
            if (verts < 4 || part.texture == null) continue;
            if (!player.transformed) part.transform(poseEntry, verts);
            RenderSystem.setShaderTexture(0, part.texture);
            BufferBuilder buffer = Tesselator.getInstance().begin(
                    VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
            float[] pos = part.pos;
            float[] uv = part.uv;
            float[] norm = part.norm;
            int[] col = part.color;
            for (int v = 0; v < verts; v++) {
                int pIdx = v * 3;
                int uIdx = v * 2;
                buffer.addVertex(pos[pIdx], pos[pIdx + 1], pos[pIdx + 2])
                        .setUv(uv[uIdx], uv[uIdx + 1])
                        .setColor(col[v])
                        .setNormal(norm[pIdx], norm[pIdx + 1], norm[pIdx + 2]);
            }
            var mesh = buffer.build();
            if (mesh != null) BufferUploader.drawWithShader(mesh);
        }
        player.transformed = true;
    }

    public static boolean spotlightBoundsIntersects(double originX, double originY, double originZ,
                                                    double dirX, double dirY, double dirZ,
                                                    double aperture, double tanHalf, double maxCapRadius,
                                                    double maxLength, double px, double py, double pz, double pad) {
        double vx = px - originX, vy = py - originY, vz = pz - originZ;
        double axial = vx * dirX + vy * dirY + vz * dirZ;
        if (axial < -pad || axial > maxLength + pad) return false;
        double perpSq = Math.max(0.0, (vx * vx + vy * vy + vz * vz) - axial * axial);
        double clampedAxial = Math.clamp(axial, 0.0, maxLength);
        double localR = Math.clamp(aperture + clampedAxial * tanHalf, 0.025, maxCapRadius);
        double limit = localR * BeamFootprint.HALO + pad;
        return perpSq <= limit * limit;
    }

    public static boolean panelBoundsIntersects(double originX, double originY, double originZ,
                                                double fwdX, double fwdY, double fwdZ,
                                                double px, double py, double pz, double pad) {
        double vx = px - originX, vy = py - originY, vz = pz - originZ;
        double distSq = vx * vx + vy * vy + vz * vz;
        double limit = PANEL_MAX_RANGE + pad;
        if (distSq > limit * limit) return false;
        double fwdDist = vx * fwdX + vy * fwdY + vz * fwdZ;
        return fwdDist >= -pad - 0.8;
    }

    public static double spotlightCoverage(double originX, double originY, double originZ,
                                           double dirX, double dirY, double dirZ,
                                           double rightX, double rightY, double rightZ,
                                           double upX, double upY, double upZ,
                                           double aperture, double tanHalf, double maxCapRadius,
                                           double maxLength, double px, double py, double pz) {
        double vx = px - originX, vy = py - originY, vz = pz - originZ;
        double axial = vx * dirX + vy * dirY + vz * dirZ;
        double zNorm = axial / maxLength;
        if (zNorm < 0.0 || zNorm > 1.0) return 0.0;
        double localR = Math.clamp(aperture + Math.max(axial, 0.0) * tanHalf, 0.025, maxCapRadius);
        double rx = (vx * rightX + vy * rightY + vz * rightZ) / localR;
        double ry = (vx * upX + vy * upY + vz * upZ) / localR;
        double r = Math.hypot(rx, ry);
        return BeamFootprint.radialCoverage(r) * BeamFootprint.rangeFade(zNorm);
    }

    public static double panelCoverage(double originX, double originY, double originZ,
                                       double fwdX, double fwdY, double fwdZ,
                                       double px, double py, double pz) {
        double vx = px - originX, vy = py - originY, vz = pz - originZ;
        double distSq = vx * vx + vy * vy + vz * vz;
        if (distSq > PANEL_MAX_RANGE_SQ) return 0.0;
        double dist = Math.sqrt(Math.max(distSq, 1e-6));
        double fwd = (vx * fwdX + vy * fwdY + vz * fwdZ) / dist;
        double hemi = smoothstep(-0.14, 0.40, fwd);
        if (hemi <= 0.001) return 0.0;
        double atten = (1.0 / (1.0 + 0.50 * distSq)) * (1.0 - smoothstep(3.0, PANEL_MAX_RANGE, dist));
        return hemi * atten * 0.42;
    }

    public static double directionalShade(double ndl) {
        double wrapped = Math.clamp(ndl * 0.5 + 0.5, 0.0, 1.0);
        return 0.16 + 0.84 * Math.pow(wrapped, 1.35);
    }

    private static double smoothstep(double edge0, double edge1, double x) {
        double t = Math.clamp((x - edge0) / (edge1 - edge0), 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    static final class CapturedPlayer {
        double worldX, worldY, worldZ, bbHeight, bbWidth;
        final ArrayList<CapturedPart> parts = new ArrayList<>();
        int partCount;
        boolean transformed;

        void reset(double worldX, double worldY, double worldZ, double bbHeight, double bbWidth) {
            this.worldX = worldX;
            this.worldY = worldY;
            this.worldZ = worldZ;
            this.bbHeight = bbHeight;
            this.bbWidth = bbWidth;
            this.partCount = 0;
            this.transformed = false;
        }

        CapturedPart beginPart(ResourceLocation texture) {
            CapturedPart part;
            if (partCount < parts.size()) {
                part = parts.get(partCount);
            } else {
                part = new CapturedPart();
                parts.add(part);
            }
            partCount++;
            part.reset(texture);
            return part;
        }
    }

    static final class CapturedPart implements VertexConsumer {
        private static final int INITIAL_CAP = 320;
        ResourceLocation texture;
        float[] pos = new float[INITIAL_CAP * 3];
        float[] uv = new float[INITIAL_CAP * 2];
        float[] norm = new float[INITIAL_CAP * 3];
        int[] color = new int[INITIAL_CAP];
        int vertexCount;

        private boolean pending;
        private float px, py, pz, pu, pv, nx, ny, nz;
        private int argb;

        void reset(ResourceLocation texture) {
            this.texture = texture;
            this.vertexCount = 0;
            this.pending = false;
        }

        void finish() {
            flushPending();
        }

        void transform(PoseStack.Pose pose, int vertices) {
            var matrix = pose.pose();
            for (int i = 0; i < vertices * 3; i += 3) {
                matrix.transformPosition(pos[i], pos[i + 1], pos[i + 2], TMP_VERTEX);
                pos[i] = TMP_VERTEX.x;
                pos[i + 1] = TMP_VERTEX.y;
                pos[i + 2] = TMP_VERTEX.z;
                pose.transformNormal(norm[i], norm[i + 1], norm[i + 2], TMP_VERTEX);
                norm[i] = TMP_VERTEX.x;
                norm[i + 1] = TMP_VERTEX.y;
                norm[i + 2] = TMP_VERTEX.z;
            }
        }

        private void flushPending() {
            if (!pending) return;
            append(px, py, pz, argb, pu, pv, nx, ny, nz);
            pending = false;
        }

        private void append(float x, float y, float z, int argbColor, float u, float v, float nX, float nY, float nZ) {
            if (vertexCount >= color.length) {
                int nextCap = color.length * 2;
                pos = Arrays.copyOf(pos, nextCap * 3);
                uv = Arrays.copyOf(uv, nextCap * 2);
                norm = Arrays.copyOf(norm, nextCap * 3);
                color = Arrays.copyOf(color, nextCap);
            }
            int pIdx = vertexCount * 3;
            int uIdx = vertexCount * 2;
            pos[pIdx] = x;
            pos[pIdx + 1] = y;
            pos[pIdx + 2] = z;
            uv[uIdx] = u;
            uv[uIdx + 1] = v;
            norm[pIdx] = nX;
            norm[pIdx + 1] = nY;
            norm[pIdx + 2] = nZ;
            color[vertexCount] = argbColor;
            vertexCount++;
        }

        @Override
        public void addVertex(float x, float y, float z, int color, float u, float v,
                              int overlay, int light, float normalX, float normalY, float normalZ) {
            flushPending();
            append(x, y, z, color, u, v, normalX, normalY, normalZ);
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            flushPending();
            this.px = x;
            this.py = y;
            this.pz = z;
            this.pu = 0f;
            this.pv = 0f;
            this.nx = 0f;
            this.ny = 1f;
            this.nz = 0f;
            this.argb = 0xFFFFFFFF;
            this.pending = true;
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            this.argb = FastColor.ARGB32.color(alpha, red, green, blue);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            this.pu = u;
            this.pv = v;
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float normalX, float normalY, float normalZ) {
            this.nx = normalX;
            this.ny = normalY;
            this.nz = normalZ;
            return this;
        }
    }
}

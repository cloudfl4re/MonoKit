package dev.cloudfl4re.monokit.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.cloudfl4re.monokit.items.FixturePlacement;
import dev.cloudfl4re.monokit.model.FixtureKind;
import java.util.HashMap;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.data.ModelData;

public final class PanelWashMeshes {
    private static final long CACHE_TTL_BASE_TICKS = 80;
    private static final int CACHE_TTL_JITTER_TICKS = 40;
    private static final int FORWARD_RANGE = 4;
    private static final int LATERAL_RANGE = 2;
    private static final int VERTICAL_RANGE = 2;
    private static final double MAX_FACE_DIST_SQ = 4.45 * 4.45;
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final HashMap<UUID, Patch> meshes = new HashMap<>();
    private static final BlockPos.MutableBlockPos MUTABLE_POS = new BlockPos.MutableBlockPos();
    private static final BlockPos.MutableBlockPos NEIGHBOR_POS = new BlockPos.MutableBlockPos();
    private static final RandomSource RANDOM = RandomSource.create(0);
    private static final float[] PX_SCRATCH = new float[4];
    private static final float[] PY_SCRATCH = new float[4];
    private static final float[] PZ_SCRATCH = new float[4];
    private static final float[] PU_SCRATCH = new float[4];
    private static final float[] PV_SCRATCH = new float[4];
    private static long frameCounter;

    private PanelWashMeshes() {}

    static long nextFrame() {
        return ++frameCounter;
    }

    static final class BuildBudget {
        private static final int MAX_INITIAL_BUILDS = 2;
        private static final int MAX_REFRESH_BUILDS = 1;
        private static final int MAX_VERIFY_CHECKS = 4;
        private static final long TIME_BUDGET_NS = 400_000L;
        private long deadlineNs;
        private int initialBuilds;
        private int refreshBuilds;
        private int verifyChecks;

        void reset() {
            deadlineNs = System.nanoTime() + TIME_BUDGET_NS;
            initialBuilds = 0;
            refreshBuilds = 0;
            verifyChecks = 0;
        }

        boolean canBuild(boolean isInitial) {
            if (isInitial) {
                return initialBuilds < MAX_INITIAL_BUILDS && (initialBuilds == 0 || System.nanoTime() < deadlineNs);
            }
            return refreshBuilds < MAX_REFRESH_BUILDS && System.nanoTime() < deadlineNs;
        }

        boolean canVerify() {
            return verifyChecks < MAX_VERIFY_CHECKS && System.nanoTime() < deadlineNs;
        }

        void consumeBuild(boolean isInitial) {
            if (isInitial) initialBuilds++;
            else refreshBuilds++;
        }

        void consumeVerify() {
            verifyChecks++;
        }

        int totalConsumed() {
            return initialBuilds + refreshBuilds + verifyChecks;
        }
    }

    public static void retain(Set<UUID> ids) {
        var iterator = meshes.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (!ids.contains(entry.getKey())) {
                entry.getValue().close();
                iterator.remove();
            }
        }
    }

    public static void clear() {
        for (var patch : meshes.values()) patch.close();
        meshes.clear();
    }

    static Direction facingDirection(String facing) {
        if (facing == null) return Direction.NORTH;
        return switch (facing) {
            case "east" -> Direction.EAST;
            case "south" -> Direction.SOUTH;
            case "west" -> Direction.WEST;
            default -> Direction.NORTH;
        };
    }

    static Vec3 lightWorldOrigin(ClientFixture fixture, Level level) {
        var pos = fixture.pos();
        var cached = meshes.get(fixture.id());
        if (cached != null && cached.anchorX == pos.getX() && cached.anchorY == pos.getY() && cached.anchorZ == pos.getZ()) {
            return new Vec3(cached.anchorX + cached.lightRelX, cached.anchorY + cached.lightRelY, cached.anchorZ + cached.lightRelZ);
        }
        var forward = facingDirection(fixture.facing());
        BlockState fixtureState = level != null ? BeamOcclusion.getBlockStateFast(level, pos.getX(), pos.getY(), pos.getZ()) : null;
        var mount = FixturePlacement.Mount.FLOOR;
        boolean vertical = false;
        var slot = FixturePlacement.LineSlot.BOTTOM;
        if (fixtureState != null) {
            vertical = fixtureState.hasProperty(FixturePlacement.VERTICAL) && fixtureState.getValue(FixturePlacement.VERTICAL);
            if (fixtureState.hasProperty(FixturePlacement.MOUNT)) mount = fixtureState.getValue(FixturePlacement.MOUNT);
            if (fixtureState.hasProperty(FixturePlacement.SLOT)) slot = fixtureState.getValue(FixturePlacement.SLOT);
        }
        return lightWorldOrigin(fixture.kind(), pos, forward, mount, vertical, slot);
    }

    private static Vec3 lightWorldOrigin(FixtureKind kind, BlockPos pos, Direction forward,
                                         FixturePlacement.Mount mount, boolean vertical, FixturePlacement.LineSlot slot) {
        int fx = forward.getStepX(), fz = forward.getStepZ();
        int rx = -fz, rz = fx;
        double forwardOff;
        double lateralOff = 0.0;
        double lightRelY;
        if (kind == FixtureKind.LINE) {
            forwardOff = mount == FixturePlacement.Mount.WALL ? (0.0883 - FixturePlacement.LINE_WALL_DZ) : 0.0883;
            if (vertical) {
                lightRelY = 0.50;
                lateralOff = switch (slot) {
                    case BOTTOM -> -FixturePlacement.LINE_VERT_SHIFT;
                    case TOP -> FixturePlacement.LINE_VERT_SHIFT;
                    case MIDDLE -> 0.0;
                };
            } else if (mount == FixturePlacement.Mount.CEILING) {
                lightRelY = 0.1415 + FixturePlacement.LINE_CEILING_DY;
            } else {
                lightRelY = 0.1415 + switch (slot) {
                    case BOTTOM -> 0.0;
                    case MIDDLE -> FixturePlacement.LINE_MIDDLE_DY;
                    case TOP -> FixturePlacement.LINE_TOP_DY;
                };
            }
        } else {
            forwardOff = mount == FixturePlacement.Mount.WALL ? (0.0627 - FixturePlacement.Q7_WALL_DZ) : 0.0627;
            if (vertical) {
                lightRelY = 0.50;
            } else if (mount == FixturePlacement.Mount.WALL) {
                lightRelY = 0.3828 + FixturePlacement.Q7_WALL_DY;
            } else if (mount == FixturePlacement.Mount.CEILING) {
                lightRelY = 0.3828 + FixturePlacement.Q7_CEILING_DY;
            } else {
                lightRelY = 0.3828;
            }
        }
        return new Vec3(
                pos.getX() + 0.5 + fx * forwardOff + rx * lateralOff,
                pos.getY() + lightRelY,
                pos.getZ() + 0.5 + fz * forwardOff + rz * lateralOff);
    }

    private static int readStateTag(Level level, BlockPos pos) {
        BlockState fixtureState = BeamOcclusion.getBlockStateFast(level, pos.getX(), pos.getY(), pos.getZ());
        if (fixtureState == null) return 0;
        boolean vertical = fixtureState.hasProperty(FixturePlacement.VERTICAL) && fixtureState.getValue(FixturePlacement.VERTICAL);
        var mount = fixtureState.hasProperty(FixturePlacement.MOUNT)
                ? fixtureState.getValue(FixturePlacement.MOUNT)
                : FixturePlacement.Mount.FLOOR;
        var slot = fixtureState.hasProperty(FixturePlacement.SLOT)
                ? fixtureState.getValue(FixturePlacement.SLOT)
                : FixturePlacement.LineSlot.BOTTOM;
        return (vertical ? 1 : 0) | (mount.ordinal() << 1) | (slot.ordinal() << 3);
    }

    private static long computeWorldSignature(Level level, int anchorX, int anchorY, int anchorZ, int fx, int fz, int rx, int rz) {
        long h = 0x9E3779B97F4A7C15L;
        for (int df = 0; df <= FORWARD_RANGE; df++) {
            for (int dl = -LATERAL_RANGE; dl <= LATERAL_RANGE; dl++) {
                int bx = anchorX + fx * df + rx * dl;
                int bz = anchorZ + fz * df + rz * dl;
                for (int dy = -VERTICAL_RANGE; dy <= VERTICAL_RANGE; dy++) {
                    if (df == 0 && dl == 0 && dy == 0) continue;
                    int by = anchorY + dy;
                    BlockState state = BeamOcclusion.getBlockStateFast(level, bx, by, bz);
                    if (state == null || state.isAir()) continue;
                    long v = ((long) System.identityHashCode(state) << 18)
                            ^ ((long) (df + 1) << 12)
                            ^ ((long) (dl + 8) << 6)
                            ^ (dy + 8);
                    h = (h ^ v) * 0xBF58476D1CE4E5B9L;
                }
            }
        }
        return h;
    }

    static byte classify(ClientFixture fixture, Patch[] outCached) {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            outCached[0] = null;
            return 0;
        }
        var pos = fixture.pos();
        var forward = facingDirection(fixture.facing());
        int stateTag = readStateTag(level, pos);
        var cached = meshes.get(fixture.id());
        outCached[0] = cached;
        boolean samePlacement = cached != null
                && cached.anchorX == pos.getX() && cached.anchorY == pos.getY() && cached.anchorZ == pos.getZ()
                && cached.forward == forward && cached.stateTag == stateTag;
        if (!samePlacement) return 2;
        return level.getGameTime() < cached.expiresAt ? (byte) 0 : (byte) 1;
    }

    static Patch get(ClientFixture fixture, BuildBudget budget) {
        var minecraft = Minecraft.getInstance();
        var level = minecraft.level;
        var player = minecraft.player;
        if (level == null || player == null) return null;

        var id = fixture.id();
        var pos = fixture.pos();
        var forward = facingDirection(fixture.facing());
        BlockState fixtureState = BeamOcclusion.getBlockStateFast(level, pos.getX(), pos.getY(), pos.getZ());
        int stateTag = 0;
        var mount = FixturePlacement.Mount.FLOOR;
        boolean vertical = false;
        var slot = FixturePlacement.LineSlot.BOTTOM;
        if (fixtureState != null) {
            vertical = fixtureState.hasProperty(FixturePlacement.VERTICAL) && fixtureState.getValue(FixturePlacement.VERTICAL);
            if (fixtureState.hasProperty(FixturePlacement.MOUNT)) mount = fixtureState.getValue(FixturePlacement.MOUNT);
            if (fixtureState.hasProperty(FixturePlacement.SLOT)) slot = fixtureState.getValue(FixturePlacement.SLOT);
            stateTag = (vertical ? 1 : 0) | (mount.ordinal() << 1) | (slot.ordinal() << 3);
        }
        long tick = level.getGameTime();
        long ttl = CACHE_TTL_BASE_TICKS + Math.floorMod(id.hashCode(), CACHE_TTL_JITTER_TICKS);
        var cached = meshes.get(id);
        boolean samePlacement = cached != null
                && cached.anchorX == pos.getX() && cached.anchorY == pos.getY() && cached.anchorZ == pos.getZ()
                && cached.forward == forward && cached.stateTag == stateTag;
        if (samePlacement && tick < cached.expiresAt) {
            return cached;
        }

        int anchorX = pos.getX(), anchorY = pos.getY(), anchorZ = pos.getZ();
        int fx = forward.getStepX(), fz = forward.getStepZ();
        int rx = -fz, rz = fx;
        long worldSig = 0L;
        boolean sigComputed = false;
        if (samePlacement) {
            if (budget != null && !budget.canVerify()) {
                return cached;
            }
            if (budget != null) budget.consumeVerify();
            worldSig = computeWorldSignature(level, anchorX, anchorY, anchorZ, fx, fz, rx, rz);
            sigComputed = true;
            if (worldSig == cached.worldSignature) {
                cached.expiresAt = tick + ttl;
                return cached;
            }
        }

        boolean isInitial = !samePlacement;
        if (budget != null && !budget.canBuild(isInitial)) {
            return samePlacement ? cached : null;
        }
        if (budget != null) budget.consumeBuild(isInitial);

        var lightVec = lightWorldOrigin(fixture.kind(), pos, forward, mount, vertical, slot);
        double lightX = lightVec.x;
        double lightY = lightVec.y;
        double lightZ = lightVec.z;
        double lightRelX = lightX - anchorX;
        double lightRelY = lightY - anchorY;
        double lightRelZ = lightZ - anchorZ;

        var mutablePos = MUTABLE_POS;
        var neighborPos = NEIGHBOR_POS;
        var random = RANDOM;
        var blockRenderer = minecraft.getBlockRenderer();
        SurfaceLightMeshes.syncMissingModelMarker(blockRenderer);
        var blockColors = minecraft.getBlockColors();
        var modelDataManager = level.getModelDataManager();

        long builtSig = 0x9E3779B97F4A7C15L;
        BufferBuilder buffer = null;
        int triangles = 0;
        for (int df = 0; df <= FORWARD_RANGE; df++) {
            for (int dl = -LATERAL_RANGE; dl <= LATERAL_RANGE; dl++) {
                int bx = anchorX + fx * df + rx * dl;
                int bz = anchorZ + fz * df + rz * dl;
                for (int dy = -VERTICAL_RANGE; dy <= VERTICAL_RANGE; dy++) {
                    if (df == 0 && dl == 0 && dy == 0) continue;
                    int by = anchorY + dy;
                    BlockState state = BeamOcclusion.getBlockStateFast(level, bx, by, bz);
                    if (state == null || state.isAir()) continue;
                    if (!sigComputed) {
                        long v = ((long) System.identityHashCode(state) << 18)
                                ^ ((long) (df + 1) << 12)
                                ^ ((long) (dl + 8) << 6)
                                ^ (dy + 8);
                        builtSig = (builtSig ^ v) * 0xBF58476D1CE4E5B9L;
                    }
                    if (state.getRenderShape() != RenderShape.MODEL) continue;

                    mutablePos.set(bx, by, bz);
                    boolean opaqueFullCube = state.isSolidRender(level, mutablePos);
                    ModelData beData = modelDataManager.getAt(mutablePos);
                    boolean hasBeData = beData != null && beData != ModelData.EMPTY;
                    SurfaceLightMeshes.StateQuads sq = hasBeData
                            ? null
                            : SurfaceLightMeshes.getOrBuildStateQuads(state, opaqueFullCube, blockRenderer, random);
                    if (!hasBeData && sq.empty) continue;

                    for (int d = 0; d < DIRECTIONS.length; d++) {
                        Direction dir = DIRECTIONS[d];
                        int nx = dir.getStepX(), ny = dir.getStepY(), nz = dir.getStepZ();
                        BlockState neighbor = BeamOcclusion.getBlockStateFast(level, bx + nx, by + ny, bz + nz);
                        if (neighbor != null && !neighbor.isAir()
                                && neighbor.isSolidRender(level, neighborPos.set(bx + nx, by + ny, bz + nz))) {
                            continue;
                        }

                        double fcX = bx + 0.5 + nx * 0.5;
                        double fcY = by + 0.5 + ny * 0.5;
                        double fcZ = bz + 0.5 + nz * 0.5;
                        double toLX = lightX - fcX, toLY = lightY - fcY, toLZ = lightZ - fcZ;
                        double distSq = toLX * toLX + toLY * toLY + toLZ * toLZ;
                        if (distSq > MAX_FACE_DIST_SQ || distSq < 1e-4) continue;
                        double dist = Math.sqrt(distSq);

                        double ndl = (nx * toLX + ny * toLY + nz * toLZ) / dist;
                        if (ndl <= 0.04) continue;

                        double fwdDot = -(toLX * fx + toLZ * fz) / dist;
                        if (fwdDot < -0.18) continue;

                        if (BeamOcclusion.isOccluded(level, lightX, lightY, lightZ,
                                fcX + nx * 0.05, fcY + ny * 0.05, fcZ + nz * 0.05,
                                true, anchorX, anchorY, anchorZ, true, bx, by, bz)) {
                            continue;
                        }

                        float shade = (float) Math.clamp(0.18 + 0.82 * ndl, 0.18, 1.0);
                        if (!hasBeData) {
                            int qCount = sq.count[d];
                            if (qCount == 0) continue;
                            if (buffer == null) {
                                buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
                            }
                            float[] verts = sq.verts[d];
                            int[] meta = sq.meta[d];
                            float offX = nx * 0.003f, offY = ny * 0.003f, offZ = nz * 0.003f;
                            float relX = (bx - anchorX) + offX;
                            float relY = (by - anchorY) + offY;
                            float relZ = (bz - anchorZ) + offZ;
                            for (int q = 0; q < qCount; q++) {
                                int tintIdx = (meta[q] >>> 1) - 1;
                                int tint = tintIdx >= 0 ? blockColors.getColor(state, level, mutablePos, tintIdx) : 0xffffff;
                                int r = Math.clamp(Math.round(((tint >> 16) & 255) * shade), 0, 255);
                                int g = Math.clamp(Math.round(((tint >> 8) & 255) * shade), 0, 255);
                                int b = Math.clamp(Math.round((tint & 255) * shade), 0, 255);
                                int base = q * SurfaceLightMeshes.QUAD_STRIDE;
                                for (int idx = 0; idx < 4; idx++) {
                                    int vo = base + idx * 5;
                                    PX_SCRATCH[idx] = verts[vo] + relX;
                                    PY_SCRATCH[idx] = verts[vo + 1] + relY;
                                    PZ_SCRATCH[idx] = verts[vo + 2] + relZ;
                                    PU_SCRATCH[idx] = verts[vo + 3];
                                    PV_SCRATCH[idx] = verts[vo + 4];
                                }
                                emitQuad(buffer, r, g, b);
                                triangles += 2;
                            }
                        } else {
                            var model = blockRenderer.getBlockModel(state);
                            var data = model.getModelData(level, mutablePos, state, beData);
                            long seed = state.getSeed(mutablePos);
                            for (int side = 0; side < 2; side++) {
                                random.setSeed(seed);
                                var quads = model.getQuads(state, side == 0 ? dir : null, random, data, null);
                                for (int q = 0; q < quads.size(); q++) {
                                    var quad = quads.get(q);
                                    if (quad.getDirection() != dir) continue;
                                    int tint = quad.isTinted() ? blockColors.getColor(state, level, mutablePos, quad.getTintIndex()) : 0xffffff;
                                    if (buffer == null) {
                                        buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
                                    }
                                    append(buffer, quad, bx, by, bz, anchorX, anchorY, anchorZ, dir, tint, shade);
                                    triangles += 2;
                                }
                            }
                        }
                    }
                }
            }
        }

        Patch targetPatch = cached;
        if (targetPatch == null) {
            targetPatch = new Patch();
            meshes.put(id, targetPatch);
        }
        boolean hasGeometry = false;
        if (buffer != null) {
            var mesh = buffer.build();
            if (mesh != null) {
                if (triangles > 0) {
                    VertexBuffer vbo = targetPatch.acquireUploadVbo(frameCounter);
                    vbo.bind();
                    vbo.upload(mesh);
                    VertexBuffer.unbind();
                    hasGeometry = true;
                } else {
                    mesh.close();
                }
            }
        }
        long finalSig = sigComputed ? worldSig : builtSig;
        targetPatch.update(forward, anchorX, anchorY, anchorZ, stateTag,
                (float) lightRelX, (float) lightRelY, (float) lightRelZ,
                finalSig, tick + ttl, hasGeometry);
        return targetPatch;
    }

    private static void append(BufferBuilder buffer, BakedQuad quad, int bx, int by, int bz,
                               int anchorX, int anchorY, int anchorZ, Direction normal, int tint, float shade) {
        var raw = quad.getVertices();
        int stride = raw.length / 4;
        float offX = normal.getStepX() * 0.003f, offY = normal.getStepY() * 0.003f, offZ = normal.getStepZ() * 0.003f;
        for (int index = 0; index < 4; index++) {
            int start = index * stride;
            PX_SCRATCH[index] = Float.intBitsToFloat(raw[start]) + bx - anchorX + offX;
            PY_SCRATCH[index] = Float.intBitsToFloat(raw[start + 1]) + by - anchorY + offY;
            PZ_SCRATCH[index] = Float.intBitsToFloat(raw[start + 2]) + bz - anchorZ + offZ;
            PU_SCRATCH[index] = Float.intBitsToFloat(raw[start + 4]);
            PV_SCRATCH[index] = Float.intBitsToFloat(raw[start + 5]);
        }
        int r = Math.clamp(Math.round(((tint >> 16) & 255) * shade), 0, 255);
        int g = Math.clamp(Math.round(((tint >> 8) & 255) * shade), 0, 255);
        int b = Math.clamp(Math.round((tint & 255) * shade), 0, 255);
        emitQuad(buffer, r, g, b);
    }

    private static void emitQuad(BufferBuilder buffer, int r, int g, int b) {
        emit(buffer, PX_SCRATCH[0], PY_SCRATCH[0], PZ_SCRATCH[0], PU_SCRATCH[0], PV_SCRATCH[0], r, g, b);
        emit(buffer, PX_SCRATCH[1], PY_SCRATCH[1], PZ_SCRATCH[1], PU_SCRATCH[1], PV_SCRATCH[1], r, g, b);
        emit(buffer, PX_SCRATCH[2], PY_SCRATCH[2], PZ_SCRATCH[2], PU_SCRATCH[2], PV_SCRATCH[2], r, g, b);
        emit(buffer, PX_SCRATCH[0], PY_SCRATCH[0], PZ_SCRATCH[0], PU_SCRATCH[0], PV_SCRATCH[0], r, g, b);
        emit(buffer, PX_SCRATCH[2], PY_SCRATCH[2], PZ_SCRATCH[2], PU_SCRATCH[2], PV_SCRATCH[2], r, g, b);
        emit(buffer, PX_SCRATCH[3], PY_SCRATCH[3], PZ_SCRATCH[3], PU_SCRATCH[3], PV_SCRATCH[3], r, g, b);
    }

    private static void emit(BufferBuilder buffer, float x, float y, float z, float u, float v, int r, int g, int b) {
        buffer.addVertex(x, y, z).setUv(u, v).setColor(r, g, b, 255);
    }

    static final class Patch {
        Direction forward;
        int anchorX, anchorY, anchorZ, stateTag;
        float lightRelX, lightRelY, lightRelZ;
        long worldSignature;
        long expiresAt;
        long lastDrawnFrame = -100L;
        VertexBuffer vboA;
        VertexBuffer vboB;
        int activeVbo;
        boolean hasGeometry;

        VertexBuffer activeVbo() {
            return activeVbo == 0 ? vboA : vboB;
        }

        void markDrawn(long frame) {
            lastDrawnFrame = frame;
        }

        VertexBuffer acquireUploadVbo(long currentFrame) {
            VertexBuffer current = activeVbo();
            if (current != null && (currentFrame - lastDrawnFrame) <= 4L) {
                int nextSlot = activeVbo ^ 1;
                if (nextSlot == 0) {
                    if (vboA == null) vboA = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
                    activeVbo = 0;
                    return vboA;
                }
                if (vboB == null) vboB = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
                activeVbo = 1;
                return vboB;
            }
            if (activeVbo == 0) {
                if (vboA == null) vboA = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
                return vboA;
            }
            if (vboB == null) vboB = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
            return vboB;
        }

        void update(Direction forward, int anchorX, int anchorY, int anchorZ, int stateTag,
                    float lightRelX, float lightRelY, float lightRelZ,
                    long worldSignature, long expiresAt, boolean hasGeometry) {
            this.forward = forward;
            this.anchorX = anchorX;
            this.anchorY = anchorY;
            this.anchorZ = anchorZ;
            this.stateTag = stateTag;
            this.lightRelX = lightRelX;
            this.lightRelY = lightRelY;
            this.lightRelZ = lightRelZ;
            this.worldSignature = worldSignature;
            this.expiresAt = expiresAt;
            this.hasGeometry = hasGeometry;
        }

        void close() {
            closeOne(vboA);
            closeOne(vboB);
            vboA = null;
            vboB = null;
            hasGeometry = false;
        }

        private static void closeOne(VertexBuffer vbo) {
            if (vbo == null) return;
            if (RenderSystem.isOnRenderThread()) vbo.close();
            else RenderSystem.recordRenderCall(vbo::close);
        }
    }
}

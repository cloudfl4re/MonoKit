package dev.cloudfl4re.monokit.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.cloudfl4re.monokit.items.FixtureBlock;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.data.ModelData;

public final class SurfaceLightMeshes {
    private static final long CACHE_TTL_BASE_TICKS = 60;
    private static final int CACHE_TTL_JITTER_TICKS = 30;
    private static final long EVICT_GRACE_TICKS = 100;
    private static final long MIN_MOVING_REBUILD_NS = 55_000_000L;
    private static final long MIN_HARD_REBUILD_NS = 35_000_000L;
    private static final int MAX_IRREGULAR_QUADS_PER_DIR = 4;
    private static final int MAX_FULL_QUADS_PER_DIR = 4;
    private static final int MAX_PATCH_TRIANGLES = 4096;
    private static final int MAX_STATE_MODEL_CACHE = 4096;
    private static final int QUAD_STRIDE = 23;
    static final double BLOCK_RADIUS = 0.95;
    private static final double MOVE_PAD = 1.6;
    private static final double CACHE_REBUILD_MARGIN = 0.25;
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final StateQuads EMPTY_STATE_QUADS = new StateQuads();
    private static final HashMap<Key, Patch> meshes = new HashMap<>();
    private static final IdentityHashMap<BlockState, StateQuads> stateModelCache = new IdentityHashMap<>(512);
    private static final Long2ByteOpenHashMap cornerVisCache = new Long2ByteOpenHashMap(256);
    private static BakedModel lastMissingModelMarker;

    static {
        cornerVisCache.defaultReturnValue((byte) -1);
    }

    private SurfaceLightMeshes() {}

    static final class BuildBudget {
        private static final int MAX_REFRESH_BUILDS = 2;
        private static final int MAX_INITIAL_BUILDS = 2;
        private static final long TIME_BUDGET_NS = 500_000L;
        private long deadlineNs;
        private int refreshBuilds;
        private int initialBuilds;

        void reset() {
            deadlineNs = System.nanoTime() + TIME_BUDGET_NS;
            refreshBuilds = 0;
            initialBuilds = 0;
        }

        boolean canBuild(boolean isInitial) {
            if (isInitial) {
                return initialBuilds < MAX_INITIAL_BUILDS && (initialBuilds == 0 || System.nanoTime() < deadlineNs);
            }
            return refreshBuilds < MAX_REFRESH_BUILDS && System.nanoTime() < deadlineNs;
        }

        void consume(boolean isInitial) {
            if (isInitial) initialBuilds++;
            else refreshBuilds++;
        }
    }

    public static void retain(Set<Key> keys, long tick) {
        var iterator = meshes.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (keys.contains(entry.getKey())) {
                entry.getValue().lastUsedTick = tick;
            } else if (tick - entry.getValue().lastUsedTick >= EVICT_GRACE_TICKS) {
                entry.getValue().close();
                iterator.remove();
            }
        }
    }

    public static void clear() {
        for (var patch : meshes.values()) patch.close();
        meshes.clear();
        stateModelCache.clear();
        cornerVisCache.clear();
        lastMissingModelMarker = null;
    }

    static ScanBounds computeScanBounds(Vec3 origin, Vec3 direction, Vec3 center,
                                        double aperture, double tanHalf, double maxCapRadius,
                                        double hitLength, double maxLength, double envOuter, double pad) {
        double rSphere = envOuter + pad;
        double sMin = Math.max(0.0, hitLength - rSphere);
        double sMax = Math.min(maxLength, hitLength + rSphere);
        if (sMin > sMax) sMin = sMax;

        double r0 = Math.clamp(aperture + sMin * tanHalf, 0.025, maxCapRadius) * BeamFootprint.HALO + pad;
        double r1 = Math.clamp(aperture + sMax * tanHalf, 0.025, maxCapRadius) * BeamFootprint.HALO + pad;
        double p0x = origin.x + direction.x * sMin, p0y = origin.y + direction.y * sMin, p0z = origin.z + direction.z * sMin;
        double p1x = origin.x + direction.x * sMax, p1y = origin.y + direction.y * sMax, p1z = origin.z + direction.z * sMax;

        boolean hasKnee = false;
        double pkx = 0, pky = 0, pkz = 0, rk = 0;
        if (tanHalf > 1e-6 && aperture < maxCapRadius) {
            double sKnee = (maxCapRadius - aperture) / tanHalf;
            if (sKnee > sMin && sKnee < sMax) {
                hasKnee = true;
                pkx = origin.x + direction.x * sKnee;
                pky = origin.y + direction.y * sKnee;
                pkz = origin.z + direction.z * sKnee;
                rk = maxCapRadius * BeamFootprint.HALO + pad;
            }
        }

        double diskX = Math.sqrt(Math.max(0.0, 1.0 - direction.x * direction.x));
        double diskY = Math.sqrt(Math.max(0.0, 1.0 - direction.y * direction.y));
        double diskZ = Math.sqrt(Math.max(0.0, 1.0 - direction.z * direction.z));

        double cMinX = Math.min(p0x - r0 * diskX, p1x - r1 * diskX);
        double cMaxX = Math.max(p0x + r0 * diskX, p1x + r1 * diskX);
        double cMinY = Math.min(p0y - r0 * diskY, p1y - r1 * diskY);
        double cMaxY = Math.max(p0y + r0 * diskY, p1y + r1 * diskY);
        double cMinZ = Math.min(p0z - r0 * diskZ, p1z - r1 * diskZ);
        double cMaxZ = Math.max(p0z + r0 * diskZ, p1z + r1 * diskZ);
        if (hasKnee) {
            cMinX = Math.min(cMinX, pkx - rk * diskX);
            cMaxX = Math.max(cMaxX, pkx + rk * diskX);
            cMinY = Math.min(cMinY, pky - rk * diskY);
            cMaxY = Math.max(cMaxY, pky + rk * diskY);
            cMinZ = Math.min(cMinZ, pkz - rk * diskZ);
            cMaxZ = Math.max(cMaxZ, pkz + rk * diskZ);
        }

        double wMinX = Math.max(cMinX, center.x - rSphere);
        double wMaxX = Math.min(cMaxX, center.x + rSphere);
        if (wMinX > wMaxX) { wMinX = center.x - rSphere; wMaxX = center.x + rSphere; }

        double wMinY = Math.max(cMinY, center.y - rSphere);
        double wMaxY = Math.min(cMaxY, center.y + rSphere);
        if (wMinY > wMaxY) { wMinY = center.y - rSphere; wMaxY = center.y + rSphere; }

        double wMinZ = Math.max(cMinZ, center.z - rSphere);
        double wMaxZ = Math.min(cMaxZ, center.z + rSphere);
        if (wMinZ > wMaxZ) { wMinZ = center.z - rSphere; wMaxZ = center.z + rSphere; }

        return new ScanBounds(
                (int) Math.floor(wMinX - 0.05), (int) Math.floor(wMaxX + 0.05),
                (int) Math.floor(wMinY - 0.05), (int) Math.floor(wMaxY + 0.05),
                (int) Math.floor(wMinZ - 0.05), (int) Math.floor(wMaxZ + 0.05));
    }

    static boolean blockMayIntersect(double blockCenterX, double blockCenterY, double blockCenterZ,
                                     Vec3 origin, Vec3 direction, Vec3 center,
                                     double aperture, double tanHalf, double maxCapRadius,
                                     double maxLength, double envOuter, double pad) {
        double cdx = blockCenterX - center.x;
        double cdy = blockCenterY - center.y;
        double cdz = blockCenterZ - center.z;
        double sphereLimit = envOuter + pad + BLOCK_RADIUS;
        if (cdx * cdx + cdy * cdy + cdz * cdz > sphereLimit * sphereLimit) return false;

        double dx = blockCenterX - origin.x;
        double dy = blockCenterY - origin.y;
        double dz = blockCenterZ - origin.z;
        double axial = dx * direction.x + dy * direction.y + dz * direction.z;
        if (axial < -BLOCK_RADIUS - pad || axial > maxLength + BLOCK_RADIUS + pad) return false;

        double perpSq = Math.max(0.0, (dx * dx + dy * dy + dz * dz) - axial * axial);
        double maxAxialInBlock = Math.min(maxLength, Math.max(0.0, axial + BLOCK_RADIUS + pad));
        double localR = Math.clamp(aperture + maxAxialInBlock * tanHalf, 0.025, maxCapRadius);
        double coneLimit = localR * BeamFootprint.HALO + BLOCK_RADIUS + pad;
        return perpSq <= coneLimit * coneLimit;
    }

    static boolean canReuseCache(Patch cached, ScanBounds req, Vec3 origin, Vec3 direction, Vec3 center,
                                 double tanHalf, double hitLength, double maxLength, double envOuter, long tick) {
        if (cached == null || tick >= cached.expiresAtTick) return false;
        if (cached.minX > req.minX || cached.maxX < req.maxX
                || cached.minY > req.minY || cached.maxY < req.maxY
                || cached.minZ > req.minZ || cached.maxZ < req.maxZ) {
            return false;
        }
        if (cached.buildOrigin.distanceToSqr(origin) > 0.05 * 0.05) return false;
        if (Math.abs(cached.buildTanHalf - tanHalf) > 0.005) return false;
        if (cached.buildMaxLength < maxLength - 0.1) return false;

        double dot = Math.clamp(cached.buildDir.dot(direction), -1.0, 1.0);
        if (cached.movePad <= 1e-4) {
            return dot > 0.99999
                    && cached.buildCenter.distanceToSqr(center) < 0.01 * 0.01
                    && envOuter <= cached.buildEnvOuter + 0.01;
        }
        double centerShift = cached.buildCenter.distanceTo(center);
        if (centerShift + envOuter > cached.buildEnvOuter + cached.movePad - CACHE_REBUILD_MARGIN) {
            return false;
        }
        double sinDelta = Math.sqrt(Math.max(0.0, 1.0 - dot * dot));
        double angularShift = (hitLength + envOuter) * sinDelta;
        return angularShift <= cached.movePad - CACHE_REBUILD_MARGIN;
    }

    static Patch get(BeamOcclusion.Trace trace, double tanHalf, double maxCapRadius,
                     BeamFootprint.Envelope envelope, BuildBudget budget) {
        var minecraft = Minecraft.getInstance();
        var level = minecraft.level;
        boolean hasPlayer = minecraft.player != null;
        var hit = trace.hit();
        var origin = trace.origin();
        var direction = trace.direction();
        var center = hit.getLocation();
        var hitPos = hit.getBlockPos();
        int anchorX = hitPos.getX(), anchorY = hitPos.getY(), anchorZ = hitPos.getZ();
        double aperture = trace.aperture();
        double hitLength = trace.length();
        double maxLength = trace.state().length();
        double envOuter = envelope.outer();

        var req = computeScanBounds(origin, direction, center, aperture, tanHalf, maxCapRadius,
                hitLength, maxLength, envOuter, 0.0);

        long tick = level.getGameTime();
        long nowNs = System.nanoTime();
        var key = new Key(trace.fixtureId(), trace.emitter());
        var cached = meshes.get(key);
        if (canReuseCache(cached, req, origin, direction, center, tanHalf, hitLength, maxLength, envOuter, tick)) {
            cached.lastUsedTick = tick;
            return cached;
        }

        boolean isInitial = cached == null;
        if (!isInitial) {
            long elapsedNs = nowNs - cached.builtNanos;
            if (elapsedNs < MIN_HARD_REBUILD_NS) {
                cached.lastUsedTick = tick;
                return cached;
            }
            double jumpLimit = cached.movePad + 1.5;
            if (elapsedNs < MIN_MOVING_REBUILD_NS
                    && cached.buildCenter.distanceToSqr(center) <= jumpLimit * jumpLimit) {
                cached.lastUsedTick = tick;
                return cached;
            }
            if (budget != null && !budget.canBuild(false)) {
                cached.lastUsedTick = tick;
                return cached;
            }
        } else if (budget != null && !budget.canBuild(true)) {
            return null;
        }
        if (budget != null) budget.consume(isInitial);

        Direction[] activeDirs = new Direction[3];
        float[] activeShades = new float[3];
        float[] shadeByOrdinal = new float[6];
        int activeCount = 0;
        int activeMask = 0;
        for (int d = 0; d < DIRECTIONS.length; d++) {
            Direction dir = DIRECTIONS[d];
            double ndl = -(dir.getStepX() * direction.x + dir.getStepY() * direction.y + dir.getStepZ() * direction.z);
            double shadeVal = BeamFootprint.grazingShade(ndl);
            if (shadeVal > 0.001) {
                float s = (float) shadeVal;
                activeDirs[activeCount] = dir;
                activeShades[activeCount] = s;
                shadeByOrdinal[d] = s;
                activeMask |= (1 << d);
                activeCount++;
            }
        }

        boolean moving = cached != null
                && (cached.buildCenter.distanceToSqr(center) > 0.04 * 0.04
                || cached.buildDir.dot(direction) < 0.9999);
        double movePad = moving ? MOVE_PAD : 0.0;
        var buildBounds = moving
                ? computeScanBounds(origin, direction, center, aperture, tanHalf, maxCapRadius,
                        hitLength, maxLength, envOuter, movePad)
                : req;

        int minBuildY = level.getMinBuildHeight();
        int maxBuildY = level.getMaxBuildHeight();
        int minBuildSecY = minBuildY >> 4;
        int minX = buildBounds.minX, maxX = buildBounds.maxX;
        int minY = Math.max(buildBounds.minY, minBuildY);
        int maxY = Math.min(buildBounds.maxY, maxBuildY - 1);
        int minZ = buildBounds.minZ, maxZ = buildBounds.maxZ;

        var blockRenderer = minecraft.getBlockRenderer();
        BakedModel missingMarker = blockRenderer.getBlockModelShaper().getModelManager().getMissingModel();
        if (missingMarker != lastMissingModelMarker) {
            stateModelCache.clear();
            lastMissingModelMarker = missingMarker;
        }

        var mutablePos = new BlockPos.MutableBlockPos();
        var neighborPos = new BlockPos.MutableBlockPos();
        var random = RandomSource.create(0);
        var blockColors = minecraft.getBlockColors();
        var modelDataManager = level.getModelDataManager();
        var fixturePos = trace.fixturePos();
        int fixX = fixturePos.getX(), fixY = fixturePos.getY(), fixZ = fixturePos.getZ();

        cornerVisCache.clear();
        float[] qx = new float[4], qy = new float[4], qz = new float[4], qu = new float[4], qv = new float[4];
        double[] wx = new double[4], wy = new double[4], wz = new double[4];
        int[] vis = new int[4];
        boolean[] neighborCovers = new boolean[6];
        boolean[] neighborAir = new boolean[6];
        BufferBuilder buffer = null;
        int triangles = 0;

        if (activeCount > 0 && minY <= maxY) {
            var chunkSource = level.getChunkSource();
            double sphereLimit = envOuter + movePad + BLOCK_RADIUS;
            double sphereLimitSq = sphereLimit * sphereLimit;
            int minCx = minX >> 4, maxCx = maxX >> 4;
            int minCz = minZ >> 4, maxCz = maxZ >> 4;
            int minSecY = minY >> 4, maxSecY = maxY >> 4;

            outer:
            for (int cx = minCx; cx <= maxCx; cx++) {
                int xStart = Math.max(minX, cx << 4);
                int xEnd = Math.min(maxX, (cx << 4) + 15);
                for (int cz = minCz; cz <= maxCz; cz++) {
                    LevelChunk chunk = chunkSource.getChunkNow(cx, cz);
                    if (chunk == null) continue;
                    LevelChunkSection[] sections = chunk.getSections();
                    int zStart = Math.max(minZ, cz << 4);
                    int zEnd = Math.min(maxZ, (cz << 4) + 15);

                    for (int secY = minSecY; secY <= maxSecY; secY++) {
                        int secIdx = secY - minBuildSecY;
                        if (secIdx < 0 || secIdx >= sections.length) continue;
                        LevelChunkSection section = sections[secIdx];
                        if (section == null || section.hasOnlyAir()) continue;

                        Long2ObjectMap<ModelData> sectionModelData = modelDataManager.getAt(SectionPos.of(cx, secY, cz));
                        boolean hasBeModelData = !sectionModelData.isEmpty();
                        int yStart = Math.max(minY, secY << 4);
                        int yEnd = Math.min(maxY, (secY << 4) + 15);

                        for (int bx = xStart; bx <= xEnd; bx++) {
                            double cdx = (bx + 0.5) - center.x;
                            double cdxSq = cdx * cdx;
                            if (cdxSq > sphereLimitSq) continue;
                            int lx = bx & 15;

                            for (int bz = zStart; bz <= zEnd; bz++) {
                                double cdz = (bz + 0.5) - center.z;
                                if (cdxSq + cdz * cdz > sphereLimitSq) continue;
                                int lz = bz & 15;

                                for (int by = yStart; by <= yEnd; by++) {
                                    BlockState state = section.getBlockState(lx, by & 15, lz);
                                    if (state.isAir() || state.getRenderShape() != RenderShape.MODEL) continue;
                                    if (state.getBlock() instanceof FixtureBlock) continue;
                                    if (!blockMayIntersect(bx + 0.5, by + 0.5, bz + 0.5, origin, direction, center,
                                            aperture, tanHalf, maxCapRadius, maxLength, envOuter, movePad)) {
                                        continue;
                                    }

                                    mutablePos.set(bx, by, bz);
                                    boolean opaqueFullCube = state.isSolidRender(level, mutablePos);
                                    int exposedMask = 0;
                                    for (int ai = 0; ai < activeCount; ai++) {
                                        Direction dir = activeDirs[ai];
                                        int ord = dir.ordinal();
                                        int nx = bx + dir.getStepX();
                                        int ny = by + dir.getStepY();
                                        int nz = bz + dir.getStepZ();
                                        BlockState neighborState;
                                        boolean nAir;
                                        if ((nx >> 4) == cx && (nz >> 4) == cz) {
                                            if (ny < minBuildY || ny >= maxBuildY) {
                                                neighborState = null;
                                                nAir = true;
                                            } else if ((ny >> 4) == secY) {
                                                neighborState = section.getBlockState(nx & 15, ny & 15, nz & 15);
                                                nAir = neighborState.isAir();
                                            } else {
                                                int nSecIdx = (ny >> 4) - minBuildSecY;
                                                LevelChunkSection nSec = (nSecIdx >= 0 && nSecIdx < sections.length)
                                                        ? sections[nSecIdx] : null;
                                                if (nSec == null || nSec.hasOnlyAir()) {
                                                    neighborState = null;
                                                    nAir = true;
                                                } else {
                                                    neighborState = nSec.getBlockState(nx & 15, ny & 15, nz & 15);
                                                    nAir = neighborState.isAir();
                                                }
                                            }
                                        } else {
                                            neighborPos.set(nx, ny, nz);
                                            neighborState = level.getBlockState(neighborPos);
                                            nAir = neighborState.isAir();
                                        }
                                        neighborAir[ord] = nAir;
                                        boolean covers = !nAir && neighborState.isSolidRender(level, neighborPos.set(nx, ny, nz));
                                        neighborCovers[ord] = covers;
                                        if (!covers) exposedMask |= (1 << ord);
                                    }
                                    if (opaqueFullCube && exposedMask == 0) continue;

                                    if (!opaqueFullCube && hasPlayer) {
                                        double sx = bx + 0.5, sy = by + 0.5, sz = bz + 0.5;
                                        for (int ai = 0; ai < activeCount; ai++) {
                                            Direction d = activeDirs[ai];
                                            if (neighborAir[d.ordinal()]) {
                                                sx = bx + 0.5 + d.getStepX() * 0.54;
                                                sy = by + 0.5 + d.getStepY() * 0.54;
                                                sz = bz + 0.5 + d.getStepZ() * 0.54;
                                                break;
                                            }
                                        }
                                        if (BeamOcclusion.isOccluded(level, origin.x, origin.y, origin.z,
                                                sx, sy, sz, true, fixX, fixY, fixZ, true, bx, by, bz)) {
                                            continue;
                                        }
                                    }

                                    ModelData beData = hasBeModelData ? sectionModelData.get(mutablePos.asLong()) : null;
                                    if (beData != null && beData != ModelData.EMPTY) {
                                        if (buffer == null) {
                                            buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES,
                                                    DefaultVertexFormat.POSITION_TEX_COLOR);
                                        }
                                        triangles += emitDynamicBlock(buffer, state, level, mutablePos, beData,
                                                opaqueFullCube, blockRenderer, blockColors, random, hasPlayer,
                                                fixX, fixY, fixZ, origin, activeDirs, activeShades, shadeByOrdinal,
                                                activeCount, activeMask, neighborCovers,
                                                bx, by, bz, anchorX, anchorY, anchorZ,
                                                qx, qy, qz, qu, qv, wx, wy, wz, vis);
                                        if (triangles >= MAX_PATCH_TRIANGLES) break outer;
                                        continue;
                                    }

                                    StateQuads sq = getOrBuildStateQuads(state, opaqueFullCube, blockRenderer, random);
                                    if (sq.empty) continue;

                                    for (int ai = 0; ai < activeCount; ai++) {
                                        Direction dir = activeDirs[ai];
                                        int ord = dir.ordinal();
                                        if (opaqueFullCube && neighborCovers[ord]) continue;
                                        int qCount = sq.count[ord];
                                        if (qCount == 0) continue;
                                        if (buffer == null) {
                                            buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES,
                                                    DefaultVertexFormat.POSITION_TEX_COLOR);
                                        }
                                        triangles += emitPackedQuads(buffer, sq.verts[ord], sq.meta[ord], qCount,
                                                dir, activeShades[ai], neighborCovers[ord], opaqueFullCube,
                                                state, level, mutablePos, blockColors, hasPlayer,
                                                fixX, fixY, fixZ, origin,
                                                bx, by, bz, anchorX, anchorY, anchorZ,
                                                qx, qy, qz, qu, qv, wx, wy, wz, vis);
                                        if (triangles >= MAX_PATCH_TRIANGLES) break outer;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        VertexBuffer vbo = cached != null ? cached.vbo : null;
        boolean hasGeometry = false;
        if (buffer != null) {
            var mesh = buffer.build();
            if (mesh != null) {
                if (triangles > 0) {
                    if (vbo == null) {
                        vbo = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
                    }
                    vbo.bind();
                    vbo.upload(mesh);
                    VertexBuffer.unbind();
                    hasGeometry = true;
                } else {
                    mesh.close();
                }
            }
        }

        long ttl = CACHE_TTL_BASE_TICKS + Math.floorMod(key.hashCode(), CACHE_TTL_JITTER_TICKS);
        if (cached != null) {
            cached.update(origin, direction, center, tanHalf, maxLength, envOuter, movePad,
                    minX, maxX, minY, maxY, minZ, maxZ, anchorX, anchorY, anchorZ,
                    tick, tick + ttl, nowNs, vbo, hasGeometry);
            return cached;
        }
        var patch = new Patch(origin, direction, center, tanHalf, maxLength, envOuter, movePad,
                minX, maxX, minY, maxY, minZ, maxZ, anchorX, anchorY, anchorZ,
                tick, tick + ttl, nowNs, vbo);
        patch.hasGeometry = hasGeometry;
        meshes.put(key, patch);
        return patch;
    }

    private static StateQuads getOrBuildStateQuads(BlockState state, boolean opaqueFullCube,
                                                   BlockRenderDispatcher blockRenderer, RandomSource random) {
        StateQuads cached = stateModelCache.get(state);
        if (cached != null) return cached;

        BakedModel model = blockRenderer.getBlockModel(state);
        random.setSeed(0);
        List<BakedQuad> unculled = model.getQuads(state, null, random, ModelData.EMPTY, null);
        int cap = opaqueFullCube ? MAX_FULL_QUADS_PER_DIR : MAX_IRREGULAR_QUADS_PER_DIR;

        @SuppressWarnings("unchecked")
        ArrayList<BakedQuad>[] buckets = new ArrayList[6];
        for (int d = 0; d < 6; d++) {
            Direction dir = DIRECTIONS[d];
            random.setSeed(0);
            List<BakedQuad> dirList = model.getQuads(state, dir, random, ModelData.EMPTY, null);
            if (!dirList.isEmpty()) {
                for (int q = 0; q < dirList.size(); q++) {
                    BakedQuad quad = dirList.get(q);
                    if (quad.getDirection() != dir) continue;
                    if (buckets[d] == null) buckets[d] = new ArrayList<>(Math.min(dirList.size(), 8));
                    buckets[d].add(quad);
                }
            }
        }
        for (int q = 0; q < unculled.size(); q++) {
            BakedQuad quad = unculled.get(q);
            int d = quad.getDirection().ordinal();
            if (buckets[d] == null) buckets[d] = new ArrayList<>(4);
            buckets[d].add(quad);
        }

        boolean any = false;
        StateQuads sq = new StateQuads();
        for (int d = 0; d < 6; d++) {
            ArrayList<BakedQuad> list = buckets[d];
            if (list == null || list.isEmpty()) continue;
            int total = list.size();
            int kept = Math.min(total, cap);
            if (total > cap) {
                double[] areas = new double[total];
                for (int i = 0; i < total; i++) areas[i] = quadArea(list.get(i));
                for (int i = 0; i < kept; i++) {
                    int best = i;
                    for (int j = i + 1; j < total; j++) {
                        if (areas[j] > areas[best]) best = j;
                    }
                    if (best != i) {
                        BakedQuad tmpQ = list.get(i);
                        list.set(i, list.get(best));
                        list.set(best, tmpQ);
                        double tmpA = areas[i];
                        areas[i] = areas[best];
                        areas[best] = tmpA;
                    }
                }
            }
            Direction dir = DIRECTIONS[d];
            int dirAxis = dir.getAxis().ordinal();
            boolean dirPos = dir.getAxisDirection() == Direction.AxisDirection.POSITIVE;
            float[] verts = new float[kept * QUAD_STRIDE];
            int[] meta = new int[kept];
            for (int i = 0; i < kept; i++) {
                BakedQuad quad = list.get(i);
                int[] raw = quad.getVertices();
                int stride = raw.length / 4;
                int base = i * QUAD_STRIDE;
                float sumX = 0f, sumY = 0f, sumZ = 0f;
                float minLocal = Float.POSITIVE_INFINITY, maxLocal = Float.NEGATIVE_INFINITY;
                for (int v = 0; v < 4; v++) {
                    int s = v * stride;
                    float lx = Float.intBitsToFloat(raw[s]);
                    float ly = Float.intBitsToFloat(raw[s + 1]);
                    float lz = Float.intBitsToFloat(raw[s + 2]);
                    float u = Float.intBitsToFloat(raw[s + 4]);
                    float tv = Float.intBitsToFloat(raw[s + 5]);
                    float localCoord = dirAxis == 0 ? lx : dirAxis == 1 ? ly : lz;
                    if (localCoord < minLocal) minLocal = localCoord;
                    if (localCoord > maxLocal) maxLocal = localCoord;
                    sumX += lx; sumY += ly; sumZ += lz;
                    int vo = base + v * 5;
                    verts[vo] = lx;
                    verts[vo + 1] = ly;
                    verts[vo + 2] = lz;
                    verts[vo + 3] = u;
                    verts[vo + 4] = tv;
                }
                verts[base + 20] = sumX * 0.25f;
                verts[base + 21] = sumY * 0.25f;
                verts[base + 22] = sumZ * 0.25f;
                boolean touchesOuter = dirPos ? maxLocal > 0.995f : minLocal < 0.005f;
                int tintIdx = quad.isTinted() ? quad.getTintIndex() : -1;
                meta[i] = (touchesOuter ? 1 : 0) | ((tintIdx + 1) << 1);
            }
            sq.verts[d] = verts;
            sq.meta[d] = meta;
            sq.count[d] = kept;
            any = true;
        }
        StateQuads result = any ? sq : EMPTY_STATE_QUADS;
        result.empty = !any;
        if (stateModelCache.size() >= MAX_STATE_MODEL_CACHE) stateModelCache.clear();
        stateModelCache.put(state, result);
        return result;
    }

    private static double quadArea(BakedQuad quad) {
        int[] raw = quad.getVertices();
        int stride = raw.length / 4;
        double x0 = Float.intBitsToFloat(raw[0]);
        double y0 = Float.intBitsToFloat(raw[1]);
        double z0 = Float.intBitsToFloat(raw[2]);
        double x1 = Float.intBitsToFloat(raw[stride]);
        double y1 = Float.intBitsToFloat(raw[stride + 1]);
        double z1 = Float.intBitsToFloat(raw[stride + 2]);
        double x2 = Float.intBitsToFloat(raw[stride * 2]);
        double y2 = Float.intBitsToFloat(raw[stride * 2 + 1]);
        double z2 = Float.intBitsToFloat(raw[stride * 2 + 2]);
        double x3 = Float.intBitsToFloat(raw[stride * 3]);
        double y3 = Float.intBitsToFloat(raw[stride * 3 + 1]);
        double z3 = Float.intBitsToFloat(raw[stride * 3 + 2]);
        double d1x = x2 - x0, d1y = y2 - y0, d1z = z2 - z0;
        double d2x = x3 - x1, d2y = y3 - y1, d2z = z3 - z1;
        double cx = d1y * d2z - d1z * d2y;
        double cy = d1z * d2x - d1x * d2z;
        double cz = d1x * d2y - d1y * d2x;
        return 0.5 * Math.sqrt(cx * cx + cy * cy + cz * cz);
    }

    private static int emitPackedQuads(BufferBuilder buffer, float[] verts, int[] meta, int qCount,
                                       Direction dir, float shade, boolean neighborCoversOuter, boolean fullBox,
                                       BlockState state, Level level, BlockPos mutablePos, BlockColors blockColors,
                                       boolean hasPlayer, int fixX, int fixY, int fixZ, Vec3 origin,
                                       int bx, int by, int bz, int anchorX, int anchorY, int anchorZ,
                                       float[] qx, float[] qy, float[] qz, float[] qu, float[] qv,
                                       double[] wx, double[] wy, double[] wz, int[] vis) {
        int ord = dir.ordinal();
        int stepX = dir.getStepX(), stepY = dir.getStepY(), stepZ = dir.getStepZ();
        float offX = stepX * 0.003f, offY = stepY * 0.003f, offZ = stepZ * 0.003f;
        float relX = (bx - anchorX) + offX;
        float relY = (by - anchorY) + offY;
        float relZ = (bz - anchorZ) + offZ;
        int added = 0;

        for (int q = 0; q < qCount; q++) {
            int m = meta[q];
            if (neighborCoversOuter && (m & 1) != 0) continue;

            int base = q * QUAD_STRIDE;
            double frontDist = (origin.x - (bx + verts[base + 20])) * stepX
                    + (origin.y - (by + verts[base + 21])) * stepY
                    + (origin.z - (bz + verts[base + 22])) * stepZ;
            if (frontDist <= 0.015) continue;

            for (int idx = 0; idx < 4; idx++) {
                int vo = base + idx * 5;
                float lx = verts[vo];
                float ly = verts[vo + 1];
                float lz = verts[vo + 2];
                wx[idx] = lx + bx;
                wy[idx] = ly + by;
                wz[idx] = lz + bz;
                qx[idx] = lx + relX;
                qy[idx] = ly + relY;
                qz[idx] = lz + relZ;
                qu[idx] = verts[vo + 3];
                qv[idx] = verts[vo + 4];
            }

            int a0, a1, a2, a3;
            boolean flipDiag = false;
            if (fullBox && hasPlayer) {
                int litCorners = 0;
                double lift = Math.min(0.04, frontDist * 0.5);
                for (int idx = 0; idx < 4; idx++) {
                    long rwx = Math.round(wx[idx]);
                    long rwy = Math.round(wy[idx]);
                    long rwz = Math.round(wz[idx]);
                    long gx = rwx - anchorX;
                    long gy = rwy - anchorY;
                    long gz = rwz - anchorZ;
                    long vKey = (((gx + 64L) & 0x7FL) << 17)
                            | (((gy + 64L) & 0x7FL) << 10)
                            | (((gz + 64L) & 0x7FL) << 3)
                            | (ord & 7L);
                    byte cachedVis = cornerVisCache.get(vKey);
                    int vVis;
                    if (cachedVis >= 0) {
                        vVis = cachedVis;
                    } else {
                        double sx = rwx + stepX * lift;
                        double sy = rwy + stepY * lift;
                        double sz = rwz + stepZ * lift;
                        double toOx = origin.x - sx, toOy = origin.y - sy, toOz = origin.z - sz;
                        double toOLen = Math.sqrt(toOx * toOx + toOy * toOy + toOz * toOz);
                        double pull = toOLen > 0.05 ? Math.min(0.035, toOLen * 0.25) : 0.0;
                        double tx = pull > 0.0 ? sx + toOx * (pull / toOLen) : sx;
                        double ty = pull > 0.0 ? sy + toOy * (pull / toOLen) : sy;
                        double tz = pull > 0.0 ? sz + toOz * (pull / toOLen) : sz;
                        vVis = BeamOcclusion.isOccluded(level, origin.x, origin.y, origin.z,
                                tx, ty, tz, true, fixX, fixY, fixZ, false, 0, 0, 0) ? 0 : 1;
                        cornerVisCache.put(vKey, (byte) vVis);
                    }
                    vis[idx] = vVis;
                    litCorners += vVis;
                }
                if (litCorners == 0) continue;
                a0 = vis[0] == 1 ? 255 : 0;
                a1 = vis[1] == 1 ? 255 : 0;
                a2 = vis[2] == 1 ? 255 : 0;
                a3 = vis[3] == 1 ? 255 : 0;
                flipDiag = (vis[0] != vis[2]) && (vis[1] == vis[3]);
            } else {
                a0 = a1 = a2 = a3 = 255;
            }

            int tintIdx = (m >>> 1) - 1;
            int tint = tintIdx >= 0 ? blockColors.getColor(state, level, mutablePos, tintIdx) : 0xffffff;
            int r = Math.clamp(Math.round(((tint >> 16) & 255) * shade), 0, 255);
            int g = Math.clamp(Math.round(((tint >> 8) & 255) * shade), 0, 255);
            int b = Math.clamp(Math.round((tint & 255) * shade), 0, 255);
            emitQuadTriangles(buffer, qx, qy, qz, qu, qv, r, g, b, a0, a1, a2, a3, flipDiag);
            added += 2;
        }
        return added;
    }

    private static int emitDynamicBlock(BufferBuilder buffer, BlockState state, Level level, BlockPos mutablePos,
                                        ModelData beData, boolean fullBox, BlockRenderDispatcher blockRenderer,
                                        BlockColors blockColors, RandomSource random, boolean hasPlayer,
                                        int fixX, int fixY, int fixZ, Vec3 origin,
                                        Direction[] activeDirs, float[] activeShades, float[] shadeByOrdinal,
                                        int activeCount, int activeMask, boolean[] neighborCovers,
                                        int bx, int by, int bz, int anchorX, int anchorY, int anchorZ,
                                        float[] qx, float[] qy, float[] qz, float[] qu, float[] qv,
                                        double[] wx, double[] wy, double[] wz, int[] vis) {
        var model = blockRenderer.getBlockModel(state);
        var data = model.getModelData(level, mutablePos, state, beData);
        long seed = state.getSeed(mutablePos);
        int cap = fullBox ? MAX_FULL_QUADS_PER_DIR : MAX_IRREGULAR_QUADS_PER_DIR;
        int[] emittedPerDir = new int[6];
        int added = 0;

        for (int ai = 0; ai < activeCount; ai++) {
            Direction dir = activeDirs[ai];
            int ord = dir.ordinal();
            if (fullBox && neighborCovers[ord]) continue;
            random.setSeed(seed);
            List<BakedQuad> quads = model.getQuads(state, dir, random, data, null);
            for (int q = 0; q < quads.size() && emittedPerDir[ord] < cap; q++) {
                BakedQuad quad = quads.get(q);
                if (quad.getDirection() != dir) continue;
                int tri = emitSingleQuad(buffer, quad, dir, activeShades[ai], neighborCovers[ord], fullBox,
                        state, level, mutablePos, blockColors, hasPlayer, fixX, fixY, fixZ, origin,
                        bx, by, bz, anchorX, anchorY, anchorZ, qx, qy, qz, qu, qv, wx, wy, wz, vis);
                if (tri > 0) {
                    added += tri;
                    emittedPerDir[ord]++;
                }
            }
        }

        random.setSeed(seed);
        List<BakedQuad> unculled = model.getQuads(state, null, random, data, null);
        for (int q = 0; q < unculled.size(); q++) {
            BakedQuad quad = unculled.get(q);
            Direction dir = quad.getDirection();
            int ord = dir.ordinal();
            if ((activeMask & (1 << ord)) == 0) continue;
            if (fullBox && neighborCovers[ord]) continue;
            if (emittedPerDir[ord] >= cap) continue;
            int tri = emitSingleQuad(buffer, quad, dir, shadeByOrdinal[ord], neighborCovers[ord], fullBox,
                    state, level, mutablePos, blockColors, hasPlayer, fixX, fixY, fixZ, origin,
                    bx, by, bz, anchorX, anchorY, anchorZ, qx, qy, qz, qu, qv, wx, wy, wz, vis);
            if (tri > 0) {
                added += tri;
                emittedPerDir[ord]++;
            }
        }
        return added;
    }

    private static int emitSingleQuad(BufferBuilder buffer, BakedQuad quad, Direction dir, float shade,
                                      boolean neighborCoversOuter, boolean fullBox, BlockState state, Level level,
                                      BlockPos mutablePos, BlockColors blockColors,
                                      boolean hasPlayer, int fixX, int fixY, int fixZ, Vec3 origin,
                                      int bx, int by, int bz, int anchorX, int anchorY, int anchorZ,
                                      float[] qx, float[] qy, float[] qz, float[] qu, float[] qv,
                                      double[] wx, double[] wy, double[] wz, int[] vis) {
        int dirAxis = dir.getAxis().ordinal();
        boolean dirPos = dir.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        int stepX = dir.getStepX(), stepY = dir.getStepY(), stepZ = dir.getStepZ();
        float offX = stepX * 0.003f, offY = stepY * 0.003f, offZ = stepZ * 0.003f;

        int[] raw = quad.getVertices();
        int stride = raw.length / 4;
        double sumX = 0, sumY = 0, sumZ = 0;
        double minLocal = Double.POSITIVE_INFINITY, maxLocal = Double.NEGATIVE_INFINITY;
        for (int idx = 0; idx < 4; idx++) {
            int start = idx * stride;
            float lx = Float.intBitsToFloat(raw[start]);
            float ly = Float.intBitsToFloat(raw[start + 1]);
            float lz = Float.intBitsToFloat(raw[start + 2]);
            double localCoord = dirAxis == 0 ? lx : dirAxis == 1 ? ly : lz;
            if (localCoord < minLocal) minLocal = localCoord;
            if (localCoord > maxLocal) maxLocal = localCoord;
            double vx = lx + bx, vy = ly + by, vz = lz + bz;
            wx[idx] = vx;
            wy[idx] = vy;
            wz[idx] = vz;
            sumX += vx; sumY += vy; sumZ += vz;
            qx[idx] = (float) (vx - anchorX) + offX;
            qy[idx] = (float) (vy - anchorY) + offY;
            qz[idx] = (float) (vz - anchorZ) + offZ;
            qu[idx] = Float.intBitsToFloat(raw[start + 4]);
            qv[idx] = Float.intBitsToFloat(raw[start + 5]);
        }
        if (neighborCoversOuter) {
            if (dirPos ? maxLocal > 0.995 : minLocal < 0.005) return 0;
        }

        double frontDist = (origin.x - sumX * 0.25) * stepX
                + (origin.y - sumY * 0.25) * stepY
                + (origin.z - sumZ * 0.25) * stepZ;
        if (frontDist <= 0.015) return 0;

        int a0, a1, a2, a3;
        boolean flipDiag = false;
        if (fullBox && hasPlayer) {
            int ord = dir.ordinal();
            int litCorners = 0;
            double lift = Math.min(0.04, frontDist * 0.5);
            for (int idx = 0; idx < 4; idx++) {
                long rwx = Math.round(wx[idx]);
                long rwy = Math.round(wy[idx]);
                long rwz = Math.round(wz[idx]);
                long gx = rwx - anchorX;
                long gy = rwy - anchorY;
                long gz = rwz - anchorZ;
                long vKey = (((gx + 64L) & 0x7FL) << 17)
                        | (((gy + 64L) & 0x7FL) << 10)
                        | (((gz + 64L) & 0x7FL) << 3)
                        | (ord & 7L);
                byte cachedVis = cornerVisCache.get(vKey);
                int vVis;
                if (cachedVis >= 0) {
                    vVis = cachedVis;
                } else {
                    double sx = rwx + stepX * lift;
                    double sy = rwy + stepY * lift;
                    double sz = rwz + stepZ * lift;
                    double toOx = origin.x - sx, toOy = origin.y - sy, toOz = origin.z - sz;
                    double toOLen = Math.sqrt(toOx * toOx + toOy * toOy + toOz * toOz);
                    double pull = toOLen > 0.05 ? Math.min(0.035, toOLen * 0.25) : 0.0;
                    double tx = pull > 0.0 ? sx + toOx * (pull / toOLen) : sx;
                    double ty = pull > 0.0 ? sy + toOy * (pull / toOLen) : sy;
                    double tz = pull > 0.0 ? sz + toOz * (pull / toOLen) : sz;
                    vVis = BeamOcclusion.isOccluded(level, origin.x, origin.y, origin.z,
                            tx, ty, tz, true, fixX, fixY, fixZ, false, 0, 0, 0) ? 0 : 1;
                    cornerVisCache.put(vKey, (byte) vVis);
                }
                vis[idx] = vVis;
                litCorners += vVis;
            }
            if (litCorners == 0) return 0;
            a0 = vis[0] == 1 ? 255 : 0;
            a1 = vis[1] == 1 ? 255 : 0;
            a2 = vis[2] == 1 ? 255 : 0;
            a3 = vis[3] == 1 ? 255 : 0;
            flipDiag = (vis[0] != vis[2]) && (vis[1] == vis[3]);
        } else {
            a0 = a1 = a2 = a3 = 255;
        }

        int tint = quad.isTinted() ? blockColors.getColor(state, level, mutablePos, quad.getTintIndex()) : 0xffffff;
        int r = Math.clamp(Math.round(((tint >> 16) & 255) * shade), 0, 255);
        int g = Math.clamp(Math.round(((tint >> 8) & 255) * shade), 0, 255);
        int b = Math.clamp(Math.round((tint & 255) * shade), 0, 255);
        emitQuadTriangles(buffer, qx, qy, qz, qu, qv, r, g, b, a0, a1, a2, a3, flipDiag);
        return 2;
    }

    private static void emitQuadTriangles(BufferBuilder buffer,
                                          float[] qx, float[] qy, float[] qz, float[] qu, float[] qv,
                                          int r, int g, int b, int a0, int a1, int a2, int a3, boolean flipDiag) {
        if (flipDiag) {
            emit(buffer, qx[0], qy[0], qz[0], qu[0], qv[0], r, g, b, a0);
            emit(buffer, qx[1], qy[1], qz[1], qu[1], qv[1], r, g, b, a1);
            emit(buffer, qx[3], qy[3], qz[3], qu[3], qv[3], r, g, b, a3);
            emit(buffer, qx[1], qy[1], qz[1], qu[1], qv[1], r, g, b, a1);
            emit(buffer, qx[2], qy[2], qz[2], qu[2], qv[2], r, g, b, a2);
            emit(buffer, qx[3], qy[3], qz[3], qu[3], qv[3], r, g, b, a3);
        } else {
            emit(buffer, qx[0], qy[0], qz[0], qu[0], qv[0], r, g, b, a0);
            emit(buffer, qx[1], qy[1], qz[1], qu[1], qv[1], r, g, b, a1);
            emit(buffer, qx[2], qy[2], qz[2], qu[2], qv[2], r, g, b, a2);
            emit(buffer, qx[0], qy[0], qz[0], qu[0], qv[0], r, g, b, a0);
            emit(buffer, qx[2], qy[2], qz[2], qu[2], qv[2], r, g, b, a2);
            emit(buffer, qx[3], qy[3], qz[3], qu[3], qv[3], r, g, b, a3);
        }
    }

    private static void emit(BufferBuilder buffer, float x, float y, float z, float u, float v, int r, int g, int b, int a) {
        buffer.addVertex(x, y, z).setUv(u, v).setColor(r, g, b, a);
    }

    private static final class StateQuads {
        final float[][] verts = new float[6][];
        final int[][] meta = new int[6][];
        final int[] count = new int[6];
        boolean empty = true;
    }

    record Key(UUID id, int emitter) {}

    record ScanBounds(int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {}

    static final class Patch {
        Vec3 buildOrigin;
        Vec3 buildDir;
        Vec3 buildCenter;
        double buildTanHalf;
        double buildMaxLength;
        double buildEnvOuter;
        double movePad;
        int minX, maxX, minY, maxY, minZ, maxZ;
        int anchorX, anchorY, anchorZ;
        long tick;
        long expiresAtTick;
        long builtNanos;
        long lastUsedTick;
        VertexBuffer vbo;
        boolean hasGeometry;

        Patch(Vec3 buildOrigin, Vec3 buildDir, Vec3 buildCenter,
              double buildTanHalf, double buildMaxLength, double buildEnvOuter, double movePad,
              int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
              int anchorX, int anchorY, int anchorZ, long tick, long expiresAtTick, long builtNanos, VertexBuffer vbo) {
            update(buildOrigin, buildDir, buildCenter, buildTanHalf, buildMaxLength, buildEnvOuter, movePad,
                    minX, maxX, minY, maxY, minZ, maxZ, anchorX, anchorY, anchorZ,
                    tick, expiresAtTick, builtNanos, vbo, vbo != null);
        }

        void update(Vec3 buildOrigin, Vec3 buildDir, Vec3 buildCenter,
                    double buildTanHalf, double buildMaxLength, double buildEnvOuter, double movePad,
                    int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
                    int anchorX, int anchorY, int anchorZ, long tick, long expiresAtTick, long builtNanos,
                    VertexBuffer vbo, boolean hasGeometry) {
            this.buildOrigin = buildOrigin;
            this.buildDir = buildDir;
            this.buildCenter = buildCenter;
            this.buildTanHalf = buildTanHalf;
            this.buildMaxLength = buildMaxLength;
            this.buildEnvOuter = buildEnvOuter;
            this.movePad = movePad;
            this.minX = minX;
            this.maxX = maxX;
            this.minY = minY;
            this.maxY = maxY;
            this.minZ = minZ;
            this.maxZ = maxZ;
            this.anchorX = anchorX;
            this.anchorY = anchorY;
            this.anchorZ = anchorZ;
            this.tick = tick;
            this.expiresAtTick = expiresAtTick;
            this.builtNanos = builtNanos;
            this.lastUsedTick = tick;
            this.vbo = vbo;
            this.hasGeometry = hasGeometry;
        }

        void close() {
            if (vbo == null) return;
            VertexBuffer toClose = vbo;
            vbo = null;
            hasGeometry = false;
            if (RenderSystem.isOnRenderThread()) toClose.close();
            else RenderSystem.recordRenderCall(toClose::close);
        }
    }
}

package dev.cloudfl4re.monokit.client;

import dev.cloudfl4re.monokit.client.model.PixelModels;
import dev.cloudfl4re.monokit.items.FixtureBlock;
import dev.cloudfl4re.monokit.model.EffectEvaluator;
import dev.cloudfl4re.monokit.model.FixtureKind;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

public final class BeamOcclusion {
    private static final long STATIC_RECHECK_BASE_TICKS = 40;
    private static final int STATIC_RECHECK_JITTER_TICKS = 40;
    private static final long CLIP_EVICT_GRACE_TICKS = 100;
    private static final int MAX_STATIC_SPOT_RECHECKS = 4;
    private static final int MAX_STATIC_LASER_RECHECKS = 2;
    private static final long PROBE_RECHECK_NS = 30_000_000L;
    private static final double DIR_CACHE_EPS = 2.5e-4;
    private static final double PLANAR_TOLERANCE = 0.08;
    private static final double[] EMPTY_BOXES = new double[0];
    private static final double[] FULL_CUBE_BOXES = {0.0, 0.0, 0.0, 1.0, 1.0, 1.0};
    private static final int MAX_STATE_BOX_CACHE = 8192;
    private static final int MAX_SHAPE_BOX_CACHE = 4096;
    private static final int MAX_EXACT_SHAPE_BOXES = 64;
    private static final int CHUNK_CACHE_SIZE = 64;

    private static final HashMap<SurfaceLightMeshes.Key, CachedClip> clips = new HashMap<>();
    private static final HashMap<SurfaceLightMeshes.Key, CachedLaser> laserClips = new HashMap<>();
    private static final IdentityHashMap<BlockState, double[]> stateBoxCache = new IdentityHashMap<>(512);
    private static final IdentityHashMap<VoxelShape, double[]> shapeBoxCache = new IdentityHashMap<>(512);
    private static final BlockPos.MutableBlockPos RAY_SCRATCH_POS = new BlockPos.MutableBlockPos();
    private static final Direction[] HIT_FACE_OUT = new Direction[1];
    private static final ArrayList<Trace> activeTraces = new ArrayList<>();
    private static final ArrayList<LaserTrace> activeLasers = new ArrayList<>();
    private static final HashSet<SurfaceLightMeshes.Key> surfaceKeys = new HashSet<>();
    private static Level chunkCacheLevel;
    private static int chunkCacheGen = 1;
    private static final int[] chunkCacheX = new int[CHUNK_CACHE_SIZE];
    private static final int[] chunkCacheZ = new int[CHUNK_CACHE_SIZE];
    private static final int[] chunkCacheStamp = new int[CHUNK_CACHE_SIZE];
    private static final LevelChunkSection[][] chunkCacheSections = new LevelChunkSection[CHUNK_CACHE_SIZE][];

    private BeamOcclusion() {}

    static void invalidateChunkCache() {
        chunkCacheGen++;
        if (chunkCacheGen == 0) {
            java.util.Arrays.fill(chunkCacheStamp, 0);
            chunkCacheGen = 1;
        }
    }

    static void beginChunkCache(Level level) {
        if (level != chunkCacheLevel) {
            java.util.Arrays.fill(chunkCacheSections, null);
            java.util.Arrays.fill(chunkCacheStamp, 0);
            chunkCacheLevel = level;
            chunkCacheGen = 1;
            return;
        }
        chunkCacheGen++;
        if (chunkCacheGen == 0) {
            java.util.Arrays.fill(chunkCacheStamp, 0);
            chunkCacheGen = 1;
        }
    }

    static LevelChunkSection[] getChunkSectionsFast(Level level, int cx, int cz) {
        if (level != chunkCacheLevel) beginChunkCache(level);
        int slot = ((cx & 7) << 3) | (cz & 7);
        if (chunkCacheStamp[slot] == chunkCacheGen && chunkCacheX[slot] == cx && chunkCacheZ[slot] == cz) {
            return chunkCacheSections[slot];
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
        LevelChunkSection[] secs = chunk != null ? chunk.getSections() : null;
        chunkCacheX[slot] = cx;
        chunkCacheZ[slot] = cz;
        chunkCacheStamp[slot] = chunkCacheGen;
        chunkCacheSections[slot] = secs;
        return secs;
    }

    static BlockState getBlockStateFast(Level level, int bx, int by, int bz) {
        int minBuildY = level.getMinBuildHeight();
        if (by < minBuildY || by >= level.getMaxBuildHeight()) return null;
        LevelChunkSection[] secs = getChunkSectionsFast(level, bx >> 4, bz >> 4);
        if (secs == null) return null;
        int secIdx = (by >> 4) - (minBuildY >> 4);
        if (secIdx < 0 || secIdx >= secs.length) return null;
        LevelChunkSection sec = secs[secIdx];
        if (sec == null || sec.hasOnlyAir()) return null;
        return sec.getBlockState(bx & 15, by & 15, bz & 15);
    }

    static VoxelShape clipShape(BlockState block, BlockGetter getter, BlockPos pos, BlockPos ignoreA, BlockPos ignoreB) {
        if (block.isAir()) return Shapes.empty();
        if (ignoreA != null && pos.equals(ignoreA)) return Shapes.empty();
        if (ignoreB != null && pos.equals(ignoreB)) return Shapes.empty();
        if (block.getBlock() instanceof FixtureBlock fb && fb.kind().isTruss()) return Shapes.empty();
        VoxelShape visual = block.getVisualShape(getter, pos, CollisionContext.empty());
        if (visual.isEmpty()) return Shapes.empty();
        if (visual == Shapes.block()) return visual;
        if (visual.max(Direction.Axis.Y) > 1.0) {
            return block.getShape(getter, pos);
        }
        return visual;
    }

    static double[] boxesFor(BlockState state, Level level, int bx, int by, int bz) {
        if (state.isAir()) return EMPTY_BOXES;
        if (state.getBlock() instanceof FixtureBlock fb && fb.kind().isTruss()) return EMPTY_BOXES;
        boolean dynamic = state.getBlock().hasDynamicShape();
        if (!dynamic) {
            double[] cached = stateBoxCache.get(state);
            if (cached != null) return cached;
        }
        RAY_SCRATCH_POS.set(bx, by, bz);
        VoxelShape visual = state.getVisualShape(level, RAY_SCRATCH_POS, CollisionContext.empty());
        double[] boxes;
        if (visual.isEmpty()) {
            boxes = EMPTY_BOXES;
        } else if (visual == Shapes.block()) {
            boxes = FULL_CUBE_BOXES;
        } else {
            VoxelShape effective = visual.max(Direction.Axis.Y) > 1.0
                    ? state.getShape(level, RAY_SCRATCH_POS)
                    : visual;
            boxes = boxesForShape(effective);
        }
        if (!dynamic) {
            if (stateBoxCache.size() >= MAX_STATE_BOX_CACHE) stateBoxCache.clear();
            stateBoxCache.put(state, boxes);
        }
        return boxes;
    }

    static double[] boxesForShape(VoxelShape shape) {
        if (shape.isEmpty()) return EMPTY_BOXES;
        if (shape == Shapes.block()) return FULL_CUBE_BOXES;
        double[] cached = shapeBoxCache.get(shape);
        if (cached != null) return cached;
        List<AABB> aabbs = shape.toAabbs();
        double[] boxes;
        if (aabbs.isEmpty()) {
            boxes = EMPTY_BOXES;
        } else if (aabbs.size() > MAX_EXACT_SHAPE_BOXES) {
            AABB b = shape.bounds();
            boxes = new double[] {b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ};
        } else {
            boxes = new double[aabbs.size() * 6];
            for (int i = 0; i < aabbs.size(); i++) {
                AABB b = aabbs.get(i);
                int o = i * 6;
                boxes[o] = b.minX;
                boxes[o + 1] = b.minY;
                boxes[o + 2] = b.minZ;
                boxes[o + 3] = b.maxX;
                boxes[o + 4] = b.maxY;
                boxes[o + 5] = b.maxZ;
            }
        }
        if (shapeBoxCache.size() >= MAX_SHAPE_BOX_CACHE) shapeBoxCache.clear();
        shapeBoxCache.put(shape, boxes);
        return boxes;
    }

    static double intersectBoxes(double[] boxes, int bx, int by, int bz,
                                 double fx, double fy, double fz,
                                 double dx, double dy, double dz,
                                 double maxT, Direction[] outFace) {
        double bestT = maxT;
        Direction bestFace = null;
        boolean hit = false;
        boolean needClosest = outFace != null;

        for (int i = 0; i < boxes.length; i += 6) {
            double x0 = bx + boxes[i];
            double y0 = by + boxes[i + 1];
            double z0 = bz + boxes[i + 2];
            double x1 = bx + boxes[i + 3];
            double y1 = by + boxes[i + 4];
            double z1 = bz + boxes[i + 5];

            double tMin = -Double.MAX_VALUE;
            double tMax = bestT;
            Direction face = null;

            if (Math.abs(dx) < 1e-12) {
                if (fx < x0 || fx > x1) continue;
            } else {
                double inv = 1.0 / dx;
                double t1 = (x0 - fx) * inv;
                double t2 = (x1 - fx) * inv;
                Direction axisFace;
                if (dx > 0.0) {
                    axisFace = Direction.WEST;
                } else {
                    axisFace = Direction.EAST;
                    double tmp = t1; t1 = t2; t2 = tmp;
                }
                if (t1 > tMin) { tMin = t1; face = axisFace; }
                if (t2 < tMax) tMax = t2;
                if (tMin > tMax) continue;
            }

            if (Math.abs(dy) < 1e-12) {
                if (fy < y0 || fy > y1) continue;
            } else {
                double inv = 1.0 / dy;
                double t1 = (y0 - fy) * inv;
                double t2 = (y1 - fy) * inv;
                Direction axisFace;
                if (dy > 0.0) {
                    axisFace = Direction.DOWN;
                } else {
                    axisFace = Direction.UP;
                    double tmp = t1; t1 = t2; t2 = tmp;
                }
                if (t1 > tMin) { tMin = t1; face = axisFace; }
                if (t2 < tMax) tMax = t2;
                if (tMin > tMax) continue;
            }

            if (Math.abs(dz) < 1e-12) {
                if (fz < z0 || fz > z1) continue;
            } else {
                double inv = 1.0 / dz;
                double t1 = (z0 - fz) * inv;
                double t2 = (z1 - fz) * inv;
                Direction axisFace;
                if (dz > 0.0) {
                    axisFace = Direction.NORTH;
                } else {
                    axisFace = Direction.SOUTH;
                    double tmp = t1; t1 = t2; t2 = tmp;
                }
                if (t1 > tMin) { tMin = t1; face = axisFace; }
                if (t2 < tMax) tMax = t2;
                if (tMin > tMax) continue;
            }

            if (tMax <= 1e-7 || tMin > bestT) continue;
            if (tMin < 0.0) {
                tMin = 0.0;
                face = null;
            }
            if (!needClosest) return tMin;
            bestT = tMin;
            bestFace = face;
            hit = true;
        }

        if (!hit) return -1.0;
        outFace[0] = bestFace != null ? bestFace : Direction.getNearest(dx, dy, dz).getOpposite();
        return bestT;
    }

    static boolean isOccluded(Level level, double fx, double fy, double fz,
                              double tx, double ty, double tz,
                              boolean hasIgnoreA, int ax, int ay, int az,
                              boolean hasIgnoreB, int bx2, int by2, int bz2) {
        return isOccluded(level, fx, fy, fz, tx, ty, tz,
                hasIgnoreA, ax, ay, az, hasIgnoreB, bx2, by2, bz2, null);
    }

    static boolean isOccluded(Level level, double fx, double fy, double fz,
                              double tx, double ty, double tz,
                              boolean hasIgnoreA, int ax, int ay, int az,
                              boolean hasIgnoreB, int bx2, int by2, int bz2, ChunkBlockStateCache blockStates) {
        double dx = tx - fx, dy = ty - fy, dz = tz - fz;
        if (dx * dx + dy * dy + dz * dz < 1e-12) return false;

        double sx = Mth.lerp(-1.0E-7, fx, tx);
        double sy = Mth.lerp(-1.0E-7, fy, ty);
        double sz = Mth.lerp(-1.0E-7, fz, tz);
        double ex = Mth.lerp(-1.0E-7, tx, fx);
        double ey = Mth.lerp(-1.0E-7, ty, fy);
        double ez = Mth.lerp(-1.0E-7, tz, fz);

        int bx = Mth.floor(sx), by = Mth.floor(sy), bz = Mth.floor(sz);
        int endX = Mth.floor(ex), endY = Mth.floor(ey), endZ = Mth.floor(ez);
        int endSecX = endX >> 4, endSecY = endY >> 4, endSecZ = endZ >> 4;

        double rdx = ex - sx, rdy = ey - sy, rdz = ez - sz;
        int stepX = rdx > 0.0 ? 1 : (rdx < 0.0 ? -1 : 0);
        int stepY = rdy > 0.0 ? 1 : (rdy < 0.0 ? -1 : 0);
        int stepZ = rdz > 0.0 ? 1 : (rdz < 0.0 ? -1 : 0);

        double tDeltaX = stepX == 0 ? Double.MAX_VALUE : Math.abs(1.0 / rdx);
        double tDeltaY = stepY == 0 ? Double.MAX_VALUE : Math.abs(1.0 / rdy);
        double tDeltaZ = stepZ == 0 ? Double.MAX_VALUE : Math.abs(1.0 / rdz);

        double tMaxX = stepX == 0 ? Double.MAX_VALUE : (stepX > 0 ? (bx + 1.0 - sx) : (sx - bx)) * tDeltaX;
        double tMaxY = stepY == 0 ? Double.MAX_VALUE : (stepY > 0 ? (by + 1.0 - sy) : (sy - by)) * tDeltaY;
        double tMaxZ = stepZ == 0 ? Double.MAX_VALUE : (stepZ > 0 ? (bz + 1.0 - sz) : (sz - bz)) * tDeltaZ;

        int minBuildY = level.getMinBuildHeight();
        int maxBuildY = level.getMaxBuildHeight();
        int minBuildSecY = minBuildY >> 4;
        int lastCx = Integer.MIN_VALUE, lastCz = Integer.MIN_VALUE;
        int lastSecIdx = Integer.MIN_VALUE;
        LevelChunkSection[] sections = null;
        LevelChunkSection section = null;

        int maxSteps = Math.abs(endX - bx) + Math.abs(endY - by) + Math.abs(endZ - bz) + 2;
        for (int step = 0; step < maxSteps; step++) {
            if ((by < minBuildY && stepY <= 0) || (by >= maxBuildY && stepY >= 0)) break;
            int cx = bx >> 4;
            int cz = bz >> 4;
            if (cx != lastCx || cz != lastCz) {
                sections = getChunkSectionsFast(level, cx, cz);
                lastCx = cx;
                lastCz = cz;
                lastSecIdx = Integer.MIN_VALUE;
                section = null;
            }
            boolean inBuildY = by >= minBuildY && by < maxBuildY;
            if (sections != null && inBuildY) {
                int secIdx = (by >> 4) - minBuildSecY;
                if (secIdx != lastSecIdx) {
                    section = (secIdx >= 0 && secIdx < sections.length) ? sections[secIdx] : null;
                    lastSecIdx = secIdx;
                }
            } else {
                section = null;
                lastSecIdx = Integer.MIN_VALUE;
            }
            if (section == null || section.hasOnlyAir()) {
                if (cx == endSecX && (by >> 4) == endSecY && cz == endSecZ) break;
                int remX = stepX > 0 ? (16 - (bx & 15)) : (stepX < 0 ? ((bx & 15) + 1) : 0);
                int remY = stepY > 0 ? (16 - (by & 15)) : (stepY < 0 ? ((by & 15) + 1) : 0);
                int remZ = stepZ > 0 ? (16 - (bz & 15)) : (stepZ < 0 ? ((bz & 15) + 1) : 0);
                double exitX = stepX == 0 ? Double.MAX_VALUE : tMaxX + (remX - 1) * tDeltaX;
                double exitY = stepY == 0 ? Double.MAX_VALUE : tMaxY + (remY - 1) * tDeltaY;
                double exitZ = stepZ == 0 ? Double.MAX_VALUE : tMaxZ + (remZ - 1) * tDeltaZ;
                if (exitX <= exitY && exitX <= exitZ) {
                    if (exitX > 1.000001) break;
                    bx += stepX * remX;
                    tMaxX = exitX + tDeltaX;
                    if (stepY != 0 && tMaxY < exitX) {
                        int advY = advanceSteps(tMaxY, tDeltaY, exitX, remY);
                        by += stepY * advY;
                        tMaxY += advY * tDeltaY;
                    }
                    if (stepZ != 0 && tMaxZ < exitX) {
                        int advZ = advanceSteps(tMaxZ, tDeltaZ, exitX, remZ);
                        bz += stepZ * advZ;
                        tMaxZ += advZ * tDeltaZ;
                    }
                } else if (exitY <= exitZ) {
                    if (exitY > 1.000001) break;
                    by += stepY * remY;
                    tMaxY = exitY + tDeltaY;
                    if (stepX != 0 && tMaxX < exitY) {
                        int advX = advanceSteps(tMaxX, tDeltaX, exitY, remX);
                        bx += stepX * advX;
                        tMaxX += advX * tDeltaX;
                    }
                    if (stepZ != 0 && tMaxZ < exitY) {
                        int advZ = advanceSteps(tMaxZ, tDeltaZ, exitY, remZ);
                        bz += stepZ * advZ;
                        tMaxZ += advZ * tDeltaZ;
                    }
                } else {
                    if (exitZ > 1.000001) break;
                    bz += stepZ * remZ;
                    tMaxZ = exitZ + tDeltaZ;
                    if (stepX != 0 && tMaxX < exitZ) {
                        int advX = advanceSteps(tMaxX, tDeltaX, exitZ, remX);
                        bx += stepX * advX;
                        tMaxX += advX * tDeltaX;
                    }
                    if (stepY != 0 && tMaxY < exitZ) {
                        int advY = advanceSteps(tMaxY, tDeltaY, exitZ, remY);
                        by += stepY * advY;
                        tMaxY += advY * tDeltaY;
                    }
                }
                continue;
            }
            boolean ignored = (hasIgnoreA && bx == ax && by == ay && bz == az)
                    || (hasIgnoreB && bx == bx2 && by == by2 && bz == bz2);
            if (!ignored) {
                BlockState state = blockStates == null
                        ? section.getBlockState(bx & 15, by & 15, bz & 15)
                        : blockStates.get(section, bx, by, bz);
                if (!state.isAir()) {
                    double[] boxes = boxesFor(state, level, bx, by, bz);
                    if (boxes.length > 0
                            && intersectBoxes(boxes, bx, by, bz, fx, fy, fz, dx, dy, dz, 1.0, null) >= 0.0) {
                        return true;
                    }
                }
            }
            if (bx == endX && by == endY && bz == endZ) break;
            if (tMaxX < tMaxY) {
                if (tMaxX < tMaxZ) {
                    if (tMaxX > 1.000001) break;
                    bx += stepX;
                    tMaxX += tDeltaX;
                } else {
                    if (tMaxZ > 1.000001) break;
                    bz += stepZ;
                    tMaxZ += tDeltaZ;
                }
            } else {
                if (tMaxY < tMaxZ) {
                    if (tMaxY > 1.000001) break;
                    by += stepY;
                    tMaxY += tDeltaY;
                } else {
                    if (tMaxZ > 1.000001) break;
                    bz += stepZ;
                    tMaxZ += tDeltaZ;
                }
            }
        }
        return false;
    }

    private static int advanceSteps(double tMax, double tDelta, double exitT, int maxRem) {
        int adv = Math.min(maxRem, Math.max(0, (int) ((exitT - tMax) / tDelta) + 1));
        while (adv > 0 && tMax + (adv - 1) * tDelta >= exitT) adv--;
        while (adv < maxRem && tMax + adv * tDelta < exitT) adv++;
        return adv;
    }

    static BlockHitResult clipLight(Level level, Entity contextEntity, Vec3 from, Vec3 to,
                                    BlockPos ignoreA, BlockPos ignoreB) {
        double fx = from.x, fy = from.y, fz = from.z;
        double tx = to.x, ty = to.y, tz = to.z;
        double dx = tx - fx, dy = ty - fy, dz = tz - fz;
        if (dx * dx + dy * dy + dz * dz < 1e-12) {
            return BlockHitResult.miss(to, Direction.UP, BlockPos.containing(to));
        }

        boolean hasIgnoreA = ignoreA != null;
        int ax = hasIgnoreA ? ignoreA.getX() : 0;
        int ay = hasIgnoreA ? ignoreA.getY() : 0;
        int az = hasIgnoreA ? ignoreA.getZ() : 0;
        boolean hasIgnoreB = ignoreB != null;
        int bx2 = hasIgnoreB ? ignoreB.getX() : 0;
        int by2 = hasIgnoreB ? ignoreB.getY() : 0;
        int bz2 = hasIgnoreB ? ignoreB.getZ() : 0;

        double sx = Mth.lerp(-1.0E-7, fx, tx);
        double sy = Mth.lerp(-1.0E-7, fy, ty);
        double sz = Mth.lerp(-1.0E-7, fz, tz);
        double ex = Mth.lerp(-1.0E-7, tx, fx);
        double ey = Mth.lerp(-1.0E-7, ty, fy);
        double ez = Mth.lerp(-1.0E-7, tz, fz);

        int bx = Mth.floor(sx), by = Mth.floor(sy), bz = Mth.floor(sz);
        int endX = Mth.floor(ex), endY = Mth.floor(ey), endZ = Mth.floor(ez);
        int endSecX = endX >> 4, endSecY = endY >> 4, endSecZ = endZ >> 4;

        double rdx = ex - sx, rdy = ey - sy, rdz = ez - sz;
        int stepX = rdx > 0.0 ? 1 : (rdx < 0.0 ? -1 : 0);
        int stepY = rdy > 0.0 ? 1 : (rdy < 0.0 ? -1 : 0);
        int stepZ = rdz > 0.0 ? 1 : (rdz < 0.0 ? -1 : 0);

        double tDeltaX = stepX == 0 ? Double.MAX_VALUE : Math.abs(1.0 / rdx);
        double tDeltaY = stepY == 0 ? Double.MAX_VALUE : Math.abs(1.0 / rdy);
        double tDeltaZ = stepZ == 0 ? Double.MAX_VALUE : Math.abs(1.0 / rdz);

        double tMaxX = stepX == 0 ? Double.MAX_VALUE : (stepX > 0 ? (bx + 1.0 - sx) : (sx - bx)) * tDeltaX;
        double tMaxY = stepY == 0 ? Double.MAX_VALUE : (stepY > 0 ? (by + 1.0 - sy) : (sy - by)) * tDeltaY;
        double tMaxZ = stepZ == 0 ? Double.MAX_VALUE : (stepZ > 0 ? (bz + 1.0 - sz) : (sz - bz)) * tDeltaZ;

        int minBuildY = level.getMinBuildHeight();
        int maxBuildY = level.getMaxBuildHeight();
        int minBuildSecY = minBuildY >> 4;
        int lastCx = Integer.MIN_VALUE, lastCz = Integer.MIN_VALUE;
        int lastSecIdx = Integer.MIN_VALUE;
        LevelChunkSection[] sections = null;
        LevelChunkSection section = null;

        int maxSteps = Math.abs(endX - bx) + Math.abs(endY - by) + Math.abs(endZ - bz) + 2;
        for (int step = 0; step < maxSteps; step++) {
            if ((by < minBuildY && stepY <= 0) || (by >= maxBuildY && stepY >= 0)) break;
            int cx = bx >> 4;
            int cz = bz >> 4;
            if (cx != lastCx || cz != lastCz) {
                sections = getChunkSectionsFast(level, cx, cz);
                lastCx = cx;
                lastCz = cz;
                lastSecIdx = Integer.MIN_VALUE;
                section = null;
            }
            boolean inBuildY = by >= minBuildY && by < maxBuildY;
            if (sections != null && inBuildY) {
                int secIdx = (by >> 4) - minBuildSecY;
                if (secIdx != lastSecIdx) {
                    section = (secIdx >= 0 && secIdx < sections.length) ? sections[secIdx] : null;
                    lastSecIdx = secIdx;
                }
            } else {
                section = null;
                lastSecIdx = Integer.MIN_VALUE;
            }
            if (section == null || section.hasOnlyAir()) {
                if (cx == endSecX && (by >> 4) == endSecY && cz == endSecZ) break;
                int remX = stepX > 0 ? (16 - (bx & 15)) : (stepX < 0 ? ((bx & 15) + 1) : 0);
                int remY = stepY > 0 ? (16 - (by & 15)) : (stepY < 0 ? ((by & 15) + 1) : 0);
                int remZ = stepZ > 0 ? (16 - (bz & 15)) : (stepZ < 0 ? ((bz & 15) + 1) : 0);
                double exitX = stepX == 0 ? Double.MAX_VALUE : tMaxX + (remX - 1) * tDeltaX;
                double exitY = stepY == 0 ? Double.MAX_VALUE : tMaxY + (remY - 1) * tDeltaY;
                double exitZ = stepZ == 0 ? Double.MAX_VALUE : tMaxZ + (remZ - 1) * tDeltaZ;
                if (exitX <= exitY && exitX <= exitZ) {
                    if (exitX > 1.000001) break;
                    bx += stepX * remX;
                    tMaxX = exitX + tDeltaX;
                    if (stepY != 0 && tMaxY < exitX) {
                        int advY = advanceSteps(tMaxY, tDeltaY, exitX, remY);
                        by += stepY * advY;
                        tMaxY += advY * tDeltaY;
                    }
                    if (stepZ != 0 && tMaxZ < exitX) {
                        int advZ = advanceSteps(tMaxZ, tDeltaZ, exitX, remZ);
                        bz += stepZ * advZ;
                        tMaxZ += advZ * tDeltaZ;
                    }
                } else if (exitY <= exitZ) {
                    if (exitY > 1.000001) break;
                    by += stepY * remY;
                    tMaxY = exitY + tDeltaY;
                    if (stepX != 0 && tMaxX < exitY) {
                        int advX = advanceSteps(tMaxX, tDeltaX, exitY, remX);
                        bx += stepX * advX;
                        tMaxX += advX * tDeltaX;
                    }
                    if (stepZ != 0 && tMaxZ < exitY) {
                        int advZ = advanceSteps(tMaxZ, tDeltaZ, exitY, remZ);
                        bz += stepZ * advZ;
                        tMaxZ += advZ * tDeltaZ;
                    }
                } else {
                    if (exitZ > 1.000001) break;
                    bz += stepZ * remZ;
                    tMaxZ = exitZ + tDeltaZ;
                    if (stepX != 0 && tMaxX < exitZ) {
                        int advX = advanceSteps(tMaxX, tDeltaX, exitZ, remX);
                        bx += stepX * advX;
                        tMaxX += advX * tDeltaX;
                    }
                    if (stepY != 0 && tMaxY < exitZ) {
                        int advY = advanceSteps(tMaxY, tDeltaY, exitZ, remY);
                        by += stepY * advY;
                        tMaxY += advY * tDeltaY;
                    }
                }
                continue;
            }
            boolean ignored = (hasIgnoreA && bx == ax && by == ay && bz == az)
                    || (hasIgnoreB && bx == bx2 && by == by2 && bz == bz2);
            if (!ignored) {
                BlockState state = section.getBlockState(bx & 15, by & 15, bz & 15);
                if (!state.isAir()) {
                    double[] boxes = boxesFor(state, level, bx, by, bz);
                    if (boxes.length > 0) {
                        double hitT = intersectBoxes(boxes, bx, by, bz, fx, fy, fz, dx, dy, dz,
                                1.0 + 1e-6, HIT_FACE_OUT);
                        if (hitT >= 0.0) {
                            double clampedT = Math.clamp(hitT, 0.0, 1.0);
                            return new BlockHitResult(
                                    new Vec3(fx + dx * clampedT, fy + dy * clampedT, fz + dz * clampedT),
                                    HIT_FACE_OUT[0], new BlockPos(bx, by, bz), false);
                        }
                    }
                }
            }
            if (bx == endX && by == endY && bz == endZ) break;
            if (tMaxX < tMaxY) {
                if (tMaxX < tMaxZ) {
                    if (tMaxX > 1.000001) break;
                    bx += stepX;
                    tMaxX += tDeltaX;
                } else {
                    if (tMaxZ > 1.000001) break;
                    bz += stepZ;
                    tMaxZ += tDeltaZ;
                }
            } else {
                if (tMaxY < tMaxZ) {
                    if (tMaxY > 1.000001) break;
                    by += stepY;
                    tMaxY += tDeltaY;
                } else {
                    if (tMaxZ > 1.000001) break;
                    bz += stepZ;
                    tMaxZ += tDeltaZ;
                }
            }
        }
        return BlockHitResult.miss(to, Direction.getNearest(dx, dy, dz), BlockPos.containing(to));
    }

    static boolean isOccluded(Level level, Entity contextEntity, Vec3 from, Vec3 to,
                              BlockPos ignoreA, BlockPos ignoreB) {
        return isOccluded(level, from.x, from.y, from.z, to.x, to.y, to.z,
                ignoreA != null,
                ignoreA != null ? ignoreA.getX() : 0,
                ignoreA != null ? ignoreA.getY() : 0,
                ignoreA != null ? ignoreA.getZ() : 0,
                ignoreB != null,
                ignoreB != null ? ignoreB.getX() : 0,
                ignoreB != null ? ignoreB.getY() : 0,
                ignoreB != null ? ignoreB.getZ() : 0);
    }

    public static void update(RenderLevelStageEvent event) {
        activeTraces.clear();
        activeLasers.clear();
        surfaceKeys.clear();
        var minecraft = Minecraft.getInstance();
        var level = minecraft.level;
        var player = minecraft.player;
        if (level == null || player == null) {
            clear();
            return;
        }
        beginChunkCache(level);
        long tick = level.getGameTime();
        long nowNs = System.nanoTime();
        var frustum = event.getFrustum();
        int staticSpotRechecks = 0;
        int staticLaserRechecks = 0;
        for (var fixture : ClientFixtures.beams()) {
            var state = FixtureAnimation.evaluate(fixture.id());
            if (state == null || state.brightness() <= .001) continue;
            var direction = FixtureGeometry.direction(fixture, state);
            int count = FixtureGeometry.emitterCount(fixture);
            double maxLength = state.length();
            var extent = direction.scale(maxLength);

            if (fixture.kind() == FixtureKind.LASER) {
                double fanHalfRad = Math.toRadians(state.fanAngle() * 0.5);
                double fanExtent = maxLength * Math.sin(Math.min(Math.PI * 0.5, fanHalfRad)) + 1.0;
                for (int emitter = 0; emitter < count; emitter++) {
                    var origin = FixtureGeometry.origin(fixture, state, emitter);
                    var farCenter = origin.add(extent);
                    if (!frustum.isVisible(new AABB(origin, farCenter).inflate(fanExtent))) continue;

                    var key = new SurfaceLightMeshes.Key(fixture.id(), emitter);
                    int rayCount = state.laserSheet()
                            ? Math.clamp(Math.max(state.beamCount(), state.fanAngle() > 1 ? 14 : 2), 1, 32)
                            : Math.clamp(state.beamCount(), 1, 32);
                    var cached = laserClips.get(key);
                    boolean geometryMatch = cached != null
                            && close(cached.origin, origin) && close(cached.direction, direction)
                            && Math.abs(cached.maxLength - maxLength) < 1e-4
                            && cached.rayCount == rayCount
                            && Math.abs(cached.fanAngle - state.fanAngle()) < 1e-4
                            && Math.abs(cached.fanRoll - state.fanRoll()) < 1e-4;
                    long recheckTicks = STATIC_RECHECK_BASE_TICKS + Math.floorMod(key.hashCode(), STATIC_RECHECK_JITTER_TICKS);
                    boolean expired = geometryMatch && tick - cached.tick >= recheckTicks;
                    boolean canUseCached = geometryMatch && (!expired || staticLaserRechecks >= MAX_STATIC_LASER_RECHECKS);
                    Vec3 fanRight;
                    Vec3[] dirs;
                    double[] lengths;
                    boolean[] hitFlags;
                    Vec3[] hitNormals;
                    if (canUseCached) {
                        cached.lastUsedTick = tick;
                        fanRight = cached.fanRight;
                        dirs = cached.dirs;
                        lengths = cached.lengths;
                        hitFlags = cached.hitFlags;
                        hitNormals = cached.hitNormals;
                    } else {
                        if (expired) staticLaserRechecks++;
                        fanRight = fanRight(direction, state.fanRoll());
                        boolean reuseArrays = cached != null && cached.dirs.length == rayCount;
                        dirs = reuseArrays ? cached.dirs : new Vec3[rayCount];
                        lengths = reuseArrays ? cached.lengths : new double[rayCount];
                        hitFlags = reuseArrays ? cached.hitFlags : new boolean[rayCount];
                        hitNormals = reuseArrays ? cached.hitNormals : new Vec3[rayCount];
                        var ignore = fixture.pos();
                        for (int r = 0; r < rayCount; r++) {
                            double a = rayCount == 1 ? 0 : Math.toRadians(-state.fanAngle() * 0.5 + r * state.fanAngle() / (rayCount - 1));
                            Vec3 rayDir = direction.scale(Math.cos(a)).add(fanRight.scale(Math.sin(a))).normalize();
                            dirs[r] = rayDir;
                            var end = origin.add(rayDir.scale(maxLength));
                            var hit = clipLight(level, player, origin, end, ignore, null);
                            lengths[r] = hit.getLocation().distanceTo(origin);
                            if (hit.getType() == HitResult.Type.BLOCK) {
                                hitFlags[r] = true;
                                hitNormals[r] = Vec3.atLowerCornerOf(hit.getDirection().getNormal());
                            } else {
                                hitFlags[r] = false;
                                hitNormals[r] = null;
                            }
                        }
                        if (cached == null) {
                            cached = new CachedLaser();
                            laserClips.put(key, cached);
                        }
                        cached.update(origin, direction, maxLength, rayCount, state.fanAngle(), state.fanRoll(),
                                tick, fanRight, dirs, lengths, hitFlags, hitNormals);
                    }
                    activeLasers.add(new LaserTrace(fixture.id(), fixture.pos(), emitter, state, origin, direction,
                            fanRight, dirs, lengths, hitFlags, hitNormals));
                }
                continue;
            }

            double aperture = PixelModels.apertureRadius(fixture.kind());
            double angle = state.angle();
            double slope = FixtureGeometry.beamSlope(angle);
            double tanHalf = angle >= 0.1 && angle <= 89.0 ? slope : FixtureGeometry.beamSlope(Math.clamp(angle, 0.1, 89.0));
            double maxRadius = aperture + maxLength * slope;
            double cullInflate = Math.max(
                    Math.min(maxRadius, BeamFootprint.MAX_CAP_RADIUS) * BeamFootprint.HALO + 1.0,
                    maxRadius + 0.75);
            for (int emitter = 0; emitter < count; emitter++) {
                var origin = FixtureGeometry.origin(fixture, state, emitter);
                var end = origin.add(extent);
                if (!frustum.isVisible(new AABB(origin, end).inflate(cullInflate))) continue;

                var key = new SurfaceLightMeshes.Key(fixture.id(), emitter);
                var cached = clips.get(key);
                BlockHitResult hit;
                double length;
                double minHitLength;
                double maxHitLength;
                boolean planar;
                boolean allRaysHit;
                BeamFootprint footprint;
                boolean geometryMatch = cached != null
                        && close(cached.origin, origin) && closeDir(cached.direction, direction)
                        && Math.abs(cached.maxLength - maxLength) < 1e-4
                        && Math.abs(cached.angle - angle) < 1e-4;
                long recheckTicks = STATIC_RECHECK_BASE_TICKS + Math.floorMod(key.hashCode(), STATIC_RECHECK_JITTER_TICKS);
                boolean expired = geometryMatch && tick - cached.tick >= recheckTicks;
                boolean canUseCached = geometryMatch && (!expired || staticSpotRechecks >= MAX_STATIC_SPOT_RECHECKS);
                if (canUseCached) {
                    cached.lastUsedTick = tick;
                    hit = cached.hit;
                    length = cached.length;
                    minHitLength = cached.minHitLength;
                    maxHitLength = cached.maxHitLength;
                    planar = cached.planar;
                    allRaysHit = cached.allRaysHit;
                    footprint = cached.footprint;
                } else {
                    if (expired) staticSpotRechecks++;
                    var ignore = fixture.pos();
                    hit = clipLight(level, player, origin, end, ignore, null);
                    length = hit.getLocation().distanceTo(origin);
                    minHitLength = length;
                    maxHitLength = length;
                    planar = false;
                    allRaysHit = false;
                    long probeNanos = nowNs;
                    Vec3 probeDir = direction;
                    double radius = aperture + length * slope;
                    if (hit.getType() == HitResult.Type.BLOCK) {
                        boolean reuseProbes = cached != null
                                && cached.hit.getType() == HitResult.Type.BLOCK
                                && (nowNs - cached.probeNanos) < PROBE_RECHECK_NS
                                && cached.hit.getDirection() == hit.getDirection()
                                && Math.abs(length - cached.length) < 0.35
                                && cached.probeDir.dot(direction) > 0.9994;
                        if (reuseProbes) {
                            planar = cached.planar;
                            allRaysHit = cached.allRaysHit;
                            double delta = length - cached.length;
                            minHitLength = Math.min(length, Math.max(0.0, cached.minHitLength + delta));
                            maxHitLength = Math.max(length, Math.min(maxLength, cached.maxHitLength + delta));
                            probeNanos = cached.probeNanos;
                            probeDir = cached.probeDir;
                        } else {
                            var centerLoc = hit.getLocation();
                            var centerFace = hit.getDirection();
                            var centerNormal = Vec3.atLowerCornerOf(centerFace.getNormal());
                            var right = BeamFootprint.rightOf(direction);
                            var up = direction.cross(right).normalize();
                            double probeDist = Math.max(0.5, length);
                            double probeRadius = Math.clamp(radius * 0.65, 0.25, 2.5);
                            var probeCenter = origin.add(direction.scale(probeDist));
                            planar = true;
                            allRaysHit = true;
                            for (int p = 0; p < 4; p++) {
                                double rx = p == 0 ? probeRadius : p == 1 ? -probeRadius : 0.0;
                                double uy = p == 2 ? probeRadius : p == 3 ? -probeRadius : 0.0;
                                var target = probeCenter.add(right.scale(rx)).add(up.scale(uy));
                                var rayDir = target.subtract(origin).normalize();
                                var pHit = clipLight(level, player, origin, origin.add(rayDir.scale(maxLength)), ignore, null);
                                if (pHit.getType() != HitResult.Type.BLOCK) {
                                    allRaysHit = false;
                                    double denom = -rayDir.dot(centerNormal);
                                    double planeT = denom > 1e-4
                                            ? origin.subtract(centerLoc).dot(centerNormal) / denom
                                            : Double.POSITIVE_INFINITY;
                                    if (planeT <= maxLength - PLANAR_TOLERANCE) {
                                        planar = false;
                                    }
                                } else {
                                    double pLen = pHit.getLocation().distanceTo(origin);
                                    if (pLen < minHitLength) minHitLength = pLen;
                                    if (pLen > maxHitLength) maxHitLength = pLen;
                                    if (pHit.getDirection() != centerFace
                                            || Math.abs(pHit.getLocation().subtract(centerLoc).dot(centerNormal)) > PLANAR_TOLERANCE) {
                                        planar = false;
                                    }
                                }
                            }
                        }
                        footprint = BeamFootprint.at(hit, direction, radius, planar);
                    } else {
                        footprint = null;
                    }
                    if (cached == null) {
                        cached = new CachedClip();
                        clips.put(key, cached);
                    }
                    cached.update(origin, direction, maxLength, angle, tick, probeNanos, probeDir, hit,
                            length, minHitLength, maxHitLength, planar, allRaysHit, footprint);
                }
                activeTraces.add(new Trace(fixture.id(), fixture.pos(), emitter, count, state, origin, direction,
                        aperture, slope, tanHalf, length, minHitLength, maxHitLength, planar, allRaysHit, footprint, hit));
                if (footprint != null) surfaceKeys.add(key);
            }
        }
        var clipIter = clips.entrySet().iterator();
        while (clipIter.hasNext()) {
            var entry = clipIter.next();
            if (tick - entry.getValue().lastUsedTick >= CLIP_EVICT_GRACE_TICKS
                    || ClientFixtures.byId(entry.getKey().id()) == null) {
                clipIter.remove();
            }
        }
        var laserIter = laserClips.entrySet().iterator();
        while (laserIter.hasNext()) {
            var entry = laserIter.next();
            if (tick - entry.getValue().lastUsedTick >= CLIP_EVICT_GRACE_TICKS
                    || ClientFixtures.byId(entry.getKey().id()) == null) {
                laserIter.remove();
            }
        }
        SurfaceLightMeshes.retain(surfaceKeys, tick);
    }

    static Vec3 fanRight(Vec3 forward, double rollDegrees) {
        double rx = forward.z, ry = 0, rz = -forward.x;
        double len = Math.sqrt(rx * rx + rz * rz);
        if (len < 1e-4) { rx = 1; ry = 0; rz = 0; }
        else { rx /= len; rz /= len; }
        double rad = Math.toRadians(rollDegrees);
        double c = Math.cos(rad), s = Math.sin(rad);
        double cx = forward.y * rz - forward.z * ry;
        double cy = forward.z * rx - forward.x * rz;
        double cz = forward.x * ry - forward.y * rx;
        return new Vec3(rx * c + cx * s, ry * c + cy * s, rz * c + cz * s).normalize();
    }

    private static boolean close(Vec3 a, Vec3 b) {
        return Math.abs(a.x - b.x) < 1e-4 && Math.abs(a.y - b.y) < 1e-4 && Math.abs(a.z - b.z) < 1e-4;
    }

    private static boolean closeDir(Vec3 a, Vec3 b) {
        return Math.abs(a.x - b.x) < DIR_CACHE_EPS
                && Math.abs(a.y - b.y) < DIR_CACHE_EPS
                && Math.abs(a.z - b.z) < DIR_CACHE_EPS;
    }

    static List<Trace> active() { return activeTraces; }
    static List<LaserTrace> activeLasers() { return activeLasers; }

    public static void clear() {
        clips.clear();
        laserClips.clear();
        stateBoxCache.clear();
        shapeBoxCache.clear();
        activeTraces.clear();
        activeLasers.clear();
        java.util.Arrays.fill(chunkCacheSections, null);
        java.util.Arrays.fill(chunkCacheStamp, 0);
        chunkCacheLevel = null;
        SurfaceLightMeshes.clear();
    }

    record Trace(UUID fixtureId, BlockPos fixturePos, int emitter, int emitterCount,
                 EffectEvaluator.Output state, Vec3 origin, Vec3 direction, double aperture, double slope, double tanHalf,
                 double length, double minHitLength, double maxHitLength, boolean planar, boolean allRaysHit,
                 BeamFootprint footprint, BlockHitResult hit) {
        double radiusAt(double distance) { return aperture + distance * slope; }
    }

    record LaserTrace(UUID fixtureId, BlockPos fixturePos, int emitter,
                      EffectEvaluator.Output state, Vec3 origin, Vec3 direction, Vec3 fanRight,
                      Vec3[] dirs, double[] lengths, boolean[] hitFlags, Vec3[] hitNormals) {}

    private static final class CachedClip {
        Vec3 origin;
        Vec3 direction;
        double maxLength;
        double angle;
        long tick;
        long lastUsedTick;
        long probeNanos;
        Vec3 probeDir;
        BlockHitResult hit;
        double length;
        double minHitLength;
        double maxHitLength;
        boolean planar;
        boolean allRaysHit;
        BeamFootprint footprint;

        void update(Vec3 origin, Vec3 direction, double maxLength, double angle, long tick,
                    long probeNanos, Vec3 probeDir, BlockHitResult hit,
                    double length, double minHitLength, double maxHitLength,
                    boolean planar, boolean allRaysHit, BeamFootprint footprint) {
            this.origin = origin;
            this.direction = direction;
            this.maxLength = maxLength;
            this.angle = angle;
            this.tick = tick;
            this.lastUsedTick = tick;
            this.probeNanos = probeNanos;
            this.probeDir = probeDir;
            this.hit = hit;
            this.length = length;
            this.minHitLength = minHitLength;
            this.maxHitLength = maxHitLength;
            this.planar = planar;
            this.allRaysHit = allRaysHit;
            this.footprint = footprint;
        }
    }

    private static final class CachedLaser {
        Vec3 origin;
        Vec3 direction;
        double maxLength;
        int rayCount;
        double fanAngle;
        double fanRoll;
        long tick;
        long lastUsedTick;
        Vec3 fanRight;
        Vec3[] dirs;
        double[] lengths;
        boolean[] hitFlags;
        Vec3[] hitNormals;

        void update(Vec3 origin, Vec3 direction, double maxLength, int rayCount, double fanAngle, double fanRoll,
                    long tick, Vec3 fanRight, Vec3[] dirs, double[] lengths, boolean[] hitFlags, Vec3[] hitNormals) {
            this.origin = origin;
            this.direction = direction;
            this.maxLength = maxLength;
            this.rayCount = rayCount;
            this.fanAngle = fanAngle;
            this.fanRoll = fanRoll;
            this.tick = tick;
            this.lastUsedTick = tick;
            this.fanRight = fanRight;
            this.dirs = dirs;
            this.lengths = lengths;
            this.hitFlags = hitFlags;
            this.hitNormals = hitNormals;
        }
    }
}

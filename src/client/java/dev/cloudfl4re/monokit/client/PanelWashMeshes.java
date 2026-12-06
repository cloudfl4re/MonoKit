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
import net.minecraft.world.phys.Vec3;

public final class PanelWashMeshes {
    private static final long CACHE_TTL_TICKS = 40;
    private static final int FORWARD_RANGE = 4;
    private static final int LATERAL_RANGE = 2;
    private static final int VERTICAL_RANGE = 2;
    private static final double MAX_FACE_DIST_SQ = 4.45 * 4.45;
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final HashMap<UUID, Patch> meshes = new HashMap<>();

    private PanelWashMeshes() {}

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
        var forward = facingDirection(fixture.facing());
        var fixtureState = level != null && level.hasChunkAt(pos) ? level.getBlockState(pos) : null;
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

    static Patch get(ClientFixture fixture, int[] buildBudget) {
        var minecraft = Minecraft.getInstance();
        var level = minecraft.level;
        var player = minecraft.player;
        if (level == null || player == null) return null;

        var id = fixture.id();
        var pos = fixture.pos();
        var forward = facingDirection(fixture.facing());
        var fixtureState = level.hasChunkAt(pos) ? level.getBlockState(pos) : null;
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
        var cached = meshes.get(id);
        boolean samePlacement = cached != null
                && cached.anchorX == pos.getX() && cached.anchorY == pos.getY() && cached.anchorZ == pos.getZ()
                && cached.forward == forward && cached.stateTag == stateTag;
        if (samePlacement && tick < cached.expiresAt) {
            return cached;
        }
        if (buildBudget[0] <= 0) {
            return samePlacement ? cached : null;
        }
        buildBudget[0]--;

        int anchorX = pos.getX(), anchorY = pos.getY(), anchorZ = pos.getZ();
        int fx = forward.getStepX(), fz = forward.getStepZ();
        int rx = -fz, rz = fx;
        var lightVec = lightWorldOrigin(fixture.kind(), pos, forward, mount, vertical, slot);
        double lightX = lightVec.x;
        double lightY = lightVec.y;
        double lightZ = lightVec.z;
        double lightRelX = lightX - anchorX;
        double lightRelY = lightY - anchorY;
        double lightRelZ = lightZ - anchorZ;

        var mutablePos = new BlockPos.MutableBlockPos();
        var neighborPos = new BlockPos.MutableBlockPos();
        var random = RandomSource.create(0);
        var blockRenderer = minecraft.getBlockRenderer();
        var blockColors = minecraft.getBlockColors();
        var modelDataManager = level.getModelDataManager();

        BufferBuilder buffer = null;
        int triangles = 0;
        for (int df = 0; df <= FORWARD_RANGE; df++) {
            for (int dl = -LATERAL_RANGE; dl <= LATERAL_RANGE; dl++) {
                for (int dy = -VERTICAL_RANGE; dy <= VERTICAL_RANGE; dy++) {
                    if (df == 0 && dl == 0 && dy == 0) continue;
                    int bx = anchorX + fx * df + rx * dl;
                    int by = anchorY + dy;
                    int bz = anchorZ + fz * df + rz * dl;
                    mutablePos.set(bx, by, bz);
                    if (!level.hasChunkAt(mutablePos)) continue;
                    var state = level.getBlockState(mutablePos);
                    if (state.getRenderShape() != RenderShape.MODEL) continue;

                    var model = blockRenderer.getBlockModel(state);
                    var data = model.getModelData(level, mutablePos, state, modelDataManager.getAt(mutablePos));
                    long seed = state.getSeed(mutablePos);

                    for (int d = 0; d < DIRECTIONS.length; d++) {
                        Direction dir = DIRECTIONS[d];
                        neighborPos.setWithOffset(mutablePos, dir);
                        if (level.getBlockState(neighborPos).isSolidRender(level, neighborPos)) continue;

                        int nx = dir.getStepX(), ny = dir.getStepY(), nz = dir.getStepZ();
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

                        var targetPos = mutablePos.immutable();
                        var targetVec = new Vec3(fcX + nx * 0.05, fcY + ny * 0.05, fcZ + nz * 0.05);
                        if (BeamOcclusion.isOccluded(level, player, lightVec, targetVec, pos, targetPos)) continue;

                        float shade = (float) Math.clamp(0.18 + 0.82 * ndl, 0.18, 1.0);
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

        VertexBuffer vbo = null;
        if (buffer != null) {
            var mesh = buffer.build();
            if (mesh != null) {
                if (triangles > 0) {
                    vbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
                    vbo.bind();
                    vbo.upload(mesh);
                    VertexBuffer.unbind();
                } else {
                    mesh.close();
                }
            }
        }
        if (cached != null) cached.close();
        long ttl = cached == null ? (20L + Math.floorMod(id.hashCode(), 20)) : CACHE_TTL_TICKS;
        var patch = new Patch(forward, anchorX, anchorY, anchorZ, stateTag,
                (float) lightRelX, (float) lightRelY, (float) lightRelZ, tick + ttl, vbo);
        meshes.put(id, patch);
        return patch;
    }

    private static void append(BufferBuilder buffer, BakedQuad quad, int bx, int by, int bz,
                               int anchorX, int anchorY, int anchorZ, Direction normal, int tint, float shade) {
        var raw = quad.getVertices();
        int stride = raw.length / 4;
        float[] px = new float[4], py = new float[4], pz = new float[4], pu = new float[4], pv = new float[4];
        float offX = normal.getStepX() * 0.003f, offY = normal.getStepY() * 0.003f, offZ = normal.getStepZ() * 0.003f;
        for (int index = 0; index < 4; index++) {
            int start = index * stride;
            px[index] = Float.intBitsToFloat(raw[start]) + bx - anchorX + offX;
            py[index] = Float.intBitsToFloat(raw[start + 1]) + by - anchorY + offY;
            pz[index] = Float.intBitsToFloat(raw[start + 2]) + bz - anchorZ + offZ;
            pu[index] = Float.intBitsToFloat(raw[start + 4]);
            pv[index] = Float.intBitsToFloat(raw[start + 5]);
        }
        int r = Math.clamp(Math.round(((tint >> 16) & 255) * shade), 0, 255);
        int g = Math.clamp(Math.round(((tint >> 8) & 255) * shade), 0, 255);
        int b = Math.clamp(Math.round((tint & 255) * shade), 0, 255);
        emit(buffer, px[0], py[0], pz[0], pu[0], pv[0], r, g, b);
        emit(buffer, px[1], py[1], pz[1], pu[1], pv[1], r, g, b);
        emit(buffer, px[2], py[2], pz[2], pu[2], pv[2], r, g, b);
        emit(buffer, px[0], py[0], pz[0], pu[0], pv[0], r, g, b);
        emit(buffer, px[2], py[2], pz[2], pu[2], pv[2], r, g, b);
        emit(buffer, px[3], py[3], pz[3], pu[3], pv[3], r, g, b);
    }

    private static void emit(BufferBuilder buffer, float x, float y, float z, float u, float v, int r, int g, int b) {
        buffer.addVertex(x, y, z).setUv(u, v).setColor(r, g, b, 255);
    }

    static final class Patch {
        final Direction forward;
        final int anchorX, anchorY, anchorZ, stateTag;
        final float lightRelX, lightRelY, lightRelZ;
        final long expiresAt;
        final VertexBuffer vbo;

        Patch(Direction forward, int anchorX, int anchorY, int anchorZ, int stateTag,
              float lightRelX, float lightRelY, float lightRelZ, long expiresAt, VertexBuffer vbo) {
            this.forward = forward;
            this.anchorX = anchorX;
            this.anchorY = anchorY;
            this.anchorZ = anchorZ;
            this.stateTag = stateTag;
            this.lightRelX = lightRelX;
            this.lightRelY = lightRelY;
            this.lightRelZ = lightRelZ;
            this.expiresAt = expiresAt;
            this.vbo = vbo;
        }

        void close() {
            if (vbo == null) return;
            if (RenderSystem.isOnRenderThread()) vbo.close();
            else RenderSystem.recordRenderCall(vbo::close);
        }
    }
}

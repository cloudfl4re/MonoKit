package dev.cloudfl4re.monokit.console.region;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.cloudfl4re.monokit.console.ConsoleHost;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class MkcSceneExporter {
    private static final Gson GSON = new GsonBuilder().create();
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Direction[] FACE_DIRS = {
            Direction.EAST, Direction.WEST, Direction.UP, Direction.DOWN, Direction.SOUTH, Direction.NORTH
    };
    private static final AtomicBoolean EXPORTING = new AtomicBoolean(false);

    private MkcSceneExporter() {}

    public static void exportAsync(String rawName) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        if (!MkcSelectionState.hasBoth()) {
            mc.player.displayClientMessage(Component.literal("[MKC] 请先使用 /mkc tool 或 /mkc pos1 /mkc pos2 设置两点选区"), false);
            return;
        }
        ResourceLocation dim = MkcSelectionState.dimension();
        if (!dim.equals(mc.level.dimension().location())) {
            mc.player.displayClientMessage(Component.literal("[MKC] 当前维度与选区维度不一致，请重新选区"), false);
            return;
        }
        long vol = MkcSelectionState.volume();
        if (vol <= 0 || vol > MkcSelectionState.MAX_VOLUME) {
            mc.player.displayClientMessage(Component.literal("[MKC] 选区体积过大 (" + vol + " 格)，上限 " + MkcSelectionState.MAX_VOLUME + " 格"), false);
            return;
        }
        if (!EXPORTING.compareAndSet(false, true)) {
            mc.player.displayClientMessage(Component.literal("[MKC] 正在导出上一份场景，请稍候"), false);
            return;
        }

        try {
            String safeName = sanitizeName(rawName, dim);
            MkcAppDirResolver.ResolvedDir resolved = MkcAppDirResolver.resolve();
            CapturedScene captured = captureOnClientThread(mc, mc.level, dim, safeName);
            mc.player.displayClientMessage(Component.literal("[MKC] 已采样 " + captured.blocks.size() + " 个方块，正在写入 " + resolved.path()), false);

            Thread.ofPlatform().daemon().name("MonoKit-mkc-export").start(() -> {
                try {
                    writeToDisk(resolved.path(), captured);
                    mc.execute(() -> {
                        if (mc.player != null) {
                            String extra = captured.skippedModBlocks > 0
                                    ? ("，已忽略非原版/MonoKit 方块 " + captured.skippedModBlocks + " 个")
                                    : "";
                            mc.player.displayClientMessage(Component.literal(
                                    "[MKC] 导出完成: " + resolved.path().resolve(safeName + ".json")
                                            + " (原版方块 " + captured.blocks.size()
                                            + "，灯具 " + captured.fixtures.size()
                                            + "，桁架 " + captured.trusses.size() + extra + ")"), false);
                        }
                    });
                } catch (Exception ex) {
                    mc.execute(() -> {
                        if (mc.player != null) {
                            mc.player.displayClientMessage(Component.literal("[MKC] 导出失败: " + ex.getMessage()), false);
                        }
                    });
                } finally {
                    EXPORTING.set(false);
                }
            });
        } catch (Exception ex) {
            EXPORTING.set(false);
            mc.player.displayClientMessage(Component.literal("[MKC] 采样失败: " + ex.getMessage()), false);
        }
    }

    private static String sanitizeName(String rawName, ResourceLocation dim) {
        if (rawName != null && !rawName.isBlank()) {
            String cleaned = rawName.trim().replaceAll("[^a-zA-Z0-9._\\-\\u4e00-\\u9fa5]", "_");
            if (!cleaned.isBlank() && !".".equals(cleaned) && !"..".equals(cleaned)) {
                return cleaned.length() > 64 ? cleaned.substring(0, 64) : cleaned;
            }
        }
        String dimPart = dim.getPath().replaceAll("[^a-zA-Z0-9._\\-]", "_");
        return dimPart + "-" + FILE_TIME.format(LocalDateTime.now());
    }

    private static CapturedScene captureOnClientThread(Minecraft mc, ClientLevel level, ResourceLocation dim, String name) {
        BlockPos origin = MkcSelectionState.pos1();
        BlockPos min = MkcSelectionState.minPos();
        BlockPos max = MkcSelectionState.maxPos();

        Map<String, JsonObject> snapshotFixturesByPos = new HashMap<>();
        Map<String, String> stageNamesById = new HashMap<>();
        parseSnapshotIndex(ConsoleHost.currentSnapshotJson(), snapshotFixturesByPos, stageNamesById);

        List<PaletteEntry> palette = new ArrayList<>();
        Map<String, Integer> paletteIndex = new HashMap<>();
        List<int[]> blocks = new ArrayList<>();
        List<JsonObject> trusses = new ArrayList<>();
        List<JsonObject> fixtures = new ArrayList<>();
        int skippedModBlocks = 0;

        var blockRenderer = mc.getBlockRenderer();
        var blockColors = mc.getBlockColors();
        RandomSource random = RandomSource.create(42L);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        int minX = min.getX(), minY = min.getY(), minZ = min.getZ();
        int maxX = max.getX(), maxY = max.getY(), maxZ = max.getZ();
        int ox = origin.getX(), oy = origin.getY(), oz = origin.getZ();

        for (int bx = minX; bx <= maxX; bx++) {
            for (int bz = minZ; bz <= maxZ; bz++) {
                if (!level.hasChunk(bx >> 4, bz >> 4)) continue;
                for (int by = minY; by <= maxY; by++) {
                    cursor.set(bx, by, bz);
                    BlockState state = level.getBlockState(cursor);
                    if (state.isAir()) continue;

                    ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
                    String ns = id.getNamespace();
                    int rx = bx - ox, ry = by - oy, rz = bz - oz;

                    if ("monokit".equals(ns)) {
                        handleMonoKitBlock(id, state, rx, ry, rz, bx, by, bz, dim.toString(),
                                snapshotFixturesByPos, stageNamesById, trusses, fixtures);
                        continue;
                    }
                    if (!"minecraft".equals(ns)) {
                        skippedModBlocks++;
                        continue;
                    }
                    if (state.getRenderShape() == RenderShape.INVISIBLE && state.getFluidState().isEmpty()) {
                        continue;
                    }

                    List<double[]> aabbs = extractBoxes(level, cursor, state);
                    if (aabbs.isEmpty()) continue;

                    boolean fullCube = state.isSolidRender(level, cursor) && aabbs.size() == 1 && isUnitBox(aabbs.get(0));
                    boolean isFluid = !state.getFluidState().isEmpty();
                    String layer = resolveRenderLayer(state, isFluid);
                    boolean transparent = !"solid".equals(layer) || !state.canOcclude() || !fullCube;
                    int lightLevel = state.getLightEmission(level, cursor);
                    boolean occludesBeam = state.canOcclude() && !state.getCollisionShape(level, cursor).isEmpty();

                    BakedModel model = blockRenderer.getBlockModel(state);
                    FaceSample[] faces = new FaceSample[6];
                    StringBuilder sig = new StringBuilder(128);
                    sig.append(id).append('|').append(layer).append('|');
                    Map<String, String> props = extractProps(state);
                    for (var e : props.entrySet()) {
                        sig.append(e.getKey()).append('=').append(e.getValue()).append(',');
                    }
                    sig.append('|').append(fullCube ? 1 : 0).append(transparent ? 1 : 0).append(lightLevel);

                    for (int f = 0; f < 6; f++) {
                        Direction dir = FACE_DIRS[f];
                        faces[f] = sampleFace(level, cursor, state, model, dir, isFluid, blockColors, random);
                        sig.append('|').append(faces[f].tint).append(':').append(faces[f].avgColor);
                    }
                    List<QuadSample> quads = (!fullCube || !"solid".equals(layer)) && !isFluid
                            ? extractBakedQuads(level, cursor, state, model, blockColors, random)
                            : List.of();
                    if (!quads.isEmpty()) {
                        sig.append("|q").append(quads.size());
                        for (QuadSample q : quads) {
                            sig.append(':').append(q.tint).append(',').append(q.cull);
                        }
                    } else if (!fullCube) {
                        for (double[] b : aabbs) {
                            sig.append('|').append(Math.round(b[0] * 1000)).append(',').append(Math.round(b[1] * 1000))
                                    .append(',').append(Math.round(b[2] * 1000)).append(',').append(Math.round(b[3] * 1000))
                                    .append(',').append(Math.round(b[4] * 1000)).append(',').append(Math.round(b[5] * 1000));
                        }
                    }

                    String key = sig.toString();
                    Integer pIdx = paletteIndex.get(key);
                    if (pIdx == null) {
                        pIdx = palette.size();
                        paletteIndex.put(key, pIdx);
                        palette.add(new PaletteEntry(id.toString(), layer, props, fullCube, transparent, lightLevel, occludesBeam, aabbs, faces, quads));
                    }
                    blocks.add(new int[]{rx, ry, rz, pIdx});
                }
            }
        }

        int[] boundsMin = {minX - ox, minY - oy, minZ - oz};
        int[] boundsMax = {maxX - ox, maxY - oy, maxZ - oz};
        return new CapturedScene(name, dim.toString(), ox, oy, oz, boundsMin, boundsMax,
                palette, blocks, trusses, fixtures, skippedModBlocks);
    }

    private static void handleMonoKitBlock(
            ResourceLocation id, BlockState state,
            int rx, int ry, int rz, int wx, int wy, int wz, String dim,
            Map<String, JsonObject> snapshotFixturesByPos, Map<String, String> stageNamesById,
            List<JsonObject> trusses, List<JsonObject> fixtures) {
        String kind = id.getPath();
        Map<String, String> props = extractProps(state);
        String part = props.get("part");
        if (part != null && !"0".equals(part)) {
            return;
        }
        String facing = props.getOrDefault("facing", "north");
        String mount = props.getOrDefault("mount", "floor");
        String slot = props.getOrDefault("slot", "bottom");
        boolean vertical = "true".equals(props.get("vertical"));

        if (kind.startsWith("truss") || kind.endsWith("_speaker")) {
            var obj = new JsonObject();
            obj.addProperty("x", rx);
            obj.addProperty("y", ry);
            obj.addProperty("z", rz);
            obj.addProperty("worldX", wx);
            obj.addProperty("worldY", wy);
            obj.addProperty("worldZ", wz);
            obj.addProperty("kind", kind);
            obj.addProperty("facing", facing);
            obj.addProperty("mount", mount);
            trusses.add(obj);
            return;
        }

        var obj = new JsonObject();
        String posKey = dim + ":" + wx + ":" + wy + ":" + wz;
        JsonObject snapFix = snapshotFixturesByPos.get(posKey);
        if (snapFix == null) {
            snapFix = snapshotFixturesByPos.get("*:" + wx + ":" + wy + ":" + wz);
        }
        if (snapFix != null) {
            String fId = getStr(snapFix, "id", "");
            String fName = getStr(snapFix, "name", kind + " · " + rx + ", " + ry + ", " + rz);
            String fGroup = getStr(snapFix, "group", "");
            String fStageId = getStr(snapFix, "stageId", "");
            obj.addProperty("id", fId);
            obj.addProperty("name", fName);
            obj.addProperty("group", fGroup);
            obj.addProperty("stageId", fStageId);
            obj.addProperty("stageName", stageNamesById.getOrDefault(fStageId, ""));
            if (snapFix.has("state") && snapFix.get("state").isJsonObject()) {
                obj.add("initialState", snapFix.get("state").deepCopy());
            }
        } else {
            obj.addProperty("id", "");
            obj.addProperty("name", kind + " · " + rx + ", " + ry + ", " + rz);
            obj.addProperty("group", "");
            obj.addProperty("stageId", "");
            obj.addProperty("stageName", "");
        }
        obj.addProperty("kind", kind);
        obj.addProperty("x", rx);
        obj.addProperty("y", ry);
        obj.addProperty("z", rz);
        obj.addProperty("worldX", wx);
        obj.addProperty("worldY", wy);
        obj.addProperty("worldZ", wz);
        obj.addProperty("facing", facing);
        obj.addProperty("mount", mount);
        obj.addProperty("slot", slot);
        obj.addProperty("vertical", vertical);
        fixtures.add(obj);
    }

    private static void parseSnapshotIndex(String json, Map<String, JsonObject> byPos, Map<String, String> stageNames) {
        if (json == null || json.isBlank() || "{}".equals(json.trim())) return;
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (root.has("stages") && root.get("stages").isJsonArray()) {
                for (JsonElement el : root.getAsJsonArray("stages")) {
                    if (!el.isJsonObject()) continue;
                    JsonObject st = el.getAsJsonObject();
                    String id = getStr(st, "id", "");
                    String name = getStr(st, "name", "");
                    if (!id.isEmpty()) stageNames.put(id, name);
                }
            }
            if (root.has("fixtures") && root.get("fixtures").isJsonArray()) {
                for (JsonElement el : root.getAsJsonArray("fixtures")) {
                    if (!el.isJsonObject()) continue;
                    JsonObject f = el.getAsJsonObject();
                    String dim = getStr(f, "dimension", "");
                    int x = getInt(f, "x", 0);
                    int y = getInt(f, "y", 0);
                    int z = getInt(f, "z", 0);
                    byPos.put(dim + ":" + x + ":" + y + ":" + z, f);
                    byPos.put("*:" + x + ":" + y + ":" + z, f);
                }
            }
        } catch (RuntimeException ignored) {
        }
    }

    private static List<double[]> extractBoxes(ClientLevel level, BlockPos pos, BlockState state) {
        if (!state.getFluidState().isEmpty() && state.getShape(level, pos).isEmpty()) {
            List<double[]> fluidBox = new ArrayList<>(1);
            fluidBox.add(new double[]{0.0, 0.0, 0.0, 1.0, 0.875, 1.0});
            return fluidBox;
        }
        VoxelShape shape = state.getShape(level, pos);
        if (shape.isEmpty()) {
            shape = state.getCollisionShape(level, pos);
        }
        if (shape.isEmpty()) {
            if (state.getRenderShape() == RenderShape.MODEL) {
                List<double[]> fallback = new ArrayList<>(1);
                fallback.add(new double[]{0.0, 0.0, 0.0, 1.0, 1.0, 1.0});
                return fallback;
            }
            return List.of();
        }
        List<AABB> raw = shape.toAabbs();
        List<double[]> out = new ArrayList<>(raw.size());
        for (AABB b : raw) {
            out.add(new double[]{
                    round4(b.minX), round4(b.minY), round4(b.minZ),
                    round4(b.maxX), round4(b.maxY), round4(b.maxZ)
            });
        }
        return out;
    }

    private static boolean isUnitBox(double[] b) {
        return b[0] <= 0.001 && b[1] <= 0.001 && b[2] <= 0.001
                && b[3] >= 0.999 && b[4] >= 0.999 && b[5] >= 0.999;
    }

    private static FaceSample sampleFace(
            ClientLevel level, BlockPos pos, BlockState state,
            BakedModel model, Direction dir, boolean isFluid,
            net.minecraft.client.color.block.BlockColors blockColors, RandomSource random) {
        if (isFluid) {
            boolean lava = state.getFluidState().is(net.minecraft.tags.FluidTags.LAVA);
            int tint = lava ? 0xffffff : (BiomeColors.getAverageWaterColor(level, pos) & 0xffffff);
            int avgColor = lava ? 0xd45a12 : 0xd8d8d8;
            return new FaceSample(tint, avgColor);
        }
        int tint = 0xffffff;
        random.setSeed(42L);
        List<BakedQuad> quads = model.getQuads(state, dir, random);
        if (quads.isEmpty()) {
            random.setSeed(42L);
            quads = model.getQuads(state, null, random);
        }
        if (!quads.isEmpty()) {
            BakedQuad q = quads.getFirst();
            if (q.isTinted()) {
                int c = blockColors.getColor(state, level, pos, q.getTintIndex());
                if (c != -1) tint = c & 0xffffff;
            }
        }
        int mapColor = state.getMapColor(level, pos).col & 0xffffff;
        int avgColor = tint != 0xffffff ? 0xd8d8d8 : (mapColor != 0 ? mapColor : 0x6e6e77);
        return new FaceSample(tint, avgColor);
    }

    private static Map<String, String> extractProps(BlockState state) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Property<?> prop : state.getProperties()) {
            out.put(prop.getName(), propValue(state, prop));
        }
        return out;
    }

    private static <T extends Comparable<T>> String propValue(BlockState state, Property<T> prop) {
        return prop.getName(state.getValue(prop));
    }

    private static void writeToDisk(Path dir, CapturedScene scene) throws IOException {
        Files.createDirectories(dir);

        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        root.addProperty("name", scene.name);
        root.addProperty("exportedAt", System.currentTimeMillis());
        root.addProperty("dimension", scene.dimension);

        JsonObject originObj = new JsonObject();
        originObj.addProperty("x", scene.originX);
        originObj.addProperty("y", scene.originY);
        originObj.addProperty("z", scene.originZ);
        root.add("origin", originObj);

        JsonObject boundsObj = new JsonObject();
        JsonArray bMin = new JsonArray();
        for (int v : scene.boundsMin) bMin.add(v);
        JsonArray bMax = new JsonArray();
        for (int v : scene.boundsMax) bMax.add(v);
        boundsObj.add("min", bMin);
        boundsObj.add("max", bMax);
        root.add("bounds", boundsObj);

        JsonArray paletteArr = new JsonArray();
        for (PaletteEntry pe : scene.palette) {
            JsonObject pObj = new JsonObject();
            pObj.addProperty("id", pe.id);
            pObj.addProperty("layer", pe.layer);
            JsonObject propsObj = new JsonObject();
            for (var e : pe.props.entrySet()) {
                propsObj.addProperty(e.getKey(), e.getValue());
            }
            pObj.add("props", propsObj);
            pObj.addProperty("fullCube", pe.fullCube);
            pObj.addProperty("transparent", pe.transparent);
            pObj.addProperty("lightLevel", pe.lightLevel);
            pObj.addProperty("occludesBeam", pe.occludesBeam);
            JsonArray boxArr = new JsonArray();
            for (double[] box : pe.aabbs) {
                JsonArray one = new JsonArray();
                for (double v : box) one.add(v);
                boxArr.add(one);
            }
            pObj.add("aabbs", boxArr);
            JsonArray faceArr = new JsonArray();
            for (FaceSample f : pe.faces) {
                JsonObject fObj = new JsonObject();
                fObj.addProperty("tint", f.tint);
                fObj.addProperty("avgColor", f.avgColor);
                faceArr.add(fObj);
            }
            pObj.add("faces", faceArr);
            if (!pe.quads.isEmpty()) {
                JsonArray quadArr = new JsonArray();
                for (QuadSample q : pe.quads) {
                    JsonObject qObj = new JsonObject();
                    JsonArray vArr = new JsonArray();
                    for (double d : q.v) vArr.add(d);
                    JsonArray nArr = new JsonArray();
                    for (double d : q.n) nArr.add(d);
                    qObj.add("v", vArr);
                    qObj.add("n", nArr);
                    qObj.addProperty("tint", q.tint);
                    qObj.addProperty("cull", q.cull);
                    quadArr.add(qObj);
                }
                pObj.add("quads", quadArr);
            }
            paletteArr.add(pObj);
        }
        root.add("palette", paletteArr);

        JsonArray blocksArr = new JsonArray();
        for (int[] b : scene.blocks) {
            JsonArray entry = new JsonArray();
            entry.add(b[0]);
            entry.add(b[1]);
            entry.add(b[2]);
            entry.add(b[3]);
            blocksArr.add(entry);
        }
        root.add("blocks", blocksArr);

        JsonArray trussesArr = new JsonArray();
        for (JsonObject t : scene.trusses) trussesArr.add(t);
        root.add("trusses", trussesArr);

        JsonArray fixturesArr = new JsonArray();
        for (JsonObject f : scene.fixtures) fixturesArr.add(f);
        root.add("fixtures", fixturesArr);

        String jsonFileName = scene.name + ".json";
        Path jsonPending = dir.resolve(jsonFileName + ".pending");
        Path jsonTarget = dir.resolve(jsonFileName);
        Files.writeString(jsonPending, GSON.toJson(root), StandardCharsets.UTF_8);
        atomicReplace(jsonPending, jsonTarget);
    }

    private static void atomicReplace(Path pending, Path target) throws IOException {
        try {
            Files.move(pending, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(pending, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    private static String getStr(JsonObject obj, String key, String fallback) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) return fallback;
        String v = obj.get(key).getAsString();
        return v == null ? fallback : v;
    }

    private static int getInt(JsonObject obj, String key, int fallback) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) return fallback;
        try { return obj.get(key).getAsInt(); } catch (RuntimeException ignored) { return fallback; }
    }

    private static String resolveRenderLayer(BlockState state, boolean isFluid) {
        if (isFluid) {
            return state.getFluidState().is(net.minecraft.tags.FluidTags.LAVA) ? "solid" : "translucent";
        }
        RenderType rt = ItemBlockRenderTypes.getChunkRenderType(state);
        if (rt == RenderType.translucent()) return "translucent";
        if (rt == RenderType.cutout() || rt == RenderType.cutoutMipped()) return "cutout";
        return "solid";
    }

    private static List<QuadSample> extractBakedQuads(
            ClientLevel level, BlockPos pos, BlockState state, BakedModel model,
            net.minecraft.client.color.block.BlockColors blockColors,
            RandomSource random) {
        List<QuadSample> out = new ArrayList<>();
        for (int cull = 0; cull < 6; cull++) {
            random.setSeed(42L);
            for (BakedQuad q : model.getQuads(state, FACE_DIRS[cull], random)) {
                QuadSample qs = sampleQuad(level, pos, state, q, cull, blockColors);
                if (qs != null) out.add(qs);
            }
        }
        random.setSeed(42L);
        for (BakedQuad q : model.getQuads(state, null, random)) {
            QuadSample qs = sampleQuad(level, pos, state, q, -1, blockColors);
            if (qs != null) out.add(qs);
        }
        return out;
    }

    private static QuadSample sampleQuad(
            ClientLevel level, BlockPos pos, BlockState state, BakedQuad q, int cull,
            net.minecraft.client.color.block.BlockColors blockColors) {
        int[] verts = q.getVertices();
        if (verts == null || verts.length < 32) return null;
        double[] data = new double[20];
        for (int k = 0; k < 4; k++) {
            int base = k * 8;
            double vx = Float.intBitsToFloat(verts[base]);
            double vy = Float.intBitsToFloat(verts[base + 1]);
            double vz = Float.intBitsToFloat(verts[base + 2]);
            int dst = k * 5;
            data[dst] = round4(vx);
            data[dst + 1] = round4(vy);
            data[dst + 2] = round4(vz);
            data[dst + 3] = 0.0;
            data[dst + 4] = 0.0;
        }
        double ax = data[5] - data[0], ay = data[6] - data[1], az = data[7] - data[2];
        double bx = data[10] - data[0], by = data[11] - data[1], bz = data[12] - data[2];
        double nx = ay * bz - az * by;
        double ny = az * bx - ax * bz;
        double nz = ax * by - ay * bx;
        double nLen = Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (nLen > 1e-6) {
            nx /= nLen;
            ny /= nLen;
            nz /= nLen;
        } else {
            var step = q.getDirection().step();
            nx = step.x();
            ny = step.y();
            nz = step.z();
        }
        int tint = 0xffffff;
        if (q.isTinted()) {
            int c = blockColors.getColor(state, level, pos, q.getTintIndex());
            if (c != -1) tint = c & 0xffffff;
        }
        return new QuadSample(data, new double[]{round4(nx), round4(ny), round4(nz)}, tint, cull);
    }

    private record FaceSample(int tint, int avgColor) {}
    private record QuadSample(double[] v, double[] n, int tint, int cull) {}
    private record PaletteEntry(String id, String layer, Map<String, String> props, boolean fullCube, boolean transparent,
                                int lightLevel, boolean occludesBeam, List<double[]> aabbs, FaceSample[] faces,
                                List<QuadSample> quads) {}

    private record CapturedScene(
            String name, String dimension,
            int originX, int originY, int originZ,
            int[] boundsMin, int[] boundsMax,
            List<PaletteEntry> palette, List<int[]> blocks,
            List<JsonObject> trusses, List<JsonObject> fixtures,
            int skippedModBlocks) {}
}

package dev.cloudfl4re.monokit.client.model;

import com.google.gson.Gson;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.cloudfl4re.monokit.items.FixturePlacement;
import dev.cloudfl4re.monokit.model.FixtureKind;
import java.io.IOException;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

public final class PixelModels extends SimplePreparableReloadListener<Map<FixtureKind, PixelModel>> {
    private static Map<FixtureKind, PixelModel> models = Map.of();
    private static Map<FixtureKind, Compiled> compiled = Map.of();
    private static double profileLensRadius;
    private static double followLensRadius;

    public static PixelModel get(FixtureKind kind) { return models.get(kind); }
    public static Compiled compiled(FixtureKind kind) { return compiled.get(kind); }

    public static double apertureRadius(FixtureKind kind) {
        return switch (kind) {
            case PROFILE -> profileLensRadius;
            case FOLLOW -> followLensRadius;
            default -> 0;
        };
    }

    @Override
    protected Map<FixtureKind, PixelModel> prepare(ResourceManager resources, ProfilerFiller profiler) {
        var loaded = new EnumMap<FixtureKind, PixelModel>(FixtureKind.class);
        var gson = new Gson();
        for (var kind : FixtureKind.values()) {
            var id = ResourceLocation.fromNamespaceAndPath("monokit", "pixel/" + kind.name().toLowerCase(java.util.Locale.ROOT) + ".json");
            try (var reader = resources.openAsReader(id)) {
                loaded.put(kind, gson.fromJson(reader, PixelModel.class));
            } catch (IOException exception) {
                throw new IllegalStateException("MonoKit: " + id, exception);
            }
        }
        return Map.copyOf(loaded);
    }

    @Override
    protected void apply(Map<FixtureKind, PixelModel> loaded, ResourceManager resources, ProfilerFiller profiler) {
        for (var old : compiled.values()) old.close();
        dev.cloudfl4re.monokit.client.BeamOcclusion.clear();
        dev.cloudfl4re.monokit.client.GlareRenderer.clear();
        dev.cloudfl4re.monokit.client.StaticFixturePass.clear();
        dev.cloudfl4re.monokit.client.PanelHaloRenderer.clear();
        dev.cloudfl4re.monokit.client.PanelWashMeshes.clear();
        profileLensRadius = measureProfileLens(loaded.get(FixtureKind.PROFILE));
        followLensRadius = measureProfileLens(loaded.get(FixtureKind.FOLLOW));
        models = loaded;
        var built = new EnumMap<FixtureKind, Compiled>(FixtureKind.class);
        for (var entry : loaded.entrySet()) {
            built.put(entry.getKey(), compile(entry.getKey(), entry.getValue()));
        }
        compiled = Map.copyOf(built);
    }

    private static float bracketRotationDegrees(FixtureKind kind, FixturePlacement.Mount mount) {
        if (mount == FixturePlacement.Mount.FLOOR) return 0f;
        return switch (kind) {
            case LASER -> mount == FixturePlacement.Mount.WALL ? 90f : 0f;
            case Q7, LINE -> mount == FixturePlacement.Mount.WALL ? -90f : 180f;
            default -> 0f;
        };
    }

    private static Compiled compile(FixtureKind kind, PixelModel model) {
        var base = model.parts().get("base");
        var pan = model.parts().get("pan");
        var head = model.parts().get("head");
        boolean fixed = !kind.emitsLight() || kind.hasFixedFacing() || kind == FixtureKind.LASER;
        boolean truss = kind.isTruss();
        float midThreshold = truss ? 0.09f : 0.06f;
        float farThreshold = truss ? 0.09f : 0.14f;
        if (fixed) {
            float[] headBody = rotateX(head.body(), model.pivot(), model.neutralTilt());
            float[] headLens = rotateX(head.lens(), model.pivot(), model.neutralTilt());
            float[] headEmission = rotateX(head.emission(), model.pivot(), model.neutralTilt());
            float[] bracketBody = concat(base.body(), pan.body(), new float[0]);
            float[] mergedLens = concat(base.lens(), pan.lens(), headLens);
            float[] mergedEmission = concat(base.emission(), pan.emission(), headEmission);
            PanelBounds panelBounds = null;
            if ((kind == FixtureKind.Q7 || kind == FixtureKind.LINE) && mergedEmission.length > 0) {
                panelBounds = measurePanelBounds(mergedEmission);
                mergedEmission = normalizePanelEmissionUv(mergedEmission, panelBounds);
            }
            CompiledPart floorPart = compileFixedVariant(bracketBody, headBody, mergedLens, mergedEmission,
                    model.pivot(), 0f, midThreshold, farThreshold);
            CompiledPart[] mountVariants = new CompiledPart[FixturePlacement.Mount.values().length];
            mountVariants[FixturePlacement.Mount.FLOOR.ordinal()] = floorPart;
            for (var mount : FixturePlacement.Mount.values()) {
                if (mount == FixturePlacement.Mount.FLOOR) continue;
                float angle = bracketRotationDegrees(kind, mount);
                mountVariants[mount.ordinal()] = Math.abs(angle) < 1e-4f
                        ? floorPart
                        : compileFixedVariant(bracketBody, headBody, mergedLens, mergedEmission,
                                model.pivot(), angle, midThreshold, farThreshold);
            }
            return new Compiled(true, model.pivot(), model.neutralTilt(), panelBounds,
                    floorPart, null, null, mountVariants);
        }
        float[] baseMid = filterBySpan(base.body(), midThreshold, base.body());
        float[] panMid = filterBySpan(pan.body(), midThreshold, pan.body());
        float[] headMid = filterBySpan(head.body(), midThreshold, head.body());
        return new Compiled(false, model.pivot(), model.neutralTilt(), null,
                new CompiledPart(base, baseMid, filterBySpan(baseMid, farThreshold, baseMid)),
                new CompiledPart(pan, panMid, filterBySpan(panMid, farThreshold, panMid)),
                new CompiledPart(head, headMid, filterBySpan(headMid, farThreshold, headMid)),
                null);
    }

    private static CompiledPart compileFixedVariant(float[] bracketBody, float[] headBody, float[] mergedLens,
                                                    float[] mergedEmission, float[] pivot, float bracketAngle,
                                                    float midThreshold, float farThreshold) {
        float[] rotatedBracket = Math.abs(bracketAngle) < 1e-4f ? bracketBody : rotateX(bracketBody, pivot, bracketAngle);
        float[] mergedBody = concat(rotatedBracket, headBody, new float[0]);
        float[] mid = filterBySpan(mergedBody, midThreshold, mergedBody);
        float[] far = farThreshold <= midThreshold ? mid : filterBySpan(mid, farThreshold, mid);
        return new CompiledPart(new PixelModel.Part(mergedBody, mergedLens, mergedEmission), mid, far);
    }

    private static float[] filterBySpan(float[] data, float minSpan, float[] fallback) {
        if (data.length == 0) return data;
        int quadStride = PixelModel.VERTEX_STRIDE * 4;
        int kept = 0;
        for (int i = 0; i < data.length; i += quadStride) {
            if (quadSpan(data, i) >= minSpan) kept += quadStride;
        }
        if (kept == 0) return fallback;
        if (kept == data.length) return data;
        float[] out = new float[kept];
        int dst = 0;
        for (int i = 0; i < data.length; i += quadStride) {
            if (quadSpan(data, i) >= minSpan) {
                System.arraycopy(data, i, out, dst, quadStride);
                dst += quadStride;
            }
        }
        return out;
    }

    private static float quadSpan(float[] data, int offset) {
        float minX = data[offset], maxX = minX;
        float minY = data[offset + 1], maxY = minY;
        float minZ = data[offset + 2], maxZ = minZ;
        for (int v = offset + PixelModel.VERTEX_STRIDE, end = offset + PixelModel.VERTEX_STRIDE * 4; v < end; v += PixelModel.VERTEX_STRIDE) {
            float x = data[v], y = data[v + 1], z = data[v + 2];
            if (x < minX) minX = x; else if (x > maxX) maxX = x;
            if (y < minY) minY = y; else if (y > maxY) maxY = y;
            if (z < minZ) minZ = z; else if (z > maxZ) maxZ = z;
        }
        return Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ));
    }

    private static float[] rotateX(float[] vertices, float[] pivot, float degrees) {
        if (vertices.length == 0 || Math.abs(degrees) < 1e-4f) return vertices;
        double rad = Math.toRadians(degrees);
        float cos = (float) Math.cos(rad), sin = (float) Math.sin(rad);
        float py = pivot[1], pz = pivot[2];
        float[] out = new float[vertices.length];
        for (int i = 0; i < vertices.length; i += PixelModel.VERTEX_STRIDE) {
            float dy = vertices[i + 1] - py, dz = vertices[i + 2] - pz;
            float ny = vertices[i + 6], nz = vertices[i + 7];
            out[i] = vertices[i];
            out[i + 1] = py + dy * cos - dz * sin;
            out[i + 2] = pz + dy * sin + dz * cos;
            out[i + 3] = vertices[i + 3];
            out[i + 4] = vertices[i + 4];
            out[i + 5] = vertices[i + 5];
            out[i + 6] = ny * cos - nz * sin;
            out[i + 7] = ny * sin + nz * cos;
        }
        return out;
    }

    private static float[] concat(float[] a, float[] b, float[] c) {
        int total = a.length + b.length + c.length;
        if (total == 0) return new float[0];
        if (b.length == 0 && c.length == 0) return a;
        if (a.length == 0 && c.length == 0) return b;
        if (a.length == 0 && b.length == 0) return c;
        float[] out = new float[total];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        System.arraycopy(c, 0, out, a.length + b.length, c.length);
        return out;
    }

    private static float[] bounds(float[] vertices) {
        float minX = vertices[0], minY = vertices[1], minZ = vertices[2];
        float maxX = minX, maxY = minY, maxZ = minZ;
        for (int i = PixelModel.VERTEX_STRIDE; i < vertices.length; i += PixelModel.VERTEX_STRIDE) {
            float x = vertices[i], y = vertices[i + 1], z = vertices[i + 2];
            if (x < minX) minX = x; else if (x > maxX) maxX = x;
            if (y < minY) minY = y; else if (y > maxY) maxY = y;
            if (z < minZ) minZ = z; else if (z > maxZ) maxZ = z;
        }
        return new float[] {minX, minY, minZ, maxX, maxY, maxZ};
    }

    private static PanelBounds measurePanelBounds(float[] emission) {
        float[] b = bounds(emission);
        float cx = (b[0] + b[3]) * 0.5f;
        float cy = (b[1] + b[4]) * 0.5f;
        float cz = (b[2] + b[5]) * 0.5f;
        float halfW = Math.max(0.01f, (b[3] - b[0]) * 0.5f);
        float halfH = Math.max(0.01f, (b[4] - b[1]) * 0.5f);
        float nx = emission[5], ny = emission[6], nz = emission[7];
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len > 1e-4f) { nx /= len; ny /= len; nz /= len; }
        else { nx = 0f; ny = 0f; nz = -1f; }
        return new PanelBounds(cx, cy, cz, halfW, halfH, nx, ny, nz);
    }

    private static float[] normalizePanelEmissionUv(float[] emission, PanelBounds pb) {
        float[] out = emission.clone();
        float invW = 1f / pb.halfW();
        float invH = 1f / pb.halfH();
        for (int i = 0; i < out.length; i += PixelModel.VERTEX_STRIDE) {
            out[i + 3] = Math.clamp((out[i] - pb.cx()) * invW, -1f, 1f);
            out[i + 4] = Math.clamp((out[i + 1] - pb.cy()) * invH, -1f, 1f);
        }
        return out;
    }

    private static double measureProfileLens(PixelModel model) {
        if (model == null || model.parts() == null || model.parts().get("head") == null) return 0;
        float[] lens = model.parts().get("head").lens();
        if (lens.length == 0) return 0;
        float minX = lens[0], maxX = lens[0], minZ = lens[2], maxZ = lens[2];
        for (int i = PixelModel.VERTEX_STRIDE; i < lens.length; i += PixelModel.VERTEX_STRIDE) {
            minX = Math.min(minX, lens[i]);
            maxX = Math.max(maxX, lens[i]);
            minZ = Math.min(minZ, lens[i + 2]);
            maxZ = Math.max(maxZ, lens[i + 2]);
        }
        return Math.min(maxX - minX, maxZ - minZ) * 0.5;
    }

    private static VertexBuffer uploadStatic(float[] data) {
        if (data.length == 0) return null;
        var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
        for (int i = 0; i < data.length; i += PixelModel.VERTEX_STRIDE) {
            buffer.addVertex(data[i], data[i + 1], data[i + 2])
                    .setColor(255, 255, 255, 255)
                    .setUv(data[i + 3], data[i + 4])
                    .setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(0)
                    .setNormal(data[i + 5], data[i + 6], data[i + 7]);
        }
        var mesh = buffer.build();
        if (mesh == null) return null;
        var vbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
        vbo.bind();
        vbo.upload(mesh);
        VertexBuffer.unbind();
        return vbo;
    }

    private static void closeVbo(VertexBuffer vbo) {
        if (vbo == null) return;
        if (RenderSystem.isOnRenderThread()) vbo.close();
        else RenderSystem.recordRenderCall(vbo::close);
    }

    public static final class CompiledPart {
        final PixelModel.Part part;
        final float[] mid;
        final float[] proxy;
        private boolean uploaded;
        private VertexBuffer vboFull;
        private VertexBuffer vboMid;
        private VertexBuffer vboProxy;
        private VertexBuffer vboLens;

        CompiledPart(PixelModel.Part part, float[] mid, float[] proxy) {
            this.part = part;
            this.mid = mid;
            this.proxy = proxy;
        }

        public VertexBuffer bodyVbo(int lod) {
            ensureUploaded();
            return switch (lod) {
                case 2 -> vboProxy;
                case 1 -> vboMid;
                default -> vboFull;
            };
        }

        public VertexBuffer lensVbo() {
            ensureUploaded();
            return vboLens;
        }

        float[] bodyData(int lod) {
            return switch (lod) {
                case 2 -> proxy;
                case 1 -> mid;
                default -> part.body();
            };
        }

        private void ensureUploaded() {
            if (uploaded) return;
            uploaded = true;
            vboFull = uploadStatic(part.body());
            vboMid = mid == part.body() ? vboFull : uploadStatic(mid);
            vboProxy = proxy == mid ? vboMid : uploadStatic(proxy);
            vboLens = uploadStatic(part.lens());
        }

        void close() {
            if (!uploaded) return;
            if (vboProxy != null && vboProxy != vboMid && vboProxy != vboFull) closeVbo(vboProxy);
            if (vboMid != null && vboMid != vboFull) closeVbo(vboMid);
            closeVbo(vboFull);
            closeVbo(vboLens);
            vboFull = vboMid = vboProxy = vboLens = null;
            uploaded = false;
        }
    }

    public record PanelBounds(float cx, float cy, float cz, float halfW, float halfH, float nx, float ny, float nz) {}

    public static final class Compiled {
        private final boolean fixed;
        private final float[] pivot;
        private final float neutralTilt;
        private final PanelBounds panelBounds;
        private final CompiledPart base;
        private final CompiledPart pan;
        private final CompiledPart head;
        private final CompiledPart[] mountVariants;

        Compiled(boolean fixed, float[] pivot, float neutralTilt, PanelBounds panelBounds,
                 CompiledPart base, CompiledPart pan, CompiledPart head, CompiledPart[] mountVariants) {
            this.fixed = fixed;
            this.pivot = pivot;
            this.neutralTilt = neutralTilt;
            this.panelBounds = panelBounds;
            this.base = base;
            this.pan = pan;
            this.head = head;
            this.mountVariants = mountVariants;
        }

        public boolean fixed() { return fixed; }
        public float[] pivot() { return pivot; }
        public float neutralTilt() { return neutralTilt; }
        public PanelBounds panelBounds() { return panelBounds; }
        public CompiledPart base() { return base; }
        public CompiledPart pan() { return pan; }
        public CompiledPart head() { return head; }

        public CompiledPart fixedPart(FixturePlacement.Mount mount) {
            if (mountVariants == null || mount == null) return base;
            return mountVariants[mount.ordinal()];
        }

        public void ensureUploaded() {
            if (mountVariants != null) {
                for (var variant : mountVariants) {
                    if (variant != null) variant.ensureUploaded();
                }
            } else if (base != null) {
                base.ensureUploaded();
            }
            if (pan != null) pan.ensureUploaded();
            if (head != null) head.ensureUploaded();
        }

        void close() {
            var seen = new IdentityHashMap<CompiledPart, Boolean>();
            if (mountVariants != null) {
                for (var variant : mountVariants) {
                    if (variant != null && seen.put(variant, Boolean.TRUE) == null) variant.close();
                }
            }
            if (base != null && seen.put(base, Boolean.TRUE) == null) base.close();
            if (pan != null && seen.put(pan, Boolean.TRUE) == null) pan.close();
            if (head != null && seen.put(head, Boolean.TRUE) == null) head.close();
        }
    }
}

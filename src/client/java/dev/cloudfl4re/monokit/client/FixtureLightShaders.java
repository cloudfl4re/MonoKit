package dev.cloudfl4re.monokit.client;

import com.mojang.blaze3d.platform.GlStateManager.DestFactor;
import com.mojang.blaze3d.platform.GlStateManager.SourceFactor;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.io.IOException;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;

public final class FixtureLightShaders {
    static final float EMISSIVE_OFFSET_FACTOR = -1.25f;
    static final float EMISSIVE_OFFSET_UNITS = -4.0f;
    static final float HALO_OFFSET_FACTOR = -1.5f;
    static final float HALO_OFFSET_UNITS = -6.0f;

    private static ShaderInstance lens;
    private static ShaderInstance panel;
    private static ShaderInstance panelHalo;
    private static ShaderInstance panelWash;
    private static ShaderInstance beam;
    private static ShaderInstance laserBeam;
    private static ShaderInstance laserSheet;
    private static ShaderInstance surface;
    private static ShaderInstance glare;
    private static ShaderInstance glareWash;
    private static ShaderInstance body;
    private static ShaderInstance playerLight;
    private static final RenderStateShard.LayeringStateShard EMISSIVE_DEPTH = new RenderStateShard.LayeringStateShard(
            "monokit_emissive_depth", () -> {
                RenderSystem.polygonOffset(EMISSIVE_OFFSET_FACTOR, EMISSIVE_OFFSET_UNITS);
                RenderSystem.enablePolygonOffset();
            }, () -> {
                RenderSystem.polygonOffset(0.0f, 0.0f);
                RenderSystem.disablePolygonOffset();
            });
    private static final RenderStateShard.TransparencyStateShard LENS_BLEND = new RenderStateShard.TransparencyStateShard(
            "monokit_lens", () -> {
                RenderSystem.enableBlend();
                RenderSystem.blendFunc(SourceFactor.ONE, DestFactor.ONE_MINUS_SRC_ALPHA);
            }, () -> {
                RenderSystem.disableBlend();
                RenderSystem.defaultBlendFunc();
            });

    private FixtureLightShaders() {}
    public static void register(RegisterShadersEvent event) throws IOException {
        BeamRenderer.clear();
        var resources = event.getResourceProvider();
        event.registerShader(new ShaderInstance(resources, ResourceLocation.parse("monokit:lens_light"), DefaultVertexFormat.NEW_ENTITY), value -> lens = value);
        event.registerShader(new ShaderInstance(resources, ResourceLocation.parse("monokit:panel_light"), DefaultVertexFormat.NEW_ENTITY), value -> panel = value);
        event.registerShader(new ShaderInstance(resources, ResourceLocation.parse("monokit:panel_halo"), DefaultVertexFormat.POSITION_TEX_COLOR), value -> panelHalo = value);
        event.registerShader(new ShaderInstance(resources, ResourceLocation.parse("monokit:panel_wash"), DefaultVertexFormat.POSITION_TEX_COLOR), value -> panelWash = value);
        event.registerShader(new ShaderInstance(resources, ResourceLocation.parse("monokit:beam_light"), DefaultVertexFormat.BLOCK), value -> beam = value);
        event.registerShader(new ShaderInstance(resources, ResourceLocation.parse("monokit:laser_beam"), DefaultVertexFormat.POSITION_TEX_COLOR), value -> laserBeam = value);
        event.registerShader(new ShaderInstance(resources, ResourceLocation.parse("monokit:laser_sheet"), DefaultVertexFormat.POSITION_TEX_COLOR), value -> laserSheet = value);
        event.registerShader(new ShaderInstance(resources, ResourceLocation.parse("monokit:surface_light"), DefaultVertexFormat.POSITION_TEX_COLOR), value -> surface = value);
        event.registerShader(new ShaderInstance(resources, ResourceLocation.parse("monokit:glare_light"), DefaultVertexFormat.POSITION), value -> glare = value);
        event.registerShader(new ShaderInstance(resources, ResourceLocation.parse("monokit:glare_wash"), DefaultVertexFormat.POSITION), value -> glareWash = value);
        event.registerShader(new ShaderInstance(resources, ResourceLocation.parse("monokit:fixture_body"), DefaultVertexFormat.NEW_ENTITY), value -> body = value);
        event.registerShader(new ShaderInstance(resources, ResourceLocation.parse("monokit:player_light"), DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL), value -> playerLight = value);
    }

    public static RenderType lensType(ResourceLocation texture) {
        return emissiveType("monokit_lens", texture, new RenderStateShard.ShaderStateShard(() -> lens), LENS_BLEND, RenderStateShard.NO_OVERLAY);
    }

    public static RenderType panelType(ResourceLocation texture) {
        return emissiveType("monokit_panel", texture, new RenderStateShard.ShaderStateShard(() -> panel),
                LENS_BLEND, RenderStateShard.NO_OVERLAY);
    }

    private static RenderType emissiveType(String name, ResourceLocation texture, RenderStateShard.ShaderStateShard shader,
                                           RenderStateShard.TransparencyStateShard blend, RenderStateShard.OverlayStateShard overlay) {
        var state = RenderType.CompositeState.builder()
                .setShaderState(shader)
                .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                .setTransparencyState(blend)
                .setCullState(RenderStateShard.NO_CULL)
                .setWriteMaskState(RenderStateShard.COLOR_DEPTH_WRITE)
                .setOverlayState(overlay)
                .setLayeringState(EMISSIVE_DEPTH)
                .createCompositeState(true);
        return RenderType.create(name, DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 1536, true, true, state);
    }

    public static ShaderInstance panelHalo() { return panelHalo; }
    public static ShaderInstance panelWash() { return panelWash; }
    public static ShaderInstance beam() { return beam; }
    public static ShaderInstance laserBeam() { return laserBeam; }
    public static ShaderInstance laserSheet() { return laserSheet; }
    public static ShaderInstance surface() { return surface; }
    public static ShaderInstance glare() { return glare; }
    public static ShaderInstance glareWash() { return glareWash; }
    public static ShaderInstance body() { return body; }
    public static ShaderInstance playerLight() { return playerLight; }

    public static void beginSurfaceDepth() {
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(-2, -4);
    }

    public static void beginHaloDepth() {
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(HALO_OFFSET_FACTOR, HALO_OFFSET_UNITS);
    }

    public static void endSurfaceDepth() {
        RenderSystem.polygonOffset(0, 0);
        RenderSystem.disablePolygonOffset();
    }

    public static void enableAdditiveBlend() {
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(SourceFactor.ONE, DestFactor.ONE, SourceFactor.SRC_ALPHA, DestFactor.ONE);
    }
}

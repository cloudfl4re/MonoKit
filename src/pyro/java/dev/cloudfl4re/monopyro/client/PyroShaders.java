package dev.cloudfl4re.monopyro.client;

import com.mojang.blaze3d.platform.GlStateManager.DestFactor;
import com.mojang.blaze3d.platform.GlStateManager.SourceFactor;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import dev.cloudfl4re.monopyro.MonoPyro;
import java.io.IOException;
import java.util.function.Supplier;
import net.minecraft.client.renderer.ShaderInstance;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;

final class PyroShaders {
    static final class Program implements Supplier<ShaderInstance> {
        final ShaderInstance shader;
        final Uniform cameraRight;
        final Uniform cameraUp;
        final Uniform quadBounds;
        final Uniform depthViewport;
        final Uniform timeSec;
        final Uniform ambientLight;

        Program(ShaderInstance shader) {
            this.shader = shader;
            cameraRight = shader.getUniform("CameraRight");
            cameraUp = shader.getUniform("CameraUp");
            quadBounds = shader.getUniform("QuadBounds");
            depthViewport = shader.getUniform("DepthViewport");
            timeSec = shader.getUniform("TimeSec");
            ambientLight = shader.getUniform("AmbientLight");
        }

        @Override
        public ShaderInstance get() {
            return shader;
        }
    }

    private static Program smoke;
    private static Program confetti;
    private static Program flame;
    private static Program glow;
    private static Program trail;
    private static Program firelight;
    private static Program volume;

    private PyroShaders() {}

    static void register(RegisterShadersEvent event) throws IOException {
        PyroGpuCache.clear();
        var resources = event.getResourceProvider();
        event.registerShader(new ShaderInstance(resources, MonoPyro.id("pyro_smoke"), DefaultVertexFormat.POSITION),
                value -> smoke = new Program(value));
        event.registerShader(new ShaderInstance(resources, MonoPyro.id("pyro_confetti"), DefaultVertexFormat.POSITION),
                value -> confetti = new Program(value));
        event.registerShader(new ShaderInstance(resources, MonoPyro.id("pyro_flame"), DefaultVertexFormat.POSITION),
                value -> flame = new Program(value));
        event.registerShader(new ShaderInstance(resources, MonoPyro.id("pyro_glow"), DefaultVertexFormat.POSITION),
                value -> glow = new Program(value));
        event.registerShader(new ShaderInstance(resources, MonoPyro.id("pyro_trail"), DefaultVertexFormat.POSITION_TEX_COLOR),
                value -> trail = new Program(value));
        event.registerShader(new ShaderInstance(resources, MonoPyro.id("pyro_firelight"), DefaultVertexFormat.POSITION),
                value -> firelight = new Program(value));
        event.registerShader(new ShaderInstance(resources, MonoPyro.id("pyro_volume"), DefaultVertexFormat.POSITION),
                value -> volume = new Program(value));
    }

    static Program smoke() { return smoke; }
    static Program confetti() { return confetti; }
    static Program flame() { return flame; }
    static Program glow() { return glow; }
    static Program trail() { return trail; }
    static Program firelight() { return firelight; }
    static Program volume() { return volume; }

    static void enableAdditiveBlend() {
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(SourceFactor.ONE, DestFactor.ONE, SourceFactor.SRC_ALPHA, DestFactor.ONE);
    }

    static void enableAlphaBlend() {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
    }
}

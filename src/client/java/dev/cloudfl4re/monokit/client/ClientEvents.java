package dev.cloudfl4re.monokit.client;

import dev.cloudfl4re.monokit.client.audio.SpatialAudioEngine;
import dev.cloudfl4re.monokit.client.audio.SpeakerOverlayRenderer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

@EventBusSubscriber(modid="monokit",value=Dist.CLIENT)
public final class ClientEvents {
    private static final long UDP_NOTICE_DURATION_MS = 10_000L;
    private static final Component UDP_NOTICE = Component.translatable("message.monokit.udp_disconnected");
    private static boolean udpNoticeShown;
    private static long udpNoticeUntilMs;

    @SubscribeEvent public static void render(RenderLevelStageEvent event){
        var stage = event.getStage();
        if (stage == RenderLevelStageEvent.Stage.AFTER_SKY) {
            PlayerLightRenderer.beginWorldEntities();
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            PlayerLightRenderer.endWorldEntities();
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES && !IrisFixturePass.active()) {
            StaticFixturePass.render(event);
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_PARTICLES && !IrisFixturePass.active()) {
            BeamOcclusion.update(event);
            PlayerLightRenderer.render(event);
            BeamRenderer.render(event);
            LaserRenderer.render(event);
            SurfaceLightRenderer.render(event);
            PanelWashRenderer.render(event);
            PanelHaloRenderer.render(event);
            GlareRenderer.render(event);
            SpeakerOverlayRenderer.render(event);
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            PlayerLightRenderer.endWorldEntities();
            if (IrisFixturePass.active()) {
                IrisFixturePass.render(event);
            }
        }
    }
    @SubscribeEvent public static void frame(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre event){SpatialAudioEngine.updateListenerFromClient();BeamOcclusion.invalidateChunkCache();FixtureAnimation.beginFrame();IrisFixturePass.clear();StaticFixturePass.clear();PanelHaloRenderer.clear();PlayerLightRenderer.beginFrame();}
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        ClientBridge.tick();
        SpatialAudioEngine.updateListenerFromClient();
        SpeakerOverlayRenderer.tickActionBar();
    }
    @SubscribeEvent public static void renderUdpNotice(RenderGuiEvent.Post event) {
        var connection = ClientConnection.current();
        if (connection == null) return;
        if (connection.connected()) {
            udpNoticeUntilMs = 0;
            udpNoticeShown = false;
            return;
        }
        if (!udpNoticeShown) {
            if (!connection.isDisconnectionWarningReady()) return;
            udpNoticeShown = true;
            udpNoticeUntilMs = Util.getMillis() + UDP_NOTICE_DURATION_MS;
        }
        if (udpNoticeUntilMs == 0 || Util.getMillis() >= udpNoticeUntilMs) {
            udpNoticeUntilMs = 0;
            return;
        }
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) return;
        var graphics = event.getGuiGraphics();
        int width = mc.font.width(UDP_NOTICE);
        int actionBarY = graphics.guiHeight() - Math.max(68, Math.max(mc.gui.leftHeight, mc.gui.rightHeight) + 9) - 4;
        graphics.drawStringWithBackdrop(mc.font, UDP_NOTICE, (graphics.guiWidth() - width) / 2,
                actionBarY - mc.font.lineHeight - 3, width, 0xFFFFFFFF);
    }
    @SubscribeEvent public static void login(ClientPlayerNetworkEvent.LoggingIn event) {
        udpNoticeShown = false;
        udpNoticeUntilMs = 0;
        ClientBridge.register(event.getConnection());
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        udpNoticeShown = false;
        udpNoticeUntilMs = 0;
        ClientConnection.close();ClientBridge.clearDirectory();ClientBridge.notifyDisconnect();BeamOcclusion.clear();BeamRenderer.clear();GlareRenderer.clear();StaticFixturePass.clear();PanelHaloRenderer.clear();PanelWashMeshes.clear();PlayerLightRenderer.clear();
    }
    @SubscribeEvent public static void unload(LevelEvent.Unload event){if(event.getLevel().isClientSide()){ClientBridge.clearDirectory();IrisFixturePass.clear();BeamOcclusion.clear();BeamRenderer.clear();GlareRenderer.clear();StaticFixturePass.clear();PanelHaloRenderer.clear();PanelWashMeshes.clear();PlayerLightRenderer.clear();}}
}

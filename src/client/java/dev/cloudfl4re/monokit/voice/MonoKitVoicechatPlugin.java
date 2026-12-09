package dev.cloudfl4re.monokit.voice;

import de.maxhenkel.voicechat.api.ForgeVoicechatPlugin;
import de.maxhenkel.voicechat.api.ServerLevel;
import de.maxhenkel.voicechat.api.ServerPlayer;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.packets.StaticSoundPacket;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;

@ForgeVoicechatPlugin
public final class MonoKitVoicechatPlugin implements VoicechatPlugin {
    private static final double RANGE_MARGIN = 24.0;

    @Override
    public String getPluginId() {
        return "monokit";
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(MicrophonePacketEvent.class, this::onMicrophonePacket);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            ClientVoiceHandler.register(registration);
        }
    }

    private void onMicrophonePacket(MicrophonePacketEvent event) {
        VoicechatConnection senderConn = event.getSenderConnection();
        if (senderConn == null) return;
        ServerPlayer senderPlayer = senderConn.getPlayer();
        if (senderPlayer == null) return;
        UUID senderUuid = senderPlayer.getUuid();
        VoiceBridge.ActiveSession session = VoiceBridge.sessionFor(senderUuid);
        if (session == null) return;

        event.cancel();

        List<VoiceBridge.SpeakerPoint> speakers = VoiceBridge.speakersForStage(session.stageId());
        if (speakers.isEmpty()) return;

        ServerLevel vcLevel = senderPlayer.getServerLevel();
        if (vcLevel == null) return;
        String senderDim = dimensionOf(vcLevel);

        VoicechatServerApi api = event.getVoicechat();
        var recipients = new HashSet<UUID>();
        for (var sp : speakers) {
            if (!matchesDimension(sp.dimension(), senderDim)) continue;
            var pos = api.createPosition(sp.x(), sp.y(), sp.z());
            for (var listener : api.getPlayersInRange(vcLevel, pos, sp.maxDistance() + RANGE_MARGIN)) {
                UUID listenerId = listener.getUuid();
                if (!listenerId.equals(senderUuid)) {
                    recipients.add(listenerId);
                }
            }
        }
        if (recipients.isEmpty()) return;

        StaticSoundPacket packet = event.getPacket()
                .staticSoundPacketBuilder()
                .channelId(session.micId())
                .build();
        for (UUID receiverId : recipients) {
            VoicechatConnection conn = api.getConnectionOf(receiverId);
            if (conn != null && conn.isConnected() && !conn.isDisabled()) {
                api.sendStaticSoundPacketTo(conn, packet);
            }
        }
    }

    private static String dimensionOf(ServerLevel vcLevel) {
        Object raw = vcLevel.getServerLevel();
        if (raw instanceof net.minecraft.server.level.ServerLevel mcLevel) {
            return mcLevel.dimension().location().toString();
        }
        return "";
    }

    private static boolean matchesDimension(String a, String b) {
        if (a == null || a.isEmpty() || b == null || b.isEmpty()) return true;
        if (a.equals(b)) return true;
        String na = a.contains(":") ? a : "minecraft:" + a;
        String nb = b.contains(":") ? b : "minecraft:" + b;
        return na.equals(nb);
    }
}

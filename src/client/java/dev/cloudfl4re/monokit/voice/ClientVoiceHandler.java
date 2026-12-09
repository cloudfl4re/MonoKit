package dev.cloudfl4re.monokit.voice;

import de.maxhenkel.voicechat.api.events.ClientReceiveSoundEvent;
import de.maxhenkel.voicechat.api.events.ClientSoundEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import dev.cloudfl4re.monokit.client.audio.ClientMic;
import dev.cloudfl4re.monokit.client.audio.ClientMicrophones;
import dev.cloudfl4re.monokit.client.audio.SpatialAudioEngine;
import java.util.UUID;
import net.minecraft.client.Minecraft;

public final class ClientVoiceHandler {
    private static final int SAMPLE_RATE = 48000;
    private static final double VOICE_PRESENCE_BOOST = 1.35;
    private static final short[] SILENCE_960 = new short[960];

    private ClientVoiceHandler() {
    }

    public static void register(EventRegistration registration) {
        registration.registerEvent(ClientReceiveSoundEvent.StaticSound.class, ClientVoiceHandler::onStaticSound);
        registration.registerEvent(ClientSoundEvent.class, ClientVoiceHandler::onLocalSound);
    }

    private static void onStaticSound(ClientReceiveSoundEvent.StaticSound event) {
        UUID channelId = event.getId();
        if (channelId == null) return;
        ClientMic mic = ClientMicrophones.byId(channelId);
        if (mic == null) return;
        short[] raw = event.getRawAudio();
        event.setRawAudio(silenceFor(raw));
        if (raw == null || raw.length == 0 || !mic.isLive()) return;
        byte[] pcm = toPcm16(raw, mic.gain());
        SpatialAudioEngine.submitEvent(
                "mic:" + mic.id(),
                SpatialAudioEngine.EventKind.DATA,
                SAMPLE_RATE,
                raw.length,
                0L,
                pcm,
                pcm,
                pcm
        );
    }

    private static void onLocalSound(ClientSoundEvent event) {
        var mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) return;
        ClientMic active = ClientMicrophones.activeForPlayer(mc.player.getUUID());
        if (active == null || !active.isLive() || !active.earMonitor()) return;
        short[] raw = event.getRawAudio();
        if (raw == null || raw.length == 0) return;
        byte[] pcm = toPcm16(raw, active.gain());
        SpatialAudioEngine.submitEvent(
                "mic-monitor:" + active.id(),
                SpatialAudioEngine.EventKind.DATA,
                SAMPLE_RATE,
                raw.length,
                0L,
                pcm,
                pcm,
                pcm
        );
    }

    private static short[] silenceFor(short[] raw) {
        if (raw == null || raw.length == 0) return new short[0];
        if (raw.length == SILENCE_960.length) return SILENCE_960;
        return new short[raw.length];
    }

    private static byte[] toPcm16(short[] samples, double gain) {
        byte[] out = new byte[samples.length * 2];
        double clampedGain = (Double.isFinite(gain) ? Math.clamp(gain, 0.0, 2.0) : 1.0) * VOICE_PRESENCE_BOOST;
        for (int i = 0; i < samples.length; i++) {
            double norm = (samples[i] / 32768.0) * clampedGain;
            double shaped;
            if (Math.abs(norm) <= 0.8) {
                shaped = norm;
            } else {
                shaped = Math.signum(norm) * (0.8 + 0.2 * Math.tanh((Math.abs(norm) - 0.8) / 0.2));
            }
            int scaled = (int) Math.round(shaped * 32767.0);
            if (scaled > Short.MAX_VALUE) scaled = Short.MAX_VALUE;
            else if (scaled < Short.MIN_VALUE) scaled = Short.MIN_VALUE;
            out[i * 2] = (byte) (scaled & 0xFF);
            out[i * 2 + 1] = (byte) ((scaled >> 8) & 0xFF);
        }
        return out;
    }
}

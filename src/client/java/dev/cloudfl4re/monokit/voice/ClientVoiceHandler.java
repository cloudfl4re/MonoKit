package dev.cloudfl4re.monokit.voice;

import de.maxhenkel.voicechat.api.VoicechatClientApi;
import de.maxhenkel.voicechat.api.events.ClientReceiveSoundEvent;
import de.maxhenkel.voicechat.api.events.ClientSoundEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import dev.cloudfl4re.monokit.client.audio.ClientMic;
import dev.cloudfl4re.monokit.client.audio.ClientMicrophones;
import dev.cloudfl4re.monokit.client.audio.ClientSpeaker;
import dev.cloudfl4re.monokit.client.audio.SpatialAudioEngine;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

public final class ClientVoiceHandler {
    private static final int FRAME_SAMPLES = 960;
    private static final int MAX_SPEAKERS_PER_MIC = 64;
    private static final short[] SILENCE = new short[FRAME_SAMPLES];

    private ClientVoiceHandler() {
    }

    public static void register(EventRegistration registration) {
        registration.registerEvent(ClientReceiveSoundEvent.StaticSound.class, ClientVoiceHandler::onStaticSound);
        registration.registerEvent(ClientSoundEvent.class, ClientVoiceHandler::onLocalSound);
    }

    private static void onStaticSound(ClientReceiveSoundEvent.StaticSound event) {
        ClientMic mic = ClientMicrophones.byId(event.getId());
        if (mic == null) return;
        short[] raw = event.getRawAudio();
        event.setRawAudio(raw != null && raw.length != FRAME_SAMPLES ? new short[raw.length] : SILENCE);
        playThroughSpeakers(event.getVoicechat(), mic, raw);
    }

    private static void onLocalSound(ClientSoundEvent event) {
        var mc = Minecraft.getInstance();
        var player = mc == null ? null : mc.player;
        if (player == null) return;
        ClientMic active = ClientMicrophones.activeForPlayer(player.getUUID());
        if (active != null && active.earMonitor()) {
            playThroughSpeakers(event.getVoicechat(), active, event.getRawAudio());
        }
    }

    private static void playThroughSpeakers(VoicechatClientApi api, ClientMic mic, short[] raw) {
        if (raw == null || raw.length != FRAME_SAMPLES || !mic.isLive() || mic.gain() <= 0.0) return;
        Vec3 listener = SpatialAudioEngine.listenerPosition();
        if (listener == null) return;

        var targets = new ArrayList<SpeakerTarget>();
        for (var speaker : ClientMicrophones.speakersForMic(mic)) {
            if (speaker.gain() <= 0.0) continue;
            Vec3 position = speaker.emissionPoint();
            double distanceSquared = position.distanceToSqr(listener);
            if (distanceSquared < speaker.maxDistance() * speaker.maxDistance()) {
                targets.add(new SpeakerTarget(speaker, position, distanceSquared));
            }
        }
        if (targets.size() > MAX_SPEAKERS_PER_MIC) {
            targets.sort(Comparator.comparingDouble(SpeakerTarget::distanceSquared));
        }
        int count = Math.min(targets.size(), MAX_SPEAKERS_PER_MIC);
        for (int i = 0; i < count; i++) {
            var target = targets.get(i);
            var speaker = target.speaker();
            Vec3 position = target.position();
            UUID channelId = UUID.nameUUIDFromBytes(("monokit:mic:" + mic.id() + ":" + speaker.id()).getBytes(StandardCharsets.UTF_8));
            var channel = api.createLocationalAudioChannel(channelId, api.createPosition(position.x, position.y, position.z));
            channel.setDistance((float) speaker.maxDistance());
            channel.play(withGain(raw, mic.gain() * speaker.gain()));
        }
    }

    private static short[] withGain(short[] samples, double gain) {
        if (gain == 1.0) return samples;
        short[] out = new short[samples.length];
        for (int i = 0; i < samples.length; i++) {
            out[i] = (short) Math.clamp(Math.round(samples[i] * gain), Short.MIN_VALUE, Short.MAX_VALUE);
        }
        return out;
    }

    private record SpeakerTarget(ClientSpeaker speaker, Vec3 position, double distanceSquared) {
    }
}

package dev.cloudfl4re.monokit.client.audio;

import java.util.List;

public final class SpeakerStreamRouter {
    private SpeakerStreamRouter() {
    }

    public static void install() {
        SpatialAudioEngine.setSpeakerResolver(SpeakerStreamRouter::resolve);
    }

    public static List<ClientSpeaker> resolve(String streamKey) {
        if (streamKey == null || streamKey.isEmpty()) return List.of();
        if (streamKey.startsWith("mic:") || streamKey.startsWith("mic-monitor:")) {
            return ClientMicrophones.speakersForMicStream(streamKey);
        }
        return VideoPlayerAudioBridge.speakersForStream(streamKey);
    }
}

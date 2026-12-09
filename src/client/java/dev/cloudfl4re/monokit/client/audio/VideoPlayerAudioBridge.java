package dev.cloudfl4re.monokit.client.audio;

import java.util.List;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class VideoPlayerAudioBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("MonoKit-Audio");
    private static final String VIDEOPLAYER_MOD_ID = "videoplayer";
    private static final String ROUTING_API_CLASS = "com.github.squi2rel.vp.api.audio.VideoPlayerAudioRoutingApi";
    private static final String ROUTER_CLASS = "com.github.squi2rel.vp.api.audio.VideoAudioRouter";
    private static volatile boolean installed;
    private static volatile Boolean routingApiAvailable;
    private static volatile boolean activeScreensWarned;

    private VideoPlayerAudioBridge() {
    }

    public static boolean isVideoPlayerLoaded() {
        return ModList.get() != null && ModList.get().isLoaded(VIDEOPLAYER_MOD_ID);
    }

    public static boolean isRoutingApiAvailable() {
        if (!isVideoPlayerLoaded()) return false;
        Boolean cached = routingApiAvailable;
        if (cached != null) return cached;
        boolean available;
        try {
            ClassLoader loader = VideoPlayerAudioBridge.class.getClassLoader();
            Class.forName(ROUTING_API_CLASS, false, loader);
            Class.forName(ROUTER_CLASS, false, loader);
            available = true;
        } catch (Throwable ignored) {
            available = false;
        }
        routingApiAvailable = available;
        return available;
    }

    public static void install() {
        if (installed || !isVideoPlayerLoaded()) return;
        if (!isRoutingApiAvailable()) {
            LOGGER.warn("VideoPlayer is loaded without spatial audio routing API; speaker audio routing disabled");
            return;
        }
        try {
            VideoPlayerAudioBridgeImpl.install();
            installed = true;
        } catch (Throwable t) {
            LOGGER.warn("Failed to install VideoPlayer audio routing bridge", t);
        }
    }

    public static void shutdown() {
        if (!installed) return;
        installed = false;
        try {
            VideoPlayerAudioBridgeImpl.shutdown();
        } catch (Throwable ignored) {
        }
    }

    public static List<ClientSpeaker> speakersForStream(String streamKey) {
        if (!installed) return List.of();
        try {
            return VideoPlayerAudioBridgeImpl.speakersForStream(streamKey);
        } catch (Throwable ignored) {
            return List.of();
        }
    }

    public static String resolvedAutoTarget(ClientSpeaker speaker) {
        if (speaker == null) return "";
        if (!speaker.videoTarget().isEmpty()) return speaker.videoTarget();
        if (!installed) {
            install();
        }
        if (!installed) return "";
        try {
            return VideoPlayerAudioBridgeImpl.resolvedAutoTarget(speaker);
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static String activeScreensJson() {
        if (!installed) {
            install();
        }
        if (!installed) return "[]";
        try {
            return VideoPlayerAudioBridgeImpl.activeScreensJson();
        } catch (Throwable t) {
            if (!activeScreensWarned) {
                activeScreensWarned = true;
                LOGGER.warn("Failed to read VideoPlayer active screens", t);
            }
            return "[]";
        }
    }
}

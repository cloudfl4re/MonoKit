package dev.cloudfl4re.monokit.client.audio;

import com.github.squi2rel.vp.api.audio.ActiveVideoScreenInfo;
import com.github.squi2rel.vp.api.audio.VideoAudioEventType;
import com.github.squi2rel.vp.api.audio.VideoAudioFrame;
import com.github.squi2rel.vp.api.audio.VideoAudioRouter;
import com.github.squi2rel.vp.api.audio.VideoAudioStreamId;
import com.github.squi2rel.vp.api.audio.VideoPlayerAudioRoutingApi;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class VideoPlayerAudioBridgeImpl {
    private static final Logger LOGGER = LoggerFactory.getLogger("MonoKit-Audio");
    private static volatile AutoCloseable registration;
    private static volatile boolean activeScreensReadWarned;

    private static final VideoAudioRouter ROUTER = new VideoAudioRouter() {
        @Override
        public boolean shouldCaptureAudio(VideoAudioStreamId streamId) {
            if (streamId == null || !streamId.isValid()) return false;
            return !speakersForStream(streamId.key()).isEmpty();
        }

        @Override
        public void onAudioEvent(VideoAudioFrame frame) {
            if (frame == null || frame.streamId() == null || !frame.streamId().isValid()) return;
            SpatialAudioEngine.EventKind kind = switch (frame.eventType()) {
                case RESET -> SpatialAudioEngine.EventKind.RESET;
                case PAUSE -> SpatialAudioEngine.EventKind.PAUSE;
                case RESUME -> SpatialAudioEngine.EventKind.RESUME;
                case UNINIT -> SpatialAudioEngine.EventKind.UNINIT;
                case DATA -> SpatialAudioEngine.EventKind.DATA;
            };
            SpatialAudioEngine.submitEvent(
                    frame.streamId().key(),
                    kind,
                    frame.sampleRate(),
                    frame.samples(),
                    frame.resetEpoch(),
                    frame.leftPcm(),
                    frame.rightPcm(),
                    frame.monoPcm()
            );
        }

        @Override
        public double reportedDelaySeconds(VideoAudioStreamId streamId) {
            if (streamId == null || !streamId.isValid()) return -1.0;
            return SpatialAudioEngine.reportedDelaySeconds(streamId.key());
        }
    };

    private VideoPlayerAudioBridgeImpl() {
    }

    static synchronized void install() {
        if (registration != null) return;
        try {
            ClientSpeakers.setChangeListener(VideoPlayerAudioBridgeImpl::notifyRoutingChanged);
            SpatialAudioEngine.setSpeakerResolver(VideoPlayerAudioBridgeImpl::speakersForStream);
            registration = VideoPlayerAudioRoutingApi.registerRouter(ROUTER);
        } catch (Throwable t) {
            LOGGER.warn("Failed to register VideoPlayer audio routing bridge", t);
        }
    }

    static synchronized void shutdown() {
        ClientSpeakers.setChangeListener(null);
        SpatialAudioEngine.setSpeakerResolver(null);
        AutoCloseable reg = registration;
        registration = null;
        if (reg != null) {
            try {
                reg.close();
            } catch (Throwable ignored) {
            }
        }
    }

    static void notifyRoutingChanged() {
        try {
            VideoPlayerAudioRoutingApi.notifyRoutingChanged();
        } catch (Throwable ignored) {
        }
    }

    static List<ClientSpeaker> speakersForStream(String streamKey) {
        if (streamKey == null || streamKey.isEmpty()) return List.of();
        var all = ClientSpeakers.all();
        if (all.isEmpty()) return List.of();
        List<ActiveVideoScreenInfo> screens = safeActiveScreens();
        String fallbackAutoKey = findPrimaryLoadedKey(screens);
        var matched = new ArrayList<ClientSpeaker>();
        for (var sp : all) {
            String target = sp.videoTarget();
            if (!target.isEmpty()) {
                if (target.equals(streamKey)) {
                    matched.add(sp);
                }
                continue;
            }
            String autoKey = resolveAutoTargetKey(sp, screens, fallbackAutoKey);
            if (streamKey.equals(autoKey)) {
                matched.add(sp);
            }
        }
        return matched;
    }

    private static String resolveAutoTargetKey(ClientSpeaker sp, List<ActiveVideoScreenInfo> screens, String fallbackAutoKey) {
        Vec3 pos = sp.acousticOrigin();
        String firstInArea = "";
        for (var screen : screens) {
            if (!screen.areaLoaded() || screen.streamId() == null || !screen.streamId().isValid()) continue;
            if (!screen.containsPoint(pos.x, pos.y, pos.z)) continue;
            String key = screen.streamId().key();
            if (screen.playing()) return key;
            if (firstInArea.isEmpty()) firstInArea = key;
        }
        if (!firstInArea.isEmpty()) return firstInArea;
        return fallbackAutoKey;
    }

    private static String findPrimaryLoadedKey(List<ActiveVideoScreenInfo> screens) {
        String firstLoaded = "";
        for (var screen : screens) {
            if (!screen.areaLoaded() || screen.streamId() == null || !screen.streamId().isValid()) continue;
            String key = screen.streamId().key();
            if (screen.playing()) return key;
            if (firstLoaded.isEmpty()) firstLoaded = key;
        }
        return firstLoaded;
    }

    private static List<ActiveVideoScreenInfo> safeActiveScreens() {
        try {
            return VideoPlayerAudioRoutingApi.activeScreens();
        } catch (Throwable t) {
            if (!activeScreensReadWarned) {
                activeScreensReadWarned = true;
                LOGGER.warn("Failed to query VideoPlayerAudioRoutingApi.activeScreens()", t);
            }
            return List.of();
        }
    }

    static String activeScreensJson() {
        var array = new JsonArray();
        for (var s : safeActiveScreens()) {
            if (s == null || s.streamId() == null || !s.streamId().isValid()) continue;
            var obj = new JsonObject();
            obj.addProperty("key", s.streamId().key());
            obj.addProperty("area", s.streamId().areaName());
            obj.addProperty("screen", s.streamId().screenName());
            obj.addProperty("loaded", s.areaLoaded());
            obj.addProperty("playing", s.playing());
            obj.addProperty("backend", s.backendName());
            array.add(obj);
        }
        return array.toString();
    }
}

package dev.cloudfl4re.monokit.client.audio;

import com.github.squi2rel.vp.api.audio.ActiveVideoScreenInfo;
import com.github.squi2rel.vp.api.audio.VideoAudioEventType;
import com.github.squi2rel.vp.api.audio.VideoAudioFrame;
import com.github.squi2rel.vp.api.audio.VideoAudioRouter;
import com.github.squi2rel.vp.api.audio.VideoAudioStreamId;
import com.github.squi2rel.vp.api.audio.VideoPlayerAudioRoutingApi;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class VideoPlayerAudioBridgeImpl {
    private static final Logger LOGGER = LoggerFactory.getLogger("MonoKit-Audio");
    private static final double STAGE_SPEAKER_AREA_MARGIN = 32.0;
    private static volatile AutoCloseable registration;
    private static volatile boolean activeScreensReadWarned;
    private static volatile boolean mpvReloadInitDone;
    private static Field mpvActiveBackendsField;
    private static Field mpvCaptureActiveField;
    private static Field mpvStreamIdField;
    private static Field mpvVolumeField;
    private static Method mpvSubmitMethod;
    private static Method mpvCommandMethod;
    private static Method mpvSetDoubleMethod;
    private static Class<?> mpvTaskClass;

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
            SpeakerStreamRouter.install();
            registration = VideoPlayerAudioRoutingApi.registerRouter(ROUTER);
        } catch (Throwable t) {
            LOGGER.warn("Failed to register VideoPlayer audio routing bridge", t);
        }
    }

    static synchronized void shutdown() {
        ClientSpeakers.setChangeListener(null);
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
        List<Object> flippedBackends = collectFlippedMpvBackends();
        try {
            VideoPlayerAudioRoutingApi.notifyRoutingChanged();
        } catch (Throwable ignored) {
        }
        reloadFlippedMpvBackends(flippedBackends);
    }

    private static void ensureMpvReloadHooks() {
        if (mpvReloadInitDone) return;
        mpvReloadInitDone = true;
        try {
            ClassLoader cl = VideoPlayerAudioRoutingApi.class.getClassLoader();
            Class<?> backendClass = Class.forName("com.github.squi2rel.vp.video.MpvVideoBackend", false, cl);
            Class<?> taskClass = Class.forName("com.github.squi2rel.vp.video.MpvVideoBackend$MpvTask", false, cl);
            Class<?> pointerClass = Class.forName("com.sun.jna.Pointer", false, cl);

            Field active = backendClass.getDeclaredField("ACTIVE_BACKENDS");
            active.setAccessible(true);
            Field capture = backendClass.getDeclaredField("audioCaptureActive");
            capture.setAccessible(true);
            Field streamId = backendClass.getDeclaredField("audioStreamId");
            streamId.setAccessible(true);
            Field volume = backendClass.getDeclaredField("volume");
            volume.setAccessible(true);
            Method submit = backendClass.getDeclaredMethod("submit", taskClass);
            submit.setAccessible(true);
            Method command = backendClass.getDeclaredMethod("command", pointerClass, String[].class);
            command.setAccessible(true);
            Method setDouble = backendClass.getDeclaredMethod("setDouble", pointerClass, String.class, double.class);
            setDouble.setAccessible(true);

            mpvActiveBackendsField = active;
            mpvCaptureActiveField = capture;
            mpvStreamIdField = streamId;
            mpvVolumeField = volume;
            mpvSubmitMethod = submit;
            mpvCommandMethod = command;
            mpvSetDoubleMethod = setDouble;
            mpvTaskClass = taskClass;
        } catch (Throwable t) {
            LOGGER.debug("MpvVideoBackend ao-reload hook unavailable: {}", t.getMessage());
        }
    }

    private static List<Object> collectFlippedMpvBackends() {
        ensureMpvReloadHooks();
        if (mpvActiveBackendsField == null) return List.of();
        var flipped = new ArrayList<Object>();
        try {
            Object rawSet = mpvActiveBackendsField.get(null);
            if (!(rawSet instanceof Set<?> backends) || backends.isEmpty()) return List.of();
            for (Object backend : backends) {
                if (backend == null) continue;
                boolean wasCapture = mpvCaptureActiveField.getBoolean(backend);
                Object sidObj = mpvStreamIdField.get(backend);
                boolean shouldCapture = false;
                String streamKey = "";
                if (sidObj instanceof VideoAudioStreamId sid && sid.isValid()) {
                    streamKey = sid.key();
                    shouldCapture = VideoPlayerAudioRoutingApi.shouldCapture(sid);
                }
                if (wasCapture != shouldCapture) {
                    flipped.add(backend);
                    if (!shouldCapture && !streamKey.isEmpty()) {
                        SpatialAudioEngine.stopStream(streamKey);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return flipped;
    }

    private static void reloadFlippedMpvBackends(List<Object> flipped) {
        if (flipped == null || flipped.isEmpty() || mpvSubmitMethod == null || mpvTaskClass == null) return;
        ClassLoader cl = mpvTaskClass.getClassLoader();
        for (Object backend : flipped) {
            try {
                Object task = Proxy.newProxyInstance(cl, new Class<?>[] { mpvTaskClass }, (proxy, method, args) -> {
                    String name = method.getName();
                    if ("equals".equals(name)) {
                        return args != null && args.length == 1 && proxy == args[0];
                    }
                    if ("hashCode".equals(name)) {
                        return System.identityHashCode(proxy);
                    }
                    if ("toString".equals(name)) {
                        return "MonoKitMpvAoReloadTask";
                    }
                    if (!"run".equals(name)) {
                        return null;
                    }
                    Object mpv = (args != null && args.length > 0) ? args[0] : null;
                    if (mpv != null) {
                        try {
                            mpvCommandMethod.invoke(backend, mpv, (Object) new String[] { "ao-reload" });
                        } catch (Throwable ignored) {
                        }
                        try {
                            int vol = mpvVolumeField.getInt(backend);
                            mpvSetDoubleMethod.invoke(backend, mpv, "volume", (double) vol);
                        } catch (Throwable ignored) {
                        }
                    }
                    return null;
                });
                mpvSubmitMethod.invoke(backend, task);
            } catch (Throwable ignored) {
            }
        }
    }

    static List<ClientSpeaker> speakersForStream(String streamKey) {
        if (streamKey == null || streamKey.isEmpty()) return List.of();
        var all = ClientSpeakers.all();
        if (all.isEmpty()) return List.of();
        List<ActiveVideoScreenInfo> screens = safeActiveScreens();
        String clientDim = currentDimension();
        var matched = new ArrayList<ClientSpeaker>();
        for (var sp : all) {
            String target = sp.videoTarget();
            if (!target.isEmpty()) {
                if (target.equals(streamKey)) {
                    matched.add(sp);
                }
                continue;
            }
            String autoKey = resolveAutoTargetKey(sp, screens, clientDim);
            if (streamKey.equals(autoKey)) {
                matched.add(sp);
            }
        }
        return matched;
    }

    static String resolvedAutoTarget(ClientSpeaker sp) {
        if (sp == null) return "";
        if (!sp.videoTarget().isEmpty()) return sp.videoTarget();
        List<ActiveVideoScreenInfo> screens = safeActiveScreens();
        String clientDim = currentDimension();
        return resolveAutoTargetKey(sp, screens, clientDim);
    }

    private static String resolveAutoTargetKey(ClientSpeaker sp, List<ActiveVideoScreenInfo> screens, String clientDim) {
        Vec3 pos = sp.acousticOrigin();
        String firstInArea = "";
        for (var screen : screens) {
            if (!screen.areaLoaded() || screen.streamId() == null || !screen.streamId().isValid()) continue;
            if (!matchesDimension(screen.dimension(), clientDim)) continue;
            if (!screen.containsPoint(pos.x, pos.y, pos.z)) continue;
            String key = screen.streamId().key();
            if (screen.playing()) return key;
            if (firstInArea.isEmpty()) firstInArea = key;
        }
        if (!firstInArea.isEmpty()) return firstInArea;
        if (sp.kind() != null && sp.kind().isRoomSpeaker()) {
            return "";
        }
        double margin = Math.min(sp.maxDistance(), STAGE_SPEAKER_AREA_MARGIN);
        double maxDistSq = margin * margin;
        String bestPlayingKey = "";
        double bestPlayingDistSq = Double.POSITIVE_INFINITY;
        String bestAnyKey = "";
        double bestAnyDistSq = Double.POSITIVE_INFINITY;
        for (var screen : screens) {
            if (!screen.areaLoaded() || screen.streamId() == null || !screen.streamId().isValid()) continue;
            if (!matchesDimension(screen.dimension(), clientDim)) continue;
            double dSq = distanceSqToArea(pos, screen);
            if (dSq > maxDistSq) continue;
            String key = screen.streamId().key();
            if (screen.playing() && dSq < bestPlayingDistSq) {
                bestPlayingDistSq = dSq;
                bestPlayingKey = key;
            }
            if (dSq < bestAnyDistSq) {
                bestAnyDistSq = dSq;
                bestAnyKey = key;
            }
        }
        return !bestPlayingKey.isEmpty() ? bestPlayingKey : bestAnyKey;
    }

    private static double distanceSqToArea(Vec3 pos, ActiveVideoScreenInfo screen) {
        double dx = axisDist(pos.x, screen.minX(), screen.maxX());
        double dy = axisDist(pos.y, screen.minY(), screen.maxY());
        double dz = axisDist(pos.z, screen.minZ(), screen.maxZ());
        return dx * dx + dy * dy + dz * dz;
    }

    private static double axisDist(double v, double min, double max) {
        double lo = Math.min(min, max);
        double hi = Math.max(min, max);
        if (v < lo) return lo - v;
        if (v > hi) return v - hi;
        return 0.0;
    }

    private static String currentDimension() {
        var mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) return "";
        return mc.level.dimension().location().toString();
    }

    private static boolean matchesDimension(String screenDim, String clientDim) {
        if (screenDim == null || screenDim.isEmpty() || clientDim == null || clientDim.isEmpty()) return true;
        if (screenDim.equals(clientDim)) return true;
        String normScreen = screenDim.contains(":") ? screenDim : "minecraft:" + screenDim;
        String normClient = clientDim.contains(":") ? clientDim : "minecraft:" + clientDim;
        return normScreen.equals(normClient);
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

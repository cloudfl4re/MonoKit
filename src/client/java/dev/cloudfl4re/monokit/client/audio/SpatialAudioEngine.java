package dev.cloudfl4re.monokit.client.audio;

import dev.cloudfl4re.monokit.model.SpeakerChannel;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.ALC;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALC11;
import org.lwjgl.openal.ALCCapabilities;
import org.lwjgl.openal.EXTEfx;
import org.lwjgl.openal.EXTThreadLocalContext;
import org.lwjgl.openal.SOFTHRTF;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class SpatialAudioEngine {
    public enum EventKind {
        DATA,
        RESET,
        PAUSE,
        RESUME,
        UNINIT
    }

    private static final Logger LOGGER = LoggerFactory.getLogger("MonoKit-Audio");
    private static final int MAX_PENDING_EVENTS = 128;
    private static final int MAX_SOURCES_PER_STREAM = 64;
    private static final int BUFFER_POOL_SIZE = 24;
    private static final int MAX_QUEUED_BUFFERS_PER_SOURCE = 16;
    private static final int MAX_MIC_QUEUED_BUFFERS = 8;
    private static final int PREBUFFER_CHUNKS = 4;
    private static final int MIC_PREBUFFER_CHUNKS = 3;
    private static final int MIC_MONITOR_PREBUFFER_CHUNKS = 3;
    private static final float MAX_SOURCE_GAIN = 4.0f;
    private static final float ROLLOFF_FACTOR = 0.45f;
    private static final float HRTF_MAKEUP_BOOST = 1.85f;
    private static final float STEREO_MAKEUP_BOOST = 1.45f;
    private static final long PHYSICS_UPDATE_INTERVAL_MS = 220L;
    private static final long PHYSICS_CONFIG_SYNC_MS = 4_000L;
    private static final double PHYSICS_MOVE_THRESHOLD_SQ = 0.5 * 0.5;
    private static final int TARGET_CHUNK_MS = 20;
    private static final long ACTIVE_PARK_NS = 2_000_000L;
    private static final long IDLE_PARK_NS = 50_000_000L;
    private static final long DEVICE_RECHECK_MS = 600L;
    private static final long STREAM_IDLE_CLEANUP_MS = 10_000L;
    private static final long ERROR_LOG_INTERVAL_MS = 5_000L;
    private static final long STATS_LOG_INTERVAL_MS = 5_000L;

    private static final ConcurrentHashMap<String, StreamQueue> STREAMS = new ConcurrentHashMap<>();
    private static final AtomicBoolean STARTED = new AtomicBoolean(false);
    private static final AtomicBoolean SHUTDOWN = new AtomicBoolean(false);
    private static final AtomicBoolean CLEAR_REQUESTED = new AtomicBoolean(false);

    private static volatile Function<String, List<ClientSpeaker>> speakerResolver = key -> List.of();
    private static volatile ListenerState listenerState = ListenerState.DEFAULT;
    private static volatile Thread workerThread;

    private SpatialAudioEngine() {
    }

    public static void setSpeakerResolver(Function<String, List<ClientSpeaker>> resolver) {
        speakerResolver = resolver == null ? key -> List.of() : resolver;
    }

    public static void updateListenerFromClient() {
        var mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) {
            listenerState = ListenerState.DEFAULT;
            return;
        }
        var cam = mc.gameRenderer.getMainCamera();
        Vec3 pos = cam.getPosition();
        Vector3f look = cam.getLookVector();
        Vector3f up = cam.getUpVector();
        float master = Math.clamp(mc.options.getSoundSourceVolume(SoundSource.MASTER), 0.0f, 1.0f);
        String dim = mc.level.dimension().location().toString();
        String soundDev = mc.options.soundDevice().get();
        boolean hrtf = mc.options.directionalAudio().get();
        listenerState = new ListenerState(
                true, dim,
                (float) pos.x, (float) pos.y, (float) pos.z,
                look.x, look.y, look.z,
                up.x, up.y, up.z,
                master,
                soundDev == null ? "" : soundDev,
                hrtf
        );
    }

    public static void submitEvent(
            String streamKey,
            EventKind kind,
            int sampleRate,
            int samples,
            long resetEpoch,
            byte[] leftPcm,
            byte[] rightPcm,
            byte[] monoPcm) {
        if (streamKey == null || streamKey.isEmpty() || kind == null || SHUTDOWN.get()) return;
        ensureStarted();
        StreamQueue queue = STREAMS.computeIfAbsent(streamKey, StreamQueue::new);
        synchronized (queue) {
            queue.lastActivityMs = System.currentTimeMillis();
            if (kind == EventKind.RESET || kind == EventKind.UNINIT) {
                queue.internalEpoch++;
                queue.pending.clear();
                queue.pending.addLast(new AudioPacket(kind, sampleRate, 0, queue.internalEpoch, null, null, null));
            } else if (kind == EventKind.DATA) {
                if (samples <= 0) return;
                queue.inDataPackets++;
                while (queue.pending.size() >= MAX_PENDING_EVENTS) {
                    AudioPacket head = queue.pending.peekFirst();
                    if (head != null && head.kind == EventKind.DATA) {
                        queue.pending.pollFirst();
                        queue.droppedPackets++;
                    } else {
                        break;
                    }
                }
                if (queue.pending.size() < MAX_PENDING_EVENTS) {
                    queue.pending.addLast(new AudioPacket(kind, sampleRate, samples, queue.internalEpoch, leftPcm, rightPcm, monoPcm));
                } else {
                    queue.droppedPackets++;
                }
            } else {
                queue.pending.addLast(new AudioPacket(kind, sampleRate, 0, queue.internalEpoch, null, null, null));
            }
        }
        Thread t = workerThread;
        if (t != null) LockSupport.unpark(t);
    }

    public static double reportedDelaySeconds(String streamKey) {
        if (streamKey == null || streamKey.isEmpty()) return -1.0;
        StreamQueue q = STREAMS.get(streamKey);
        return q == null ? -1.0 : q.reportedDelaySec;
    }

    public static void clearAllStreams() {
        for (var q : STREAMS.values()) {
            synchronized (q) {
                q.internalEpoch++;
                q.pending.clear();
                q.reportedDelaySec = -1.0;
            }
        }
        CLEAR_REQUESTED.set(true);
        Thread t = workerThread;
        if (t != null) LockSupport.unpark(t);
    }

    public static void stopStream(String streamKey) {
        if (streamKey == null || streamKey.isEmpty()) return;
        StreamQueue q = STREAMS.get(streamKey);
        if (q == null) return;
        submitEvent(streamKey, EventKind.UNINIT, 48000, 0, 0L, null, null, null);
    }

    public static void shutdown() {
        SHUTDOWN.set(true);
        clearAllStreams();
        Thread t = workerThread;
        if (t != null) {
            LockSupport.unpark(t);
            try {
                t.join(1000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static void ensureStarted() {
        if (STARTED.compareAndSet(false, true)) {
            SHUTDOWN.set(false);
            Thread t = new Thread(new Worker(), "MonoKit-SpatialAudio");
            t.setDaemon(true);
            workerThread = t;
            t.start();
        }
    }

    private record ListenerState(
            boolean active,
            String dimension,
            float x, float y, float z,
            float lookX, float lookY, float lookZ,
            float upX, float upY, float upZ,
            float masterVolume,
            String soundDevice,
            boolean hrtf) {
        static final ListenerState DEFAULT = new ListenerState(
                false, "", 0, 0, 0, 0, 0, -1, 0, 1, 0, 1.0f, "", false);
    }

    private record AudioPacket(
            EventKind kind,
            int sampleRate,
            int samples,
            long epoch,
            byte[] leftPcm,
            byte[] rightPcm,
            byte[] monoPcm) {
    }

    private static final class StreamQueue {
        final String key;
        final ArrayDeque<AudioPacket> pending = new ArrayDeque<>(64);
        long internalEpoch;
        long inDataPackets;
        long droppedPackets;
        volatile long lastActivityMs;
        volatile double reportedDelaySec = -1.0;

        StreamQueue(String key) {
            this.key = key;
            this.lastActivityMs = System.currentTimeMillis();
        }

        AudioPacket poll() {
            synchronized (this) {
                return pending.pollFirst();
            }
        }

        boolean isEmpty() {
            synchronized (this) {
                return pending.isEmpty();
            }
        }

        int pendingSize() {
            synchronized (this) {
                return pending.size();
            }
        }

        long inDataPackets() {
            synchronized (this) {
                return inDataPackets;
            }
        }

        long droppedPackets() {
            synchronized (this) {
                return droppedPackets;
            }
        }

        void clear() {
            synchronized (this) {
                pending.clear();
            }
        }
    }

    private static final class SpeakerSource {
        final UUID speakerId;
        final int sourceId;
        final int[] bufferPool;
        final ArrayDeque<Integer> freeBuffers = new ArrayDeque<>(BUFFER_POOL_SIZE);
        final ArrayDeque<Integer> queuedChunkSamples = new ArrayDeque<>(BUFFER_POOL_SIZE);
        SpeakerChannel channel;
        int queuedSamples;
        int targetPrebuffer;
        float lastGain;
        boolean started;
        boolean physicsApplied;
        boolean physicsRedirected;
        Vec3 physicsPos;
        long lastPhysicsMs;
        float lastPhysListenerX;
        float lastPhysListenerY;
        float lastPhysListenerZ;
        Vec3 lastPhysOrigin;

        SpeakerSource(UUID speakerId, int sourceId, int[] bufferPool, SpeakerChannel channel, int targetPrebuffer) {
            this.speakerId = speakerId;
            this.sourceId = sourceId;
            this.bufferPool = bufferPool;
            this.channel = channel;
            this.targetPrebuffer = targetPrebuffer;
            for (int b : bufferPool) {
                this.freeBuffers.addLast(b);
            }
        }
    }

    private static final class PcmAccumulator {
        int sampleRate;
        int samples;
        byte[] left = new byte[4096];
        byte[] right = new byte[4096];
        byte[] mono = new byte[4096];

        void clear() {
            samples = 0;
        }

        void append(int rate, int count, byte[] l, byte[] r, byte[] m) {
            if (count <= 0 || rate <= 0) return;
            if (sampleRate != rate) {
                samples = 0;
                sampleRate = rate;
            }
            int byteLen = count * 2;
            int offset = samples * 2;
            int needed = offset + byteLen;
            if (needed > left.length) {
                int nextCap = Math.max(needed, left.length * 2);
                left = Arrays.copyOf(left, nextCap);
                right = Arrays.copyOf(right, nextCap);
                mono = Arrays.copyOf(mono, nextCap);
            }
            copyOrZero(l, left, offset, byteLen);
            copyOrZero(r, right, offset, byteLen);
            copyOrZero(m, mono, offset, byteLen);
            samples += count;
        }

        AudioPacket drainChunk(long epoch) {
            int count = samples;
            int byteLen = count * 2;
            byte[] outL = Arrays.copyOf(left, byteLen);
            byte[] outR = Arrays.copyOf(right, byteLen);
            byte[] outM = Arrays.copyOf(mono, byteLen);
            samples = 0;
            return new AudioPacket(EventKind.DATA, sampleRate, count, epoch, outL, outR, outM);
        }

        private static void copyOrZero(byte[] src, byte[] dst, int offset, int len) {
            if (src != null && src.length >= len) {
                System.arraycopy(src, 0, dst, offset, len);
            } else if (src != null && src.length > 0) {
                System.arraycopy(src, 0, dst, offset, src.length);
                Arrays.fill(dst, offset + src.length, offset + len, (byte) 0);
            } else {
                Arrays.fill(dst, offset, offset + len, (byte) 0);
            }
        }
    }

    private static final class ActiveStream {
        final String key;
        final boolean isMic;
        final int basePrebuffer;
        final int maxQueuedBuffers;
        final Map<UUID, SpeakerSource> sources = new HashMap<>();
        final PcmAccumulator accumulator = new PcmAccumulator();
        boolean paused;
        long activeEpoch;
        int sampleRate = 48000;
        long enqueuedChunks;
        long skippedFullChunks;
        long playStarts;
        long underruns;
        int maxPeak;
        long lastStatsLogMs;

        ActiveStream(String key) {
            this.key = key;
            if (key.startsWith("mic-monitor:")) {
                this.isMic = true;
                this.basePrebuffer = MIC_MONITOR_PREBUFFER_CHUNKS;
                this.maxQueuedBuffers = MAX_MIC_QUEUED_BUFFERS;
            } else if (key.startsWith("mic:")) {
                this.isMic = true;
                this.basePrebuffer = MIC_PREBUFFER_CHUNKS;
                this.maxQueuedBuffers = MAX_MIC_QUEUED_BUFFERS;
            } else {
                this.isMic = false;
                this.basePrebuffer = PREBUFFER_CHUNKS;
                this.maxQueuedBuffers = MAX_QUEUED_BUFFERS_PER_SOURCE;
            }
        }
    }

    private static final class Worker implements Runnable {
        private long deviceHandle;
        private long contextHandle;
        private String openedDevice = "";
        private boolean openedHrtf;
        private long lastDeviceCheckMs;
        private long lastPhysicsConfigSyncMs;
        private long lastErrorLogMs;
        private boolean openAlUnsupported;
        private final Map<String, ActiveStream> activeStreams = new HashMap<>();
        private final float[] orientationBuf = new float[6];
        private final int[] singleIntBuf = new int[1];
        private ByteBuffer stagingL;
        private ByteBuffer stagingR;
        private ByteBuffer stagingM;

        @Override
        public void run() {
            try {
                while (!SHUTDOWN.get()) {
                    if (CLEAR_REQUESTED.getAndSet(false)) {
                        releaseAllStreams();
                    }
                    ListenerState listener = listenerState;
                    boolean hasWork = !STREAMS.isEmpty() || !activeStreams.isEmpty();
                    if (!hasWork) {
                        LockSupport.parkNanos(IDLE_PARK_NS);
                        continue;
                    }
                    if (!ensureContext(listener)) {
                        drainQueuesWithoutContext();
                        LockSupport.parkNanos(IDLE_PARK_NS);
                        continue;
                    }
                    applyListener(listener);
                    processAllStreams(listener);
                    cleanupIdleStreams();
                    LockSupport.parkNanos(ACTIVE_PARK_NS);
                }
            } catch (Throwable t) {
                LOGGER.error("MonoKit spatial audio worker stopped unexpectedly", t);
            } finally {
                releaseAllStreams();
                freeStagingBuffers();
                closeContext();
                STARTED.set(false);
            }
        }

        private void freeStagingBuffers() {
            if (stagingL != null) { MemoryUtil.memFree(stagingL); stagingL = null; }
            if (stagingR != null) { MemoryUtil.memFree(stagingR); stagingR = null; }
            if (stagingM != null) { MemoryUtil.memFree(stagingM); stagingM = null; }
        }

        private ByteBuffer stagePcm(ByteBuffer current, byte[] pcm, int alignedLen) {
            if (current == null || current.capacity() < alignedLen) {
                if (current != null) MemoryUtil.memFree(current);
                current = MemoryUtil.memAlloc(Math.max(alignedLen, 4096));
            }
            current.clear();
            current.put(pcm, 0, alignedLen).flip();
            return current;
        }

        private boolean ensureContext(ListenerState listener) {
            if (openAlUnsupported) return false;
            long now = System.currentTimeMillis();
            if (contextHandle != 0L) {
                if (now - lastDeviceCheckMs >= DEVICE_RECHECK_MS) {
                    lastDeviceCheckMs = now;
                    if (!Objects.equals(openedDevice, listener.soundDevice) || openedHrtf != listener.hrtf) {
                        LOGGER.info("MonoKit spatial OpenAL reopening context device='{}'->'{}' hrtf={}->{}",
                                openedDevice, listener.soundDevice, openedHrtf, listener.hrtf);
                        releaseAllStreams();
                        closeContext();
                    }
                }
                if (contextHandle != 0L) return true;
            }
            lastDeviceCheckMs = now;
            String req = listener.soundDevice == null ? "" : listener.soundDevice;
            long dev = req.isEmpty() ? ALC10.alcOpenDevice((ByteBuffer) null) : ALC10.alcOpenDevice(req);
            if (dev == 0L && !req.isEmpty()) {
                dev = ALC10.alcOpenDevice((ByteBuffer) null);
            }
            if (dev == 0L) {
                return false;
            }
            ALCCapabilities alcCaps = ALC.createCapabilities(dev);
            if (!alcCaps.ALC_EXT_thread_local_context) {
                ALC10.alcCloseDevice(dev);
                openAlUnsupported = true;
                LOGGER.warn("OpenAL ALC_EXT_thread_local_context unavailable; spatial speakers disabled.");
                return false;
            }
            long ctx;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer attrs;
                boolean hasHrtf = alcCaps.ALC_SOFT_HRTF;
                boolean hasEfx = alcCaps.ALC_EXT_EFX;
                if (hasHrtf && hasEfx) {
                    attrs = stack.ints(
                            ALC11.ALC_MONO_SOURCES, 128,
                            EXTEfx.ALC_MAX_AUXILIARY_SENDS, 4,
                            SOFTHRTF.ALC_HRTF_SOFT, listener.hrtf ? ALC10.ALC_TRUE : SOFTHRTF.ALC_DONT_CARE_SOFT,
                            0
                    );
                } else if (hasEfx) {
                    attrs = stack.ints(
                            ALC11.ALC_MONO_SOURCES, 128,
                            EXTEfx.ALC_MAX_AUXILIARY_SENDS, 4,
                            0
                    );
                } else if (hasHrtf) {
                    attrs = stack.ints(
                            ALC11.ALC_MONO_SOURCES, 128,
                            SOFTHRTF.ALC_HRTF_SOFT, listener.hrtf ? ALC10.ALC_TRUE : SOFTHRTF.ALC_DONT_CARE_SOFT,
                            0
                    );
                } else {
                    attrs = stack.ints(ALC11.ALC_MONO_SOURCES, 128, 0);
                }
                ctx = ALC10.alcCreateContext(dev, attrs);
            }
            if (ctx == 0L) {
                ALC10.alcCloseDevice(dev);
                return false;
            }
            if (!EXTThreadLocalContext.alcSetThreadContext(ctx)) {
                ALC10.alcDestroyContext(ctx);
                ALC10.alcCloseDevice(dev);
                return false;
            }
            try {
                AL.getCapabilities();
            } catch (IllegalStateException missingCaps) {
                AL.createCapabilities(alcCaps);
            }
            AL10.alDistanceModel(AL11.AL_INVERSE_DISTANCE_CLAMPED);
            AL10.alGetError();
            deviceHandle = dev;
            contextHandle = ctx;
            openedDevice = req;
            openedHrtf = listener.hrtf;
            SoundPhysicsBridge.onContextCreated();
            lastPhysicsConfigSyncMs = System.currentTimeMillis();
            String devName = ALC10.alcGetString(dev, ALC10.ALC_DEVICE_SPECIFIER);
            LOGGER.info("MonoKit spatial OpenAL context initialized on device={} hrtf={} efx={}", devName, listener.hrtf, alcCaps.ALC_EXT_EFX);
            return true;
        }

        private void closeContext() {
            SoundPhysicsBridge.onContextClosed();
            if (contextHandle != 0L) {
                try {
                    EXTThreadLocalContext.alcSetThreadContext(0L);
                } catch (Throwable ignored) {
                }
                try {
                    ALC10.alcDestroyContext(contextHandle);
                } catch (Throwable ignored) {
                }
                contextHandle = 0L;
            }
            if (deviceHandle != 0L) {
                try {
                    ALC10.alcCloseDevice(deviceHandle);
                } catch (Throwable ignored) {
                }
                deviceHandle = 0L;
            }
        }

        private void applyListener(ListenerState l) {
            AL10.alListener3f(AL10.AL_POSITION, l.x, l.y, l.z);
            orientationBuf[0] = l.lookX;
            orientationBuf[1] = l.lookY;
            orientationBuf[2] = l.lookZ;
            orientationBuf[3] = l.upX;
            orientationBuf[4] = l.upY;
            orientationBuf[5] = l.upZ;
            AL10.alListenerfv(AL10.AL_ORIENTATION, orientationBuf);
            AL10.alListenerf(AL10.AL_GAIN, l.active ? l.masterVolume : 0.0f);
        }

        private void processAllStreams(ListenerState listener) {
            long now = System.currentTimeMillis();
            if (now - lastPhysicsConfigSyncMs >= PHYSICS_CONFIG_SYNC_MS) {
                lastPhysicsConfigSyncMs = now;
                SoundPhysicsBridge.syncConfigIfNeeded();
            }
            for (var entry : STREAMS.entrySet()) {
                String streamKey = entry.getKey();
                StreamQueue queue = entry.getValue();
                ActiveStream stream = activeStreams.computeIfAbsent(streamKey, ActiveStream::new);

                reclaimProcessedBuffers(stream);
                List<ClientSpeaker> resolved = listener.active ? resolveNearestEnabledSpeakers(streamKey, listener) : List.of();
                syncSpeakerSources(stream, resolved, listener);

                AudioPacket pkt;
                int processedCount = 0;
                while ((pkt = queue.poll()) != null) {
                    handlePacket(stream, queue, pkt);
                    if (++processedCount >= 64) break;
                }

                reclaimProcessedBuffers(stream);
                ensurePlaybackRunning(stream);
                updateDelayReport(stream, queue);
                logStreamStatsIfDue(stream, queue, listener);
            }
        }

        private List<ClientSpeaker> resolveNearestEnabledSpeakers(String streamKey, ListenerState listener) {
            List<ClientSpeaker> candidates = speakerResolver.apply(streamKey);
            if (candidates == null || candidates.isEmpty()) return List.of();
            var filtered = new ArrayList<ClientSpeaker>(candidates.size());
            for (var sp : candidates) {
                if (!sp.enabled()) continue;
                Vec3 origin = sp.acousticOrigin();
                double dx = origin.x - listener.x;
                double dy = origin.y - listener.y;
                double dz = origin.z - listener.z;
                double maxRange = sp.maxDistance() + 16.0;
                if (dx * dx + dy * dy + dz * dz <= maxRange * maxRange) {
                    filtered.add(sp);
                }
            }
            if (filtered.size() > MAX_SOURCES_PER_STREAM) {
                filtered.sort(Comparator.comparingDouble(sp -> {
                    Vec3 o = sp.acousticOrigin();
                    double dx = o.x - listener.x;
                    double dy = o.y - listener.y;
                    double dz = o.z - listener.z;
                    return dx * dx + dy * dy + dz * dz;
                }));
                return filtered.subList(0, MAX_SOURCES_PER_STREAM);
            }
            return filtered;
        }

        private void syncSpeakerSources(ActiveStream stream, List<ClientSpeaker> activeList, ListenerState listener) {
            int leftCount = 0, rightCount = 0, monoCount = 0;
            Set<UUID> keepIds = new HashSet<>(Math.max(4, activeList.size() * 2));
            for (var sp : activeList) {
                keepIds.add(sp.id());
                switch (sp.channel()) {
                    case LEFT -> leftCount++;
                    case RIGHT -> rightCount++;
                    case MONO -> monoCount++;
                }
            }

            var it = stream.sources.entrySet().iterator();
            while (it.hasNext()) {
                var e = it.next();
                if (!keepIds.contains(e.getKey())) {
                    destroySpeakerSource(e.getValue());
                    it.remove();
                }
            }

            int refQueued = referenceQueuedBuffers(stream);
            int joinTarget = refQueued > 0
                    ? Math.clamp(refQueued, stream.basePrebuffer, stream.maxQueuedBuffers - 2)
                    : stream.basePrebuffer;

            for (var sp : activeList) {
                SpeakerSource src = stream.sources.get(sp.id());
                if (src == null) {
                    int id = AL10.alGenSources();
                    if (id == 0) {
                        logAlErrorRateLimited("alGenSources returned 0 (active=" + stream.sources.size() + ")");
                        continue;
                    }
                    int[] pool = new int[BUFFER_POOL_SIZE];
                    AL10.alGenBuffers(pool);
                    boolean poolOk = true;
                    for (int b : pool) {
                        if (b == 0) {
                            poolOk = false;
                            break;
                        }
                    }
                    if (!poolOk) {
                        AL10.alDeleteSources(id);
                        for (int b : pool) {
                            if (b != 0) AL10.alDeleteBuffers(b);
                        }
                        logAlErrorRateLimited("alGenBuffers failed for speaker source");
                        continue;
                    }
                    src = new SpeakerSource(sp.id(), id, pool, sp.channel(), joinTarget);
                    AL10.alSourcei(id, AL10.AL_SOURCE_RELATIVE, AL10.AL_FALSE);
                    AL10.alSourcei(id, AL10.AL_LOOPING, AL10.AL_FALSE);
                    AL10.alSourcef(id, AL10.AL_PITCH, 1.0f);
                    stream.sources.put(sp.id(), src);
                } else if (src.channel != sp.channel()) {
                    flushSpeakerSource(src, stream.basePrebuffer);
                    src.channel = sp.channel();
                    src.targetPrebuffer = joinTarget;
                }

                int channelCount = switch (sp.channel()) {
                    case LEFT -> leftCount;
                    case RIGHT -> rightCount;
                    case MONO -> monoCount;
                };
                updateSpeakerSourceSpatial(src, sp, listener, channelCount, stream.isMic);
            }
            checkAlError("syncSpeakerSources");
        }

        private int referenceQueuedBuffers(ActiveStream stream) {
            int maxQueued = 0;
            for (var src : stream.sources.values()) {
                if (src.started && AL10.alGetSourcei(src.sourceId, AL10.AL_SOURCE_STATE) == AL10.AL_PLAYING) {
                    int q = AL10.alGetSourcei(src.sourceId, AL10.AL_BUFFERS_QUEUED);
                    if (q > maxQueued) maxQueued = q;
                }
            }
            return maxQueued;
        }

        private void updateSpeakerSourceSpatial(SpeakerSource src, ClientSpeaker sp, ListenerState listener, int sameChannelCount, boolean isMic) {
            int id = src.sourceId;
            Vec3 origin = sp.acousticOrigin();
            Vec3 dir = sp.facingVector();
            double dx = origin.x - listener.x;
            double dy = origin.y - listener.y;
            double dz = origin.z - listener.z;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double maxDist = sp.maxDistance();
            double fadeStart = maxDist * 0.80;
            float tailFade;
            if (dist >= maxDist) {
                tailFade = 0.0f;
            } else if (dist > fadeStart) {
                double t = (dist - fadeStart) / Math.max(0.001, maxDist - fadeStart);
                tailFade = (float) (0.5 * (1.0 + Math.cos(Math.PI * t)));
            } else {
                tailFade = 1.0f;
            }
            float headroom = (float) (1.0 / Math.pow(Math.max(1, sameChannelCount), 0.15));
            float makeup = listener.hrtf ? HRTF_MAKEUP_BOOST : STEREO_MAKEUP_BOOST;
            float gain = (float) Math.clamp(sp.gain() * makeup * tailFade * headroom, 0.0, MAX_SOURCE_GAIN);
            src.lastGain = gain;

            updateSoundPhysics(src, sp, origin, dir, listener, isMic);

            Vec3 renderPos = src.physicsPos != null ? src.physicsPos : origin;
            float outerConeGain = src.physicsRedirected ? Math.max(sp.outerConeGain(), 0.85f) : sp.outerConeGain();

            AL10.alSource3f(id, AL10.AL_POSITION, (float) renderPos.x, (float) renderPos.y, (float) renderPos.z);
            AL10.alSource3f(id, AL10.AL_DIRECTION, (float) dir.x, (float) dir.y, (float) dir.z);
            AL10.alSourcef(id, AL10.AL_REFERENCE_DISTANCE, (float) Math.min(sp.referenceDistance(), maxDist * 0.65));
            AL10.alSourcef(id, AL10.AL_MAX_DISTANCE, (float) maxDist);
            AL10.alSourcef(id, AL10.AL_ROLLOFF_FACTOR, ROLLOFF_FACTOR);
            AL10.alSourcef(id, AL10.AL_CONE_INNER_ANGLE, sp.innerConeAngle());
            AL10.alSourcef(id, AL10.AL_CONE_OUTER_ANGLE, sp.outerConeAngle());
            AL10.alSourcef(id, AL10.AL_CONE_OUTER_GAIN, outerConeGain);
            AL10.alSourcef(id, AL10.AL_MIN_GAIN, 0.0f);
            AL10.alSourcef(id, AL10.AL_MAX_GAIN, MAX_SOURCE_GAIN);
            AL10.alSourcef(id, AL10.AL_GAIN, gain);
        }

        private void updateSoundPhysics(SpeakerSource src, ClientSpeaker sp, Vec3 origin, Vec3 dir, ListenerState listener, boolean isMic) {
            if (!SoundPhysicsBridge.isActive()) {
                if (src.physicsApplied) {
                    SoundPhysicsBridge.resetSource(src.sourceId);
                    src.physicsApplied = false;
                    src.physicsRedirected = false;
                    src.physicsPos = null;
                }
                return;
            }
            long now = System.currentTimeMillis();
            double ldx = listener.x - src.lastPhysListenerX;
            double ldy = listener.y - src.lastPhysListenerY;
            double ldz = listener.z - src.lastPhysListenerZ;
            boolean moved = (ldx * ldx + ldy * ldy + ldz * ldz) >= PHYSICS_MOVE_THRESHOLD_SQ;
            boolean originChanged = src.lastPhysOrigin == null || src.lastPhysOrigin.distanceToSqr(origin) >= 0.04;
            if (src.physicsApplied && !moved && !originChanged && (now - src.lastPhysicsMs) < PHYSICS_UPDATE_INTERVAL_MS) {
                return;
            }
            double frontOffset = (sp.kind() != null && sp.kind().isRoomSpeaker()) ? 0.42 : 0.56;
            Vec3 rayOrigin = new Vec3(origin.x + dir.x * frontOffset, origin.y + dir.y * frontOffset, origin.z + dir.z * frontOffset);
            Vec3 redirected = SoundPhysicsBridge.processSource(src.sourceId, rayOrigin.x, rayOrigin.y, rayOrigin.z, isMic);
            src.lastPhysicsMs = now;
            src.lastPhysListenerX = listener.x;
            src.lastPhysListenerY = listener.y;
            src.lastPhysListenerZ = listener.z;
            src.lastPhysOrigin = origin;
            src.physicsApplied = true;
            if (redirected != null) {
                src.physicsPos = redirected;
                src.physicsRedirected = redirected.distanceToSqr(rayOrigin) > 0.56;
            } else {
                src.physicsPos = null;
                src.physicsRedirected = false;
            }
        }

        private void handlePacket(ActiveStream stream, StreamQueue queue, AudioPacket pkt) {
            if (pkt.sampleRate > 0) {
                stream.sampleRate = pkt.sampleRate;
            }
            switch (pkt.kind) {
                case RESET -> {
                    stream.activeEpoch = pkt.epoch;
                    stream.paused = false;
                    stream.accumulator.clear();
                    flushAllSources(stream);
                    queue.reportedDelaySec = -1.0;
                }
                case UNINIT -> {
                    stream.activeEpoch = pkt.epoch;
                    stream.paused = false;
                    stream.accumulator.clear();
                    flushAllSources(stream);
                    queue.reportedDelaySec = -1.0;
                }
                case PAUSE -> {
                    stream.paused = true;
                    for (var src : stream.sources.values()) {
                        if (AL10.alGetSourcei(src.sourceId, AL10.AL_SOURCE_STATE) == AL10.AL_PLAYING) {
                            AL10.alSourcePause(src.sourceId);
                        }
                    }
                }
                case RESUME -> {
                    stream.paused = false;
                    for (var src : stream.sources.values()) {
                        int q = AL10.alGetSourcei(src.sourceId, AL10.AL_BUFFERS_QUEUED);
                        int state = AL10.alGetSourcei(src.sourceId, AL10.AL_SOURCE_STATE);
                        if (q > 0 && state == AL10.AL_PAUSED) {
                            AL10.alSourcePlay(src.sourceId);
                            src.started = true;
                        }
                    }
                    ensurePlaybackRunning(stream);
                }
                case DATA -> {
                    if (pkt.epoch < stream.activeEpoch) return;
                    stream.activeEpoch = pkt.epoch;
                    if (stream.paused) {
                        stream.paused = false;
                    }
                    if (stream.sources.isEmpty() || pkt.samples <= 0) {
                        stream.accumulator.clear();
                        return;
                    }
                    int rate = pkt.sampleRate > 0 ? pkt.sampleRate : stream.sampleRate;
                    if (rate <= 0) return;
                    int targetSamples = Math.max(512, (rate * TARGET_CHUNK_MS) / 1000);
                    if (stream.accumulator.samples == 0 && pkt.samples >= targetSamples) {
                        enqueueChunkToSources(stream, pkt);
                    } else {
                        stream.accumulator.append(rate, pkt.samples, pkt.leftPcm, pkt.rightPcm, pkt.monoPcm);
                        if (stream.accumulator.samples >= targetSamples) {
                            enqueueChunkToSources(stream, stream.accumulator.drainChunk(pkt.epoch));
                        }
                    }
                }
            }
        }

        private void enqueueChunkToSources(ActiveStream stream, AudioPacket pkt) {
            reclaimProcessedBuffers(stream);
            if (stream.sources.isEmpty()) return;

            int peak = samplePeakAbs(pkt.monoPcm);
            if (peak > stream.maxPeak) stream.maxPeak = peak;

            int rate = pkt.sampleRate > 0 ? pkt.sampleRate : stream.sampleRate;
            if (rate <= 0) return;

            ByteBuffer bufL = null;
            ByteBuffer bufR = null;
            ByteBuffer bufM = null;
            boolean anyQueued = false;

            for (var src : stream.sources.values()) {
                int alQueued = AL10.alGetSourcei(src.sourceId, AL10.AL_BUFFERS_QUEUED);
                if (alQueued >= stream.maxQueuedBuffers || src.freeBuffers.isEmpty()) {
                    stream.skippedFullChunks++;
                    continue;
                }
                ByteBuffer staged = switch (src.channel) {
                    case LEFT -> {
                        if (bufL == null && pkt.leftPcm != null && pkt.leftPcm.length >= 2) {
                            stagingL = stagePcm(stagingL, pkt.leftPcm, pkt.leftPcm.length & ~1);
                            bufL = stagingL;
                        }
                        yield bufL;
                    }
                    case RIGHT -> {
                        if (bufR == null && pkt.rightPcm != null && pkt.rightPcm.length >= 2) {
                            stagingR = stagePcm(stagingR, pkt.rightPcm, pkt.rightPcm.length & ~1);
                            bufR = stagingR;
                        }
                        yield bufR;
                    }
                    case MONO -> {
                        if (bufM == null && pkt.monoPcm != null && pkt.monoPcm.length >= 2) {
                            stagingM = stagePcm(stagingM, pkt.monoPcm, pkt.monoPcm.length & ~1);
                            bufM = stagingM;
                        }
                        yield bufM;
                    }
                };
                if (staged == null) continue;
                int bufId = src.freeBuffers.pollFirst();
                staged.rewind();
                AL10.alBufferData(bufId, AL10.AL_FORMAT_MONO16, staged, rate);
                AL10.alSourceQueueBuffers(src.sourceId, bufId);
                src.queuedSamples += pkt.samples;
                src.queuedChunkSamples.addLast(pkt.samples);
                anyQueued = true;
            }
            if (anyQueued) {
                stream.enqueuedChunks++;
            }
            ensurePlaybackRunning(stream);
            checkAlError("enqueueChunkToSources");
        }

        private void ensurePlaybackRunning(ActiveStream stream) {
            if (stream.paused) return;
            for (var src : stream.sources.values()) {
                int alQueued = AL10.alGetSourcei(src.sourceId, AL10.AL_BUFFERS_QUEUED);
                if (alQueued < src.targetPrebuffer) continue;
                int state = AL10.alGetSourcei(src.sourceId, AL10.AL_SOURCE_STATE);
                if (state != AL10.AL_PLAYING) {
                    AL10.alSourcePlay(src.sourceId);
                    src.started = true;
                    src.targetPrebuffer = stream.basePrebuffer;
                    stream.playStarts++;
                }
            }
        }

        private void reclaimProcessedBuffers(ActiveStream stream) {
            for (var src : stream.sources.values()) {
                int state = AL10.alGetSourcei(src.sourceId, AL10.AL_SOURCE_STATE);
                if (state == AL10.AL_INITIAL) {
                    continue;
                }
                if (state == AL10.AL_STOPPED) {
                    if (!src.started) {
                        if (AL10.alGetSourcei(src.sourceId, AL10.AL_BUFFERS_QUEUED) == 0) {
                            AL10.alSourceRewind(src.sourceId);
                        }
                        continue;
                    }
                    int processed = AL10.alGetSourcei(src.sourceId, AL10.AL_BUFFERS_PROCESSED);
                    unqueueProcessed(src, processed);
                    if (AL10.alGetSourcei(src.sourceId, AL10.AL_BUFFERS_QUEUED) > 0) {
                        AL10.alSourcei(src.sourceId, AL10.AL_BUFFER, 0);
                        resetFreePool(src);
                    }
                    AL10.alSourceRewind(src.sourceId);
                    src.queuedSamples = 0;
                    src.queuedChunkSamples.clear();
                    src.started = false;
                    src.targetPrebuffer = stream.basePrebuffer;
                    if (!stream.paused) {
                        stream.underruns++;
                    }
                    continue;
                }
                int processed = AL10.alGetSourcei(src.sourceId, AL10.AL_BUFFERS_PROCESSED);
                unqueueProcessed(src, processed);
            }
        }

        private void unqueueProcessed(SpeakerSource src, int processed) {
            while (processed-- > 0) {
                singleIntBuf[0] = 0;
                AL10.alSourceUnqueueBuffers(src.sourceId, singleIntBuf);
                int bufId = singleIntBuf[0];
                if (bufId != 0) {
                    src.freeBuffers.addLast(bufId);
                }
                Integer removedSamples = src.queuedChunkSamples.pollFirst();
                if (removedSamples != null) {
                    src.queuedSamples = Math.max(0, src.queuedSamples - removedSamples);
                }
            }
        }

        private void resetFreePool(SpeakerSource src) {
            src.freeBuffers.clear();
            for (int b : src.bufferPool) {
                src.freeBuffers.addLast(b);
            }
        }

        private void flushSpeakerSource(SpeakerSource src, int basePrebuffer) {
            AL10.alSourceStop(src.sourceId);
            AL10.alSourcei(src.sourceId, AL10.AL_BUFFER, 0);
            AL10.alSourceRewind(src.sourceId);
            resetFreePool(src);
            src.queuedSamples = 0;
            src.queuedChunkSamples.clear();
            src.started = false;
            src.targetPrebuffer = basePrebuffer;
        }

        private void flushAllSources(ActiveStream stream) {
            for (var src : stream.sources.values()) {
                flushSpeakerSource(src, stream.basePrebuffer);
            }
        }

        private void destroySpeakerSource(SpeakerSource src) {
            flushSpeakerSource(src, PREBUFFER_CHUNKS);
            AL10.alDeleteSources(src.sourceId);
            AL10.alDeleteBuffers(src.bufferPool);
        }

        private void destroyAllSources(ActiveStream stream) {
            for (var src : stream.sources.values()) {
                destroySpeakerSource(src);
            }
            stream.sources.clear();
        }

        private void updateDelayReport(ActiveStream stream, StreamQueue queue) {
            if (stream.sources.isEmpty() || stream.sampleRate <= 0 || stream.paused) {
                queue.reportedDelaySec = -1.0;
                return;
            }
            for (var src : stream.sources.values()) {
                int state = AL10.alGetSourcei(src.sourceId, AL10.AL_SOURCE_STATE);
                if (state == AL10.AL_PLAYING && src.queuedSamples > 0) {
                    int offsetSamples = AL10.alGetSourcei(src.sourceId, AL11.AL_SAMPLE_OFFSET);
                    double remainingSamples = Math.max(0.0, (double) src.queuedSamples - offsetSamples);
                    queue.reportedDelaySec = Math.clamp(remainingSamples / stream.sampleRate, 0.0, 1.0);
                    return;
                }
            }
            queue.reportedDelaySec = -1.0;
        }

        private void logStreamStatsIfDue(ActiveStream stream, StreamQueue queue, ListenerState listener) {
            long now = System.currentTimeMillis();
            if (now - stream.lastStatsLogMs < STATS_LOG_INTERVAL_MS) return;
            stream.lastStatsLogMs = now;
            if (!LOGGER.isDebugEnabled()) {
                stream.maxPeak = 0;
                return;
            }
            int playing = 0, stopped = 0, initial = 0, pausedSrc = 0;
            int minQ = Integer.MAX_VALUE, maxQ = 0;
            int minFree = Integer.MAX_VALUE, maxFree = 0;
            float minGain = Float.MAX_VALUE, maxGain = 0f;
            for (var src : stream.sources.values()) {
                int st = AL10.alGetSourcei(src.sourceId, AL10.AL_SOURCE_STATE);
                if (st == AL10.AL_PLAYING) playing++;
                else if (st == AL10.AL_STOPPED) stopped++;
                else if (st == AL10.AL_PAUSED) pausedSrc++;
                else initial++;
                int q = AL10.alGetSourcei(src.sourceId, AL10.AL_BUFFERS_QUEUED);
                if (q < minQ) minQ = q;
                if (q > maxQ) maxQ = q;
                int free = src.freeBuffers.size();
                if (free < minFree) minFree = free;
                if (free > maxFree) maxFree = free;
                if (src.lastGain < minGain) minGain = src.lastGain;
                if (src.lastGain > maxGain) maxGain = src.lastGain;
            }
            if (stream.sources.isEmpty()) {
                minQ = 0;
                minFree = 0;
                minGain = 0f;
            }
            int err = AL10.alGetError();
            LOGGER.debug(
                    "Audio stats stream={} inPkts={} drop={} chunks={} fullSkip={} starts={} underruns={} paused={} pending={} src={} (play={},stop={},init={},pause={}) alQ=[{}..{}] free=[{}..{}] gain=[{}..{}] peak={} rate={} vol={} err=0x{}",
                    stream.key, queue.inDataPackets(), queue.droppedPackets(), stream.enqueuedChunks,
                    stream.skippedFullChunks, stream.playStarts, stream.underruns, stream.paused,
                    queue.pendingSize(), stream.sources.size(), playing, stopped, initial, pausedSrc,
                    minQ, maxQ, minFree, maxFree,
                    String.format(Locale.ROOT, "%.2f", minGain), String.format(Locale.ROOT, "%.2f", maxGain),
                    stream.maxPeak, stream.sampleRate,
                    String.format(Locale.ROOT, "%.2f", listener.masterVolume), Integer.toHexString(err));
            stream.maxPeak = 0;
        }

        private static int samplePeakAbs(byte[] pcm) {
            if (pcm == null || pcm.length < 2) return 0;
            int max = 0;
            for (int i = 0; i + 1 < pcm.length; i += 8) {
                int s = (short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8));
                int a = s < 0 ? -s : s;
                if (a > max) max = a;
            }
            return max;
        }

        private void cleanupIdleStreams() {
            long now = System.currentTimeMillis();
            var it = STREAMS.entrySet().iterator();
            while (it.hasNext()) {
                var e = it.next();
                StreamQueue q = e.getValue();
                if (q.isEmpty() && now - q.lastActivityMs > STREAM_IDLE_CLEANUP_MS) {
                    ActiveStream active = activeStreams.remove(e.getKey());
                    if (active != null) {
                        destroyAllSources(active);
                    }
                    it.remove();
                }
            }
        }

        private void releaseAllStreams() {
            for (var active : activeStreams.values()) {
                destroyAllSources(active);
            }
            activeStreams.clear();
            STREAMS.clear();
        }

        private void drainQueuesWithoutContext() {
            for (var q : STREAMS.values()) {
                q.clear();
                q.reportedDelaySec = -1.0;
            }
        }

        private void checkAlError(String stage) {
            int err = AL10.alGetError();
            if (err != AL10.AL_NO_ERROR) {
                logAlErrorRateLimited(stage + " OpenAL error=0x" + Integer.toHexString(err));
            }
        }

        private void logAlErrorRateLimited(String message) {
            long now = System.currentTimeMillis();
            if (now - lastErrorLogMs >= ERROR_LOG_INTERVAL_MS) {
                lastErrorLogMs = now;
                LOGGER.warn("MonoKit spatial OpenAL: {}", message);
            }
        }
    }
}

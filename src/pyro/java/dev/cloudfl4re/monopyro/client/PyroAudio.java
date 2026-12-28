package dev.cloudfl4re.monopyro.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

final class PyroAudio {
    private static final int MAX_TRANSIENTS = 24;
    private static final int MAX_VOICES = 12;
    private final List<Request> pending = new ArrayList<>();
    private final List<Request> chosen = new ArrayList<>();
    private final List<SoundInstance> transients = new ArrayList<>();
    private final Map<JetSequence, Voice> voices = new IdentityHashMap<>();
    private Vec3 listener = Vec3.ZERO;
    private boolean muted;

    private record Request(JetSequence owner, SoundEvent sound, Vec3 point, float gain, float pitch, double distance) {}

    void begin(Vec3 camera) {
        listener = camera;
        var options = Minecraft.getInstance().options;
        muted = options.getSoundSourceVolume(SoundSource.MASTER) == 0 || options.getSoundSourceVolume(SoundSource.BLOCKS) == 0;
        if (muted && (!voices.isEmpty() || !transients.isEmpty())) clear();
        pending.clear();
        chosen.clear();
    }

    void hit(SoundEvent sound, Vec3 point, float gain, long seed) {
        request(null, sound, point, gain, seed);
    }

    void loop(JetSequence owner, SoundEvent sound, float gain) {
        request(owner, sound, owner.origin, gain, owner.shot.seed());
    }

    private static float variation(long seed) {
        return .96f + (seed & 1023) * (.08f / 1023);
    }

    private void request(JetSequence owner, SoundEvent sound, Vec3 point, float gain, long seed) {
        if (muted) return;
        double distance = point.distanceToSqr(listener);
        float range = sound.getRange(1f);
        if (distance < range * range) pending.add(new Request(owner, sound, point, gain, variation(seed), distance));
    }

    void mix() {
        if (pending.isEmpty() && voices.isEmpty() && transients.isEmpty()) return;
        var manager = Minecraft.getInstance().getSoundManager();
        transients.removeIf(sound -> !manager.isActive(sound));
        pending.sort(Comparator.comparingDouble(Request::distance));
        int used = 0;
        for (var request : pending) {
            if (request.owner != null && used >= MAX_VOICES) continue;
            if (overlaps(request)) continue;
            chosen.add(request);
            if (request.owner != null) used++;
        }
        voices.values().forEach(voice -> voice.audible = false);
        float scale = (float) (1 / Math.sqrt(Math.max(1, chosen.size() * .53)));
        for (var request : chosen) {
            if (request.owner == null) {
                if (transients.size() >= MAX_TRANSIENTS) manager.stop(transients.removeFirst());
                var sound = new SimpleSoundInstance(request.sound, SoundSource.BLOCKS, request.gain * scale,
                        request.pitch, SoundInstance.createUnseededRandom(), request.point.x, request.point.y, request.point.z);
                transients.add(sound);
                manager.play(sound);
            } else {
                var voice = voices.get(request.owner);
                if (voice == null) {
                    voice = new Voice(request, scale);
                    voices.put(request.owner, voice);
                    manager.play(voice);
                } else voice.update(request, scale);
            }
        }
        voices.values().removeIf(voice -> {
            if (voice.audible) return false;
            manager.stop(voice);
            return true;
        });
        pending.clear();
        chosen.clear();
    }

    private boolean overlaps(Request request) {
        int same = 0;
        for (var previous : chosen) {
            if (previous.sound != request.sound) continue;
            double spacing = Math.clamp(request.distance * .045, 16, 400);
            if (++same >= 5 || previous.point.distanceToSqr(request.point) < spacing) return true;
        }
        return false;
    }

    void clear() {
        var manager = Minecraft.getInstance().getSoundManager();
        voices.values().forEach(manager::stop);
        transients.forEach(manager::stop);
        voices.clear();
        transients.clear();
        chosen.clear();
        pending.clear();
    }

    private static final class Voice extends AbstractTickableSoundInstance {
        private boolean audible;
        private float target;

        Voice(Request request, float scale) {
            super(request.sound, SoundSource.BLOCKS, RandomSource.create(request.owner.shot.seed()));
            looping = true;
            update(request, scale);
            volume = target * .4f;
        }

        void update(Request request, float scale) {
            x = request.point.x;
            y = request.point.y;
            z = request.point.z;
            pitch = request.pitch;
            target = request.gain * scale;
            audible = true;
        }

        @Override
        public void tick() {
            volume += (target - volume) * .5f;
        }
    }
}

package dev.cloudfl4re.monokit.client.audio;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;

public final class ClientSpeakers {
    private static volatile Map<UUID, ClientSpeaker> speakers = Map.of();
    private static volatile Map<BlockPos, ClientSpeaker> byPos = Map.of();
    private static final AtomicReference<Runnable> CHANGE_LISTENER = new AtomicReference<>();

    private ClientSpeakers() {
    }

    public static void setChangeListener(Runnable listener) {
        CHANGE_LISTENER.set(listener);
    }

    public static Collection<ClientSpeaker> all() {
        return speakers.values();
    }

    public static ClientSpeaker byId(UUID id) {
        return id == null ? null : speakers.get(id);
    }

    public static ClientSpeaker byPos(BlockPos pos) {
        return pos == null ? null : byPos.get(pos);
    }

    public static void replace(Map<UUID, ClientSpeaker> next) {
        Map<UUID, ClientSpeaker> copy = next == null || next.isEmpty() ? Map.of() : Map.copyOf(next);
        speakers = copy;
        byPos = buildPosIndex(copy);
        notifyChanged();
    }

    public static void upsert(ClientSpeaker speaker) {
        if (speaker == null || speaker.id() == null) return;
        var next = new HashMap<UUID, ClientSpeaker>(speakers);
        next.put(speaker.id(), speaker);
        Map<UUID, ClientSpeaker> copy = Map.copyOf(next);
        speakers = copy;
        byPos = buildPosIndex(copy);
        notifyChanged();
    }

    public static void clear() {
        boolean hadAny = !speakers.isEmpty();
        speakers = Map.of();
        byPos = Map.of();
        SubwooferExcursionState.clear();
        SpatialAudioEngine.clearAllStreams();
        if (hadAny) notifyChanged();
    }

    private static Map<BlockPos, ClientSpeaker> buildPosIndex(Map<UUID, ClientSpeaker> map) {
        if (map.isEmpty()) return Map.of();
        var index = new HashMap<BlockPos, ClientSpeaker>(map.size() * 6);
        for (var speaker : map.values()) {
            for (var cell : speaker.footprintPositions()) {
                index.put(cell, speaker);
            }
        }
        return Map.copyOf(index);
    }

    private static void notifyChanged() {
        Runnable listener = CHANGE_LISTENER.get();
        if (listener != null) {
            try {
                listener.run();
            } catch (Throwable ignored) {
            }
        }
    }
}
